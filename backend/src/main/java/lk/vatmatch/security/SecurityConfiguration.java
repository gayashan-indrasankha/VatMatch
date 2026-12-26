package lk.vatmatch.security;

import jakarta.servlet.DispatcherType;
import java.time.Duration;
import lk.vatmatch.common.DemoFullException;
import lk.vatmatch.common.Problems;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.server.Cookie.SameSite;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.server.servlet.ConfigurableServletWebServerFactory;
import org.springframework.boot.web.server.servlet.Session;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.firewall.RequestRejectedHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

/**
 * The rules of docs/security.md "Who may do what". The first rule that fits a request decides, and
 * the last one refuses everything, so an endpoint that a later task adds is closed until a rule
 * names it. Sign-in and sign-out are in {@link SignInController}.
 */
@Configuration
class SecurityConfiguration {

  /** Exactly the line in docs/security.md. */
  static final String CONTENT_SECURITY_POLICY =
      "default-src 'self'; img-src 'self' data:; frame-ancestors 'none'; base-uri 'self';"
          + " form-action 'self'";

  @Bean
  Mode mode(@Value("${vatmatch.demo:false}") String demo) {
    // Read as ConditionalOnDemo does: only "true" (any case) is demo mode, not "on" or "1".
    return new Mode("true".equalsIgnoreCase(demo));
  }

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }

  /** The token store of the screens. It is a bean so that sign-in can replace the token. */
  @Bean
  CookieCsrfTokenRepository csrfTokens() {
    return CookieCsrfTokenRepository.withHttpOnlyFalse();
  }

  /**
   * The firewall refuses strange paths such as /api/me;x=1 before the filter chain runs, so the
   * chain's own headers and error handler are not used. This answers them in the problem format,
   * with the same headers.
   */
  @Bean
  RequestRejectedHandler requestRejectedHandler(Problems problems) {
    return (request, response, rejected) -> {
      response.setHeader("Content-Security-Policy", CONTENT_SECURITY_POLICY);
      response.setHeader("X-Content-Type-Options", "nosniff");
      response.setHeader("Referrer-Policy", "same-origin");
      if (request.isSecure()) {
        response.setHeader("Strict-Transport-Security", "max-age=31536000");
      }
      problems.write(
          response,
          HttpStatus.BAD_REQUEST,
          "INVALID_REQUEST",
          Problems.sentenceFor(HttpStatus.BAD_REQUEST));
    };
  }

  @Bean
  SecurityContextRepository securityContextRepository() {
    return new HttpSessionSecurityContextRepository();
  }

  @Bean
  AuthenticationManager authenticationManager(
      UserDetailsService accounts, PasswordEncoder encoder) {
    DaoAuthenticationProvider provider = new DaoAuthenticationProvider(accounts);
    provider.setPasswordEncoder(encoder);
    return new ProviderManager(provider);
  }

  @Bean
  SecurityFilterChain filterChain(
      HttpSecurity http,
      SecurityContextRepository contextRepository,
      CookieCsrfTokenRepository csrfTokens,
      RefusalHistory refusals,
      Problems problems)
      throws Exception {
    http.securityContext(context -> context.securityContextRepository(contextRepository))
        .csrf(csrf -> csrf.spa().csrfTokenRepository(csrfTokens))
        .headers(headers ->
            headers
                .contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY))
                .contentTypeOptions(Customizer.withDefaults())
                .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.SAME_ORIGIN))
                // Spring sends this only on a secure request, as the standard asks.
                .httpStrictTransportSecurity(
                    hsts -> hsts.maxAgeInSeconds(31536000).includeSubDomains(false)))
        .addFilterAfter(new CsrfCookieFilter(), CsrfFilter.class)
        .logout(logout -> logout.disable())
        .requestCache(cache -> cache.disable())
        .exceptionHandling(handling ->
            handling
                .authenticationEntryPoint((request, response, exception) ->
                    problems.write(
                        response,
                        HttpStatus.UNAUTHORIZED,
                        "NOT_SIGNED_IN",
                        Problems.sentenceFor(HttpStatus.UNAUTHORIZED)))
                .accessDeniedHandler((request, response, exception) -> {
                  if (exception instanceof CsrfException) {
                    problems.write(
                        response,
                        HttpStatus.FORBIDDEN,
                        "CSRF_TOKEN_MISSING",
                        "The request did not carry the security token of this page."
                            + " Reload the page and try again.");
                  } else {
                    try {
                      refusals.write(request);
                    } catch (DemoFullException full) {
                      // The demo cannot keep one more event, so nothing is judged or written.
                      problems.write(
                          response,
                          HttpStatus.INSUFFICIENT_STORAGE,
                          "DEMO_FULL",
                          full.getMessage());
                      return;
                    }
                    problems.write(
                        response,
                        HttpStatus.FORBIDDEN,
                        "WRONG_ROLE",
                        Problems.sentenceFor(HttpStatus.FORBIDDEN));
                  }
                }))
        .authorizeHttpRequests(rules ->
            rules
                // The container's own forward to /error, after an answer failed. It keeps the
                // method of the request, so without this a failed POST would meet the last rule.
                .dispatcherTypeMatchers(DispatcherType.ERROR)
                .permitAll()
                // Open to everybody
                .requestMatchers(HttpMethod.GET, "/api/info")
                .permitAll()
                .requestMatchers(HttpMethod.POST, "/api/login")
                .permitAll()
                .requestMatchers(
                    HttpMethod.GET,
                    "/actuator/health",
                    "/actuator/health/**",
                    "/v3/api-docs",
                    "/v3/api-docs/**",
                    "/v3/api-docs.yaml",
                    "/swagger-ui.html",
                    "/swagger-ui/**")
                .permitAll()
                // Approver only, and preparer only
                .requestMatchers(HttpMethod.GET, "/api/months/*/record-ids")
                .hasRole("APPROVER")
                .requestMatchers(HttpMethod.POST, "/api/approvals")
                .hasRole("APPROVER")
                .requestMatchers(HttpMethod.POST, "/api/months/*/purchases")
                .hasRole("PREPARER")
                .requestMatchers(HttpMethod.POST, "/api/supplier-documents")
                .hasRole("PREPARER")
                .requestMatchers(HttpMethod.POST, "/api/records/*/notes")
                .hasRole("PREPARER")
                // Both roles
                .requestMatchers(HttpMethod.POST, "/api/logout")
                .authenticated()
                .requestMatchers(
                    HttpMethod.GET,
                    "/api/me",
                    "/api/history",
                    "/api/record-history",
                    "/api/months",
                    "/api/months/*/overview",
                    "/api/months/*/suppliers",
                    "/api/months/*/records",
                    "/api/months/*/supplier-list",
                    "/api/months/*/supplier-list.csv",
                    "/api/records/*",
                    "/api/imports",
                    "/api/imports/*/problems",
                    "/api/unrecorded-invoices",
                    "/api/waiting-credit-notes",
                    "/api/approvals/changed-later",
                    "/api/demo/samples",
                    "/api/demo/samples/*")
                .authenticated()
                .requestMatchers(HttpMethod.POST, "/api/demo/reset")
                .authenticated()
                // Everything else below /api and /actuator is closed
                .requestMatchers("/api/**", "/actuator/**")
                .denyAll()
                // The screens. A page is only read
                .requestMatchers(HttpMethod.GET, "/**")
                .permitAll()
                .anyRequest()
                .denyAll());
    return http.build();
  }

  /**
   * T15: the session cookie cannot be read by a script, and a session ends after 30 idle minutes.
   */
  @Bean
  WebServerFactoryCustomizer<ConfigurableServletWebServerFactory> sessionCookie() {
    return factory -> {
      Session session = new Session();
      session.setTimeout(Duration.ofMinutes(30));
      session.getCookie().setHttpOnly(true);
      session.getCookie().setSecure(true);
      session.getCookie().setSameSite(SameSite.LAX);
      factory.setSession(session);
    };
  }
}
