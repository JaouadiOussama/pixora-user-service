package io.github.jaouadioussama.pixora.user.config;

import static io.github.jaouadioussama.pixora.user.config.TestTokens.AUDIENCE;
import static io.github.jaouadioussama.pixora.user.config.TestTokens.ISSUER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

class PixoraJwtValidatorTest {

  private final TestTokens tokens = new TestTokens();
  private final JwtDecoder decoder = tokens.decoder();
  private final Instant inFiveMinutes = Instant.now().plus(Duration.ofMinutes(5));

  @Test
  void shouldAcceptTokenWithIssuerAudienceAndFutureExpiry() {
    Jwt jwt = decoder.decode(tokens.valid());

    assertThat(jwt.getSubject()).isEqualTo("4d6f6e61-0000-7000-8000-000000000001");
  }

  @Test
  void shouldRejectTokenWithWrongAudience() {
    String token = tokens.token(ISSUER, "another-api", inFiveMinutes);

    assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
  }

  @Test
  void shouldRejectTokenWithWrongIssuer() {
    String token = tokens.token("http://evil.test/realms/pixora", AUDIENCE, inFiveMinutes);

    assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
  }

  @Test
  void shouldRejectExpiredToken() {
    String token = tokens.token(ISSUER, AUDIENCE, Instant.now().minus(Duration.ofMinutes(5)));

    assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
  }

  @Test
  void shouldRejectTokenWithoutExpiry() {
    String token = tokens.token(ISSUER, AUDIENCE, null);

    assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
  }

  @Test
  void shouldRejectTokenSignedByAnotherKey() {
    String token = new TestTokens().valid();

    assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
  }
}
