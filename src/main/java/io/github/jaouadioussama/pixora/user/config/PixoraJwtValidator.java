package io.github.jaouadioussama.pixora.user.config;

import java.util.List;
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
    // The default validator checks the issuer and the expiry and not-before times.
    return new DelegatingOAuth2TokenValidator<>(
        JwtValidators.createDefaultWithIssuer(issuer), audienceValidator);
  }
}
