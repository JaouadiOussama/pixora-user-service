package io.github.jaouadioussama.pixora.user.config;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/** Replaces the Keycloak-backed decoder in slice tests with one that trusts {@link #TOKENS}. */
@TestConfiguration
class TestJwtDecoderConfig {

  static final TestTokens TOKENS = new TestTokens();

  @Bean
  JwtDecoder jwtDecoder() {
    return TOKENS.decoder();
  }
}
