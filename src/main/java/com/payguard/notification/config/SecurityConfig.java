package com.payguard.notification.config;

import com.payguard.notification.security.InternalServiceTokenFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    /**
     * Locks down two previously open surfaces, matching the reconciliation service.
     *
     * <ul>
     *   <li>{@code /internal/**} was {@code permitAll()}. That left {@code
     *       POST /internal/v1/dlq/{topic}/replay} unauthenticated: an attacker with network reach
     *       into the cluster could hand it any JSON body and any {@code merchant_id} and have
     *       PayGuard render a template and send it, from PayGuard's own mail domain, to a recipient
     *       derived from that body. It now requires the shared internal service token.
     *   <li>{@code /actuator/**} was fully open, exposing every enabled endpoint anonymously. Only
     *       the probe and scrape endpoints stay anonymous.
     * </ul>
     */
    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http, @Value("${payguard.internal.service-token:}") String internalServiceToken)
            throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health/**", "/actuator/info", "/actuator/prometheus")
                        .permitAll()
                        .requestMatchers("/internal/**")
                        .hasAuthority(InternalServiceTokenFilter.ROLE)
                        .anyRequest()
                        .authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
                .addFilterBefore(
                        new InternalServiceTokenFilter(internalServiceToken),
                        UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
