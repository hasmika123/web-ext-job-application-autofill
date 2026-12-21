package com.dossier.api.service.ent.integrations;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Computes the documented t=unix,v1=hex HMAC-SHA256 header for an outbound webhook body. */
public final class WebhookSignature {

    private WebhookSignature() {}

    public static String header(String secret, long unixSeconds, String body) {
        if (secret == null || secret.isBlank()) throw new IllegalArgumentException("webhook secret is required");
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal((unixSeconds + "." + body).getBytes(StandardCharsets.UTF_8));
            return "t=" + unixSeconds + ",v1=" + HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("Could not sign webhook payload", e);
        }
    }

    public static boolean matches(String secret, long unixSeconds, String body, String signature) {
        return MessageDigest.isEqual(header(secret, unixSeconds, body).getBytes(StandardCharsets.UTF_8), (signature == null ? "" : signature).getBytes(StandardCharsets.UTF_8));
    }
}
