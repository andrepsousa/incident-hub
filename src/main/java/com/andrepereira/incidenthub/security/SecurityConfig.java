package com.andrepereira.incidenthub.security;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;

@Configuration
@EnableConfigurationProperties(SecurityUsersProperties.class)
public class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(12); }

    @Bean
    UserDetailsService userDetailsService(SecurityUsersProperties properties) {
        var account = properties.operator();
        var viewer = properties.viewer();
        return new InMemoryUserDetailsManager(
                User.withUsername(account.username()).password(account.passwordHash()).roles("OPERATOR").build(),
                User.withUsername(viewer.username()).password(viewer.passwordHash()).roles("VIEWER").build());
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityErrorHandler errors) throws Exception {
        return http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/openapi.json").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/openapi.json").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/reports/backlog-oldest", "/api/reports/backlog-age", "/api/reports/backlog", "/api/reports/services", "/api/reports/resolution", "/api/reports/summary", "/api/me", "/api/csrf", "/api/incidents", "/api/incidents/*",
                                "/api/incidents/*/notes", "/api/incidents/*/status-history").hasAnyRole("VIEWER", "OPERATOR")
                        .requestMatchers(HttpMethod.HEAD, "/api/incidents", "/api/incidents/*",
                                "/api/incidents/*/notes", "/api/incidents/*/status-history").hasAnyRole("VIEWER", "OPERATOR")
                        .requestMatchers(HttpMethod.POST, "/api/incidents", "/api/incidents/*/notes").hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.PATCH, "/api/incidents/*/status").hasRole("OPERATOR")
                        .anyRequest().denyAll())
                .httpBasic(basic -> basic.authenticationEntryPoint(errors))
                .exceptionHandling(ex -> ex.authenticationEntryPoint(errors).accessDeniedHandler(errors))
                .csrf(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                // Sessions hold CSRF tokens only; every request supplies Basic credentials again.
                .securityContext(context -> context.securityContextRepository(new RequestAttributeSecurityContextRepository()))
                .requestCache(cache -> cache.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .build();
    }
}
