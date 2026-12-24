package lk.vatmatch.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Only what the skeleton needs. Sign-in and roles are added in the task for the security package.
 */
@Configuration
class SecurityConfiguration {

  @Bean
  SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
    http.authorizeHttpRequests(requests ->
            requests
                .requestMatchers("/api/info", "/actuator/health/**", "/actuator/health")
                .permitAll()
                .anyRequest()
                .denyAll())
        .csrf(Customizer.withDefaults());
    return http.build();
  }
}
