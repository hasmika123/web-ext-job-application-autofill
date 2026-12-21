package com.dossier.api.service.ent.integrations;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URI;
import java.util.List;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import org.springframework.stereotype.Component;

/** Synchronous HTTPS sender with a validated, pinned destination. Redirects are deliberately disabled. */
@Component
public class WebhookDeliverySender {

    public record Result(Integer status, long responseMs, String error) {
        public boolean delivered() { return status != null && status >= 200 && status < 300; }
    }

    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final int READ_TIMEOUT_MS = 10_000;
    private final WebhookUrlGuard urls;

    public WebhookDeliverySender(WebhookUrlGuard urls) { this.urls = urls; }

    public Result send(String rawUrl, String secret, String eventId, String body) {
        byte[] bytes = body == null ? null : body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (bytes == null || bytes.length > MAX_BODY_BYTES) return new Result(null, 0, "PAYLOAD_TOO_LARGE");
        final WebhookUrlGuard.Checked checked;
        try {
            checked = urls.check(rawUrl);
        } catch (WebhookUrlGuard.UrlNotAllowedException e) {
            return new Result(null, 0, "URL_NOT_ALLOWED:" + e.reason());
        }
        long started = System.nanoTime();
        try {
            URI uri = checked.uri();
            HttpsURLConnection connection = (HttpsURLConnection) uri.toURL().openConnection(Proxy.NO_PROXY);
            connection.setSSLSocketFactory(new PinnedSslSocketFactory(defaultSslSocketFactory(), uri.getHost(), checked.addresses().get(0), CONNECT_TIMEOUT_MS));
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(bytes.length);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("X-Kiwiply-Event-Id", eventId);
            connection.setRequestProperty("X-Kiwiply-Signature", WebhookSignature.header(secret, System.currentTimeMillis() / 1000, body));
            try (OutputStream output = connection.getOutputStream()) {
                output.write(bytes);
            }
            int status = connection.getResponseCode();
            try (InputStream response = status >= 400 ? connection.getErrorStream() : connection.getInputStream()) {
                if (response != null) response.close();
            } finally {
                connection.disconnect();
            }
            return new Result(status, elapsedMs(started), status >= 200 && status < 300 ? null : "HTTP_" + status);
        } catch (Exception e) {
            return new Result(null, elapsedMs(started), e.getClass().getSimpleName());
        }
    }

    private static SSLSocketFactory defaultSslSocketFactory() {
        try {
            return SSLContext.getDefault().getSocketFactory();
        } catch (Exception e) {
            throw new IllegalStateException("Default TLS context is unavailable", e);
        }
    }

    private static long elapsedMs(long started) { return Math.max(0, (System.nanoTime() - started) / 1_000_000); }

    /**
     * Keeps the request URI and TLS hostname as the customer's hostname while forcing the TCP connect to the address
     * checked by {@link WebhookUrlGuard}. This prevents a second DNS answer from redirecting the connection to a private host.
     */
    private static final class PinnedSslSocketFactory extends SSLSocketFactory {
        private final SSLSocketFactory delegate;
        private final String hostname;
        private final InetAddress address;
        private final int connectTimeoutMs;

        private PinnedSslSocketFactory(SSLSocketFactory delegate, String hostname, InetAddress address, int connectTimeoutMs) {
            this.delegate = delegate;
            this.hostname = hostname;
            this.address = address;
            this.connectTimeoutMs = connectTimeoutMs;
        }

        @Override
        public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }

        @Override
        public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }

        @Override
        public Socket createSocket() throws IOException { return delegate.createSocket(); }

        @Override
        public Socket createSocket(String ignoredHost, int port) throws IOException { return connect(port, null, 0); }

        @Override
        public Socket createSocket(String ignoredHost, int port, InetAddress localAddress, int localPort) throws IOException {
            return connect(port, localAddress, localPort);
        }

        @Override
        public Socket createSocket(InetAddress ignoredAddress, int port) throws IOException { return connect(port, null, 0); }

        @Override
        public Socket createSocket(InetAddress ignoredAddress, int port, InetAddress localAddress, int localPort) throws IOException {
            return connect(port, localAddress, localPort);
        }

        @Override
        public Socket createSocket(Socket existing, String ignoredHost, int port, boolean autoClose) throws IOException {
            if (existing != null && existing.isConnected() && address.equals(existing.getInetAddress())) {
                return configure((SSLSocket) delegate.createSocket(existing, hostname, port, autoClose));
            }
            if (existing != null && autoClose) existing.close();
            return connect(port, null, 0);
        }

        private Socket connect(int port, InetAddress localAddress, int localPort) throws IOException {
            Socket raw = new Socket();
            if (localAddress != null) raw.bind(new InetSocketAddress(localAddress, localPort));
            raw.connect(new InetSocketAddress(address, port), connectTimeoutMs);
            return configure((SSLSocket) delegate.createSocket(raw, hostname, port, true));
        }

        private SSLSocket configure(SSLSocket socket) {
            // The delegate receives the original hostname, which preserves certificate verification. Set SNI explicitly
            // for DNS names; IP-literal destinations do not have a DNS name to send as SNI.
            if (!isIpLiteral(hostname)) {
                SSLParameters parameters = socket.getSSLParameters();
                parameters.setServerNames(List.of(new SNIHostName(hostname)));
                socket.setSSLParameters(parameters);
            }
            return socket;
        }

        private static boolean isIpLiteral(String value) {
            if (value == null || value.indexOf(':') >= 0) return true;
            return value.matches("[0-9.]+");
        }
    }
}
