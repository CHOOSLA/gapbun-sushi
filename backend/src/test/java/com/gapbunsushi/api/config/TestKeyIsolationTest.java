package com.gapbunsushi.api.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class TestKeyIsolationTest {

    @Test
    void testsStayInSeedModeEvenWhenARealKeyIsPresent() {
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withSystemProperties("GOOGLE_PLACES_API_KEY=key-from-dotenv")
                .run(context -> {
                    assertThat(context.getEnvironment().getProperty("GOOGLE_PLACES_API_KEY")).isEqualTo("key-from-dotenv");
                    assertThat(context.getEnvironment().getProperty("app.places.api-key")).isEmpty();
                });
    }
}
