package io.github.jaouadioussama.pixora.user.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/** Verifies access tokens against Keycloak's signing keys. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PixoraSecurityProperties.class)
class JwtDecoderConfig {

  /** Reads the signing keys lazily, so the service starts even when Keycloak is not up yet. */
  @Bean
  JwtDecoder jwtDecoder(PixoraSecurityProperties properties) {
    NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(properties.jwksUri()).build();
    decoder.setJwtValidator(PixoraJwtValidator.create(properties.issuer(), properties.audience()));
    return decoder;
  }
}
