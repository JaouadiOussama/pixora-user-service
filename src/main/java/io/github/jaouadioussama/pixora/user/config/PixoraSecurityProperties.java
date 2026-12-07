package io.github.jaouadioussama.pixora.user.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where the access tokens come from. The issuer and the JWKS location are separate because the keys
 * may be fetched from another host than the one named in the {@code iss} claim.
 *
 * @param issuer the exact {@code iss} value of Pixora access tokens
 * @param jwksUri where Keycloak publishes its signing keys
 * @param audience the {@code aud} value this API requires
 */
@ConfigurationProperties("pixora.security")
record PixoraSecurityProperties(String issuer, String jwksUri, String audience) {}
