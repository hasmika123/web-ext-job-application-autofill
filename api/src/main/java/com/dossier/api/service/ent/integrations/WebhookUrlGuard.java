package com.dossier.api.service.ent.integrations;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/** Validates webhook destinations against the outbound SSRF policy. */
@Component
public final class WebhookUrlGuard {

    public interface AddressResolver {
        List<InetAddress> resolve(String host) throws Exception;
    }

    public record Checked(URI uri, List<InetAddress> addresses) {}

    private final AddressResolver resolver;

    public WebhookUrlGuard() {
        this(host -> List.of(InetAddress.getAllByName(host)));
    }

    WebhookUrlGuard(AddressResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver);
    }

    public Checked check(String raw) {
        URI uri = parse(raw);
        List<InetAddress> first = resolve(uri.getHost());
        List<InetAddress> second = resolve(uri.getHost());
        if (!sameAddresses(first, second)) throw new UrlNotAllowedException("DNS_CHANGED");
        if (first.isEmpty() || first.stream().anyMatch(address -> !isPublic(address))) throw new UrlNotAllowedException("PRIVATE_ADDRESS");
        return new Checked(uri, second);
    }

    private URI parse(String raw) {
        if (raw == null || raw.isBlank()) throw new UrlNotAllowedException("MISSING_URL");
        final URI uri;
        try {
            uri = new URI(raw.strip());
        } catch (URISyntaxException e) {
            throw new UrlNotAllowedException("MALFORMED_URL");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) throw new UrlNotAllowedException("HTTPS_REQUIRED");
        if (uri.getHost() == null || uri.getHost().isBlank()) throw new UrlNotAllowedException("HOST_REQUIRED");
        if (uri.getUserInfo() != null) throw new UrlNotAllowedException("USERINFO_NOT_ALLOWED");
        if (uri.getPort() != -1 && (uri.getPort() < 1 || uri.getPort() > 65535)) throw new UrlNotAllowedException("PORT_INVALID");
        return uri;
    }

    private List<InetAddress> resolve(String host) {
        try {
            return resolver.resolve(host).stream().sorted(Comparator.comparing(InetAddress::getHostAddress)).toList();
        } catch (Exception e) {
            throw new UrlNotAllowedException("DNS_FAILED");
        }
    }

    private static boolean sameAddresses(List<InetAddress> a, List<InetAddress> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!Arrays.equals(a.get(i).getAddress(), b.get(i).getAddress())) return false;
        return true;
    }

    public static boolean isPublic(InetAddress address) {
        if (address == null || address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isSiteLocalAddress() || address.isMulticastAddress()) return false;
        byte[] b = address.getAddress();
        if (b.length == 4) return isPublicIpv4(b);
        if (address instanceof Inet6Address) {
            // IPv4-mapped IPv6 addresses must use the IPv4 policy too; otherwise ::ffff:10.0.0.1 could bypass it.
            boolean mapped = true;
            for (int i = 0; i < 10; i++) if (b[i] != 0) mapped = false;
            if (mapped && (b[10] & 255) == 255 && (b[11] & 255) == 255) return isPublicIpv4(new byte[] { b[12], b[13], b[14], b[15] });
            // fc00::/7 is IPv6 unique-local; fe80::/10 is link-local (the JDK check above covers the latter).
            return (b[0] & 0xfe) != 0xfc;
        }
        return false;
    }

    private static boolean isPublicIpv4(byte[] b) {
        int a = b[0] & 255, c = b[1] & 255, d = b[2] & 255;
        if (a == 0 || a == 10 || a == 127 || (a == 100 && c >= 64 && c <= 127) || (a == 169 && c == 254) ||
            (a == 172 && c >= 16 && c <= 31) || (a == 192 && c == 0 && d == 0) || (a == 192 && c == 168) ||
            (a == 192 && c == 88 && d == 99) || (a == 198 && c >= 18 && c <= 19) ||
            (a == 198 && c == 51 && d == 100) || (a == 203 && c == 0 && d == 113) || a >= 240) return false;
        return true;
    }

    public static final class UrlNotAllowedException extends IllegalArgumentException {
        private final String reason;
        public UrlNotAllowedException(String reason) { super(reason); this.reason = reason; }
        public String reason() { return reason; }
    }
}
