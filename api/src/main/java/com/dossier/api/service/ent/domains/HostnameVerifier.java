package com.dossier.api.service.ent.domains;

import com.dossier.api.service.settings.EnterpriseSettingKeys;
import com.dossier.api.service.settings.SettingsService;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * The two checks a custom domain must pass to go live (docs/enterprise-v2/10-domain-routing.md s4.1, s4.4):
 * <ol>
 *   <li><b>Ownership:</b> a TXT record at {@code _kiwiply-verify.{host}} equal to {@code kiwiply-verify={token}}.</li>
 *   <li><b>Routing:</b> the host CNAMEs to the edge name (following up to 3 hops), or, for a name that cannot use a CNAME (an apex), its A records
 *       contain the edge address.</li>
 * </ol>
 * The result code is what the Domains page explains: OK, TXT_MISSING, TXT_MISMATCH, CNAME_MISSING, CNAME_WRONG_TARGET:{target},
 * A_WRONG_IP:{ip}, DNS_NXDOMAIN, DNS_ERROR:{message}, PROXIED or CAA_BLOCKS_LE. The last two are advisory diagnostics: they never make
 * ownership or routing fail, but they explain why Let's Encrypt may not be able to issue a certificate.
 */
@Component
public class HostnameVerifier {

    public static final String TXT_PREFIX = "_kiwiply-verify.";
    public static final String TXT_VALUE_PREFIX = "kiwiply-verify=";
    static final int MAX_HOPS = 3;
    private static final Pattern CAA = Pattern.compile("^\\s*\\d+\\s+(issuewild|issue)\\s+(.+?)\\s*$", Pattern.CASE_INSENSITIVE);

    /** Cloudflare's published IPv4 ranges, the default proxy ranges from 10-domain-routing.md s4.2. */
    private static final List<Cidr> DEFAULT_PROXY_RANGES = List.of(
        Cidr.of("103.21.244.0/22"),
        Cidr.of("103.22.200.0/22"),
        Cidr.of("103.31.4.0/22"),
        Cidr.of("104.16.0.0/13"),
        Cidr.of("104.24.0.0/14"),
        Cidr.of("108.162.192.0/18"),
        Cidr.of("131.0.72.0/22"),
        Cidr.of("141.101.64.0/18"),
        Cidr.of("162.158.0.0/15"),
        Cidr.of("172.64.0.0/13"),
        Cidr.of("173.245.48.0/20"),
        Cidr.of("188.114.96.0/20"),
        Cidr.of("190.93.240.0/20"),
        Cidr.of("197.234.240.0/22"),
        Cidr.of("198.41.128.0/17")
    );

    public record Result(boolean owned, boolean routed, String code) {
        public boolean ok() {
            return owned && routed;
        }
    }

    private final DnsLookup dns;

    /** Optional for hand-built verifier tests; production reads the editable enterprise setting and falls back safely. */
    @Autowired(required = false)
    private SettingsService settings;

    public HostnameVerifier(DnsLookup dns) {
        this.dns = dns;
    }

    public Result verify(String host, String token, String edgeName, String edgeIp) {
        String edge = DnsjavaLookup.clean(edgeName == null ? "" : edgeName);
        DnsLookup.Answer txt = dns.txt(TXT_PREFIX + host);
        if (txt.outcome() == DnsLookup.Outcome.ERROR) return new Result(false, false, cut("DNS_ERROR:" + txt.error()));
        boolean owned = txt.values().stream().map(v -> v.replace("\"", "").trim()).anyMatch(v -> v.equals(TXT_VALUE_PREFIX + token));
        String ownerCode = owned ? null : txt.values().isEmpty() ? "TXT_MISSING" : "TXT_MISMATCH";

        String routeCode = null;
        boolean routed = false;
        DnsLookup.Answer cname = dns.cname(host);
        if (cname.outcome() == DnsLookup.Outcome.ERROR) return new Result(owned, false, cut("DNS_ERROR:" + cname.error()));
        if (!cname.values().isEmpty()) {
            String first = cname.values().get(0);
            String target = first;
            for (int hop = 0; hop < MAX_HOPS && target != null; hop++) {
                if (target.equals(edge)) {
                    routed = true;
                    break;
                }
                List<String> next = dns.cname(target).values();
                target = next.isEmpty() ? null : next.get(0);
            }
            if (!routed) routeCode = cut("CNAME_WRONG_TARGET:" + first);
        } else {
            DnsLookup.Answer a = dns.a(host);
            if (a.outcome() == DnsLookup.Outcome.ERROR) return new Result(owned, false, cut("DNS_ERROR:" + a.error()));
            if (a.values().contains(edgeIp)) routed = true;
            else if (a.values().isEmpty()) routeCode = a.outcome() == DnsLookup.Outcome.NXDOMAIN && txt.outcome() == DnsLookup.Outcome.NXDOMAIN ? "DNS_NXDOMAIN" : "CNAME_MISSING";
            else routeCode = cut("A_WRONG_IP:" + a.values().get(0));
        }
        if (owned && routed) return new Result(true, true, diagnostic(host));
        if ("DNS_NXDOMAIN".equals(routeCode)) return new Result(owned, routed, routeCode);
        return new Result(owned, routed, ownerCode != null ? ownerCode : routeCode);
    }

