package io.github.jaouadioussama.pixora.user.config;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;

/**
 * The checks on a Pixora access token besides its signature: {@code iss}, {@code aud}, {@code exp}.
 */
final class PixoraJwtValidator {

  private PixoraJwtValidator() {}

  static OAuth2TokenValidator<Jwt> create(String issuer, String audience) {
    OAuth2TokenValidator<Jwt> audienceValidator =
        new JwtClaimValidator<List<String>>(
            "aud", audiences -> audiences != null && audiences.contains(audience));
    // The timestamp validator lets a token without exp through, so require it.
    OAuth2TokenValidator<Jwt> expiryRequired =
        new JwtClaimValidator<@Nullable Instant>("exp", Objects::nonNull);
    // The default validator checks the issuer and the expiry and not-before times.
    return new DelegatingOAuth2TokenValidator<>(
        JwtValidators.createDefaultWithIssuer(issuer), audienceValidator, expiryRequired);
  }
}
