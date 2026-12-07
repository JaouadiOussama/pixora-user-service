package io.github.jaouadioussama.pixora.user.config;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * Replaces the Keycloak-backed decoder in tests with one that trusts {@link #TOKENS}. It is
 * primary, so it also wins in a full application context.
 */
@TestConfiguration
public class TestJwtDecoderConfig {

  public static final TestTokens TOKENS = new TestTokens();

  @Bean
  @Primary
  JwtDecoder testJwtDecoder() {
    return TOKENS.decoder();
  }
}