    private String diagnostic(String host) {
        if (dns.a(host).values().stream().anyMatch(this::isProxyAddress)) return "PROXIED";
        return caaBlocksLetsEncrypt(host) ? "CAA_BLOCKS_LE" : "OK";
    }

    private boolean isProxyAddress(String raw) {
        return proxyRanges().stream().anyMatch(range -> range.contains(raw));
    }

    private List<Cidr> proxyRanges() {
        if (settings == null) return DEFAULT_PROXY_RANGES;
        try {
            String[] configured = settings.getJson(EnterpriseSettingKeys.DOMAINS_PROXY_RANGES, String[].class);
            if (configured == null || configured.length == 0) return DEFAULT_PROXY_RANGES;
            List<Cidr> parsed = new ArrayList<>();
            for (String value : configured) {
                try {
                    parsed.add(Cidr.of(value));
                } catch (RuntimeException ignored) {
                    // A malformed legacy row must not turn a customer-facing DNS check into a 500.
                }
            }
            return parsed.isEmpty() ? DEFAULT_PROXY_RANGES : List.copyOf(parsed);
        } catch (RuntimeException ignored) {
            return DEFAULT_PROXY_RANGES;
        }
    }

    /** CAA is inherited from the hostname through the registered-domain apex. An unreadable CAA answer is advisory-only. */
    private boolean caaBlocksLetsEncrypt(String host) {
        String current = host;
        while (current != null && !current.isBlank()) {
            DnsLookup.Answer answer = dns.caa(current);
            if (answer.outcome() != DnsLookup.Outcome.ERROR && hasBlockingPolicy(answer.values())) return true;
            if (isApex(current)) return false;
            int dot = current.indexOf('.');
            if (dot < 0) return false;
            current = current.substring(dot + 1);
        }
        return false;
    }

    private static boolean hasBlockingPolicy(List<String> values) {
        boolean hasPolicy = false;
        boolean allowsLetsEncrypt = false;
        for (String value : values) {
            Matcher matcher = CAA.matcher(value == null ? "" : value);
            if (!matcher.matches()) continue;
            hasPolicy = true;
            String authority = matcher.group(2).replace("\"", "").trim();
            int parameter = authority.indexOf(';');
            if (parameter >= 0) authority = authority.substring(0, parameter).trim();
            if ("letsencrypt.org".equalsIgnoreCase(authority)) allowsLetsEncrypt = true;
        }
        return hasPolicy && !allowsLetsEncrypt;
    }

    /** Whether a name is an apex (a registered domain such as {@code acme.com} or {@code acme.co.uk}), which cannot carry a CNAME. */
    public static boolean isApex(String host) {
        String[] labels = host.toLowerCase(Locale.ROOT).split("\\.");
        if (labels.length <= 2) return true;
        String lastTwo = labels[labels.length - 2] + "." + labels[labels.length - 1];
        return labels.length == 3 && SECOND_LEVEL.contains(lastTwo);
    }

    /** Common two-label public suffixes (enough to recognise an apex like acme.co.uk; not the full public-suffix list). */
    static final List<String> SECOND_LEVEL = List.of(
        "co.uk", "org.uk", "ac.uk", "gov.uk", "com.au", "net.au", "org.au", "co.nz", "co.in", "net.in", "org.in", "co.za", "com.br", "com.mx", "co.jp",
        "com.sg", "com.cn", "com.hk", "co.kr", "com.tr", "com.ar", "co.il", "com.my", "com.ph", "co.id"
    );

    private record Cidr(int network, int mask) {
        static Cidr of(String value) {
            String[] parts = value.split("/", 2);
            int address = ipv4(parts[0]);
            int bits = Integer.parseInt(parts[1]);
            int mask = bits == 0 ? 0 : -1 << (32 - bits);
            return new Cidr(address & mask, mask);
        }

        boolean contains(String value) {
            try {
                return (ipv4(value) & mask) == network;
            } catch (RuntimeException e) {
                return false;
            }
        }

        private static int ipv4(String value) {
            String[] parts = value == null ? new String[0] : value.trim().split("\\.", -1);
            if (parts.length != 4) throw new IllegalArgumentException("not IPv4");
            int address = 0;
            for (String part : parts) {
                int octet = Integer.parseInt(part);
                if (octet < 0 || octet > 255) throw new IllegalArgumentException("not IPv4");
                address = (address << 8) | octet;
            }
            return address;
        }
    }

    private static String cut(String code) {
        return code.length() > 200 ? code.substring(0, 200) : code;
    }
}
