package com.dossier.api.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** The development API must build browser-facing links on the web app origin, never its API port. */
class DevelopmentProfileConfigurationTest {

    @Test
    void developmentMailBaseUrlDefaultsToTheWebApplication() throws IOException {
        try (InputStream resource = getClass().getResourceAsStream("/config/application-dev.yml")) {
            assertThat(resource).as("development profile must be on the test classpath").isNotNull();
            String config = new String(resource.readAllBytes(), StandardCharsets.UTF_8);

            assertThat(config).contains("base-url: ${MAIL_BASE_URL:http://localhost:3000}");
            assertThat(config).doesNotContain("base-url: http://127.0.0.1:8080");
        }
    }
}
