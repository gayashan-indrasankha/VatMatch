package lk.vatmatch.security;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import lk.vatmatch.common.DemoFullException;
import lk.vatmatch.common.Problems;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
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
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.firewall.RequestRejectedHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.FlashMap;
import org.springframework.web.servlet.FlashMapManager;

/**
 * The rules of docs/security.md "Who may do what". The first rule that fits a request decides, and
 * the last one refuses everything, so an endpoint that a later task adds is closed until a rule
 * names it. Sign-in and sign-out are in {@link CodeSignInController} and {@link SignInController}.
 */
@Configuration
@EnableConfigurationProperties(Limits.class)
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

  /**
   * Spring MVC looks into the session at the start of every request, for values that a redirect
   * left there. The screens use none. The look would read the database for the page, its files and
   * /api/info, which must answer without it, and would read it again on the way to the error page.
   */
  @Bean(name = DispatcherServlet.FLASH_MAP_MANAGER_BEAN_NAME)
  FlashMapManager flashMapManager() {
    return new FlashMapManager() {
      @Override
      public FlashMap retrieveAndUpdate(HttpServletRequest request, HttpServletResponse response) {
        return null;
      }

      @Override
      public void saveOutputFlashMap(
          FlashMap flashMap, HttpServletRequest request, HttpServletResponse response) {}
    };
  }

  @Bean
  SecurityContextRepository securityContextRepository(AccountService accounts, Clock clock) {
    return new AccountSessions(accounts, clock);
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
                .requestMatchers(
                    HttpMethod.POST,
                    "/api/login",
                    "/api/sign-in",
                    "/api/sign-in/code",
                    "/api/sign-in/resend")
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
                // Everybody who is signed in, so an administrator reads every screen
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
                // The two roles of the work. An administrator changes no record (R25)
                .requestMatchers(HttpMethod.POST, "/api/demo/reset")
                .hasAnyRole("PREPARER", "APPROVER")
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
}
