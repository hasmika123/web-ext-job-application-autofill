package com.dossier.api.service.ent.integrations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class WebhookUrlGuardTest {

    @Test
    void onlyHttpsPublicStableDestinationsPass() throws Exception {
        WebhookUrlGuard guard = new WebhookUrlGuard(host -> List.of(InetAddress.getByAddress(host, new byte[] { 8, 8, 8, 8 })));

        assertThat(guard.check("https://hooks.example.test/events").uri().getScheme()).isEqualTo("https");
        assertThatThrownBy(() -> guard.check("http://hooks.example.test/events")).hasMessage("HTTPS_REQUIRED");
    }

    @Test
    void privateAndCarrierGradeAddressesAreRejected() {
        for (byte[] address : List.of(new byte[] { 0, 1, 2, 3 }, new byte[] { 10, 0, 0, 1 }, new byte[] { 100, 64, 0, 1 }, new byte[] { (byte) 192, (byte) 168, 1, 1 })) {
            assertThat(WebhookUrlGuard.isPublic(address(address))).isFalse();
        }
    }

    @Test
    void mappedIpv4AddressesUseTheSamePrivateAddressPolicy() {
        assertThat(WebhookUrlGuard.isPublic(address(new byte[] { 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, (byte) 255, (byte) 255, 10, 0, 0, 1 }))).isFalse();
    }

    @Test
    void dnsRebindingBetweenResolutionsIsRejected() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        WebhookUrlGuard guard = new WebhookUrlGuard(host -> List.of(InetAddress.getByAddress(host, new byte[] { 8, 8, 8, (byte) calls.incrementAndGet() })));

        assertThatThrownBy(() -> guard.check("https://hooks.example.test/events")).hasMessage("DNS_CHANGED");
    }

    private static InetAddress address(byte[] bytes) {
        try { return InetAddress.getByAddress(bytes); } catch (Exception e) { throw new AssertionError(e); }
    }
}
