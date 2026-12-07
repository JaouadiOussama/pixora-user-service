package io.github.jaouadioussama.pixora.user.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * The service is a stateless OAuth2 resource server: every request except the health check needs a
 * valid Pixora access token (authentication.md section 9). Authentication failures are written by
 * {@link ProblemExceptionHandler}, like every other error.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

  @Bean
  SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      AuthenticationEntryPoint problemEntryPoint,
      AccessDeniedHandler problemAccessDeniedHandler)
      throws Exception {
    return http.authorizeHttpRequests(
            requests ->
                requests
                    .requestMatchers(HttpMethod.GET, "/actuator/health/**", "/actuator/health")
                    .permitAll()
                    .anyRequest()
                    .authenticated())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        // Bearer tokens only, no cookie to forge a request with.
        .csrf(AbstractHttpConfigurer::disable)
        .oauth2ResourceServer(
            oauth2 ->
                oauth2
                    .jwt(Customizer.withDefaults())
                    .authenticationEntryPoint(problemEntryPoint)
                    .accessDeniedHandler(problemAccessDeniedHandler))
        .exceptionHandling(
            handling ->
                handling
                    .authenticationEntryPoint(problemEntryPoint)
                    .accessDeniedHandler(problemAccessDeniedHandler))
        .build();
  }

  /**
   * Keeps the {@code WWW-Authenticate} header of RFC 6750, then lets the global handler write the
   * body.
   */
  @Bean
  AuthenticationEntryPoint problemEntryPoint(HandlerExceptionResolver handlerExceptionResolver) {
    BearerTokenAuthenticationEntryPoint bearer = new BearerTokenAuthenticationEntryPoint();
    return (request, response, exception) -> {
      bearer.commence(request, response, exception);
      handlerExceptionResolver.resolveException(request, response, null, exception);
    };
  }

  /** Same for 403: the bearer challenge header, then the global handler writes the body. */
  @Bean
  AccessDeniedHandler problemAccessDeniedHandler(
      HandlerExceptionResolver handlerExceptionResolver) {
    BearerTokenAccessDeniedHandler bearer = new BearerTokenAccessDeniedHandler();
    return (request, response, exception) -> {
      bearer.handle(request, response, exception);
      handlerExceptionResolver.resolveException(request, response, null, exception);
    };
  }
}
