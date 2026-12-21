package com.dossier.api.service.ent.integrations;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class WebhookSignatureTest {

    @Test
    void createsTheDocumentedSignatureHeader() {
        String signature = WebhookSignature.header("secret", 1700000000L, "{\"ok\":true}");

        assertThat(signature).isEqualTo("t=1700000000,v1=c1afc7c2df3db0690d7d75954610ed1a1d959ce96355ccb8c0a8bc09fd0cfc27");
    }
}
