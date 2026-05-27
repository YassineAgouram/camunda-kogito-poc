package com.poc.camunda.config;

import org.camunda.bpm.webapp.impl.security.auth.ContainerBasedAuthenticationFilter;
import org.springframework.boot.autoconfigure.security.SecurityProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.filter.ForwardedHeaderFilter;

import jakarta.servlet.Filter;
import java.util.Collections;

/**
 * Security Configuration — Camunda 7 (Epic 2.2)
 *
 * - REST API /api/** protégé par JWT Keycloak
 * - Camunda Cockpit /camunda/** protégé par ContainerBasedAuth
 * - Actuator /actuator/health public, /actuator/prometheus sécurisé
 * - Roles mappés depuis JWT claims "roles"
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /**
     * Chaîne de sécurité principale : API REST + OAuth2 JWT
     */
    @Bean
    @Order(1)
    public SecurityFilterChain apiSecurityFilterChain(HttpSecurity http) throws Exception {
        http
            .securityMatcher("/api/**", "/engine-rest/**")
            .csrf(csrf -> csrf.disable())
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/loans/*/review").hasAnyRole("LOAN_OFFICER", "ADMIN")
                .requestMatchers("/api/**").authenticated()
                .requestMatchers("/engine-rest/**").hasAnyRole("ADMIN", "LOAN_OFFICER")
                .anyRequest().authenticated()
            )
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
            );

        return http.build();
    }

    /**
     * Chaîne pour les endpoints de management Camunda Cockpit
     */
    @Bean
    @Order(2)
    public SecurityFilterChain cockpitSecurityFilterChain(HttpSecurity http) throws Exception {
        http
            .securityMatcher("/camunda/**", "/app/**", "/lib/**", "/api/**")
            .csrf(csrf -> csrf.disable())
            .authorizeHttpRequests(auth -> auth
                .anyRequest().authenticated()
            )
            .formLogin(form -> form
                .loginPage("/camunda/app/welcome/default/")
                .defaultSuccessUrl("/camunda/app/cockpit/default/")
            );

        return http.build();
    }

    /**
     * Chaîne pour les actuators (santé publique, métriques sécurisées)
     */
    @Bean
    @Order(3)
    public SecurityFilterChain actuatorSecurityFilterChain(HttpSecurity http) throws Exception {
        http
            .securityMatcher("/actuator/**")
            .csrf(csrf -> csrf.disable())
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                .requestMatchers("/actuator/prometheus").hasRole("ACTUATOR")
                .anyRequest().hasRole("ADMIN")
            )
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
            );

        return http.build();
    }

    /**
     * Convertit les claims JWT "roles" en GrantedAuthority Spring Security.
     * Compatible avec le realm Keycloak loan-poc (claim: roles).
     */
    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter converter = new JwtGrantedAuthoritiesConverter();
        converter.setAuthoritiesClaimName("roles");
        converter.setAuthorityPrefix("ROLE_");

        JwtAuthenticationConverter jwtConverter = new JwtAuthenticationConverter();
        jwtConverter.setJwtGrantedAuthoritiesConverter(converter);
        return jwtConverter;
    }

    /**
     * Support des headers X-Forwarded-* (requis derrière Ingress K8s)
     */
    @Bean
    public ForwardedHeaderFilter forwardedHeaderFilter() {
        return new ForwardedHeaderFilter();
    }
}
