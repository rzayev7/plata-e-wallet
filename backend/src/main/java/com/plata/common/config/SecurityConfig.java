package com.plata.common.config;

import com.plata.common.exception.SecurityErrorResponder;
import com.plata.common.security.JwtAuthenticationFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final SecurityErrorResponder securityErrorResponder;

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // No cookies or sessions are used, so there is no browser-held credential for a
                // forged cross-site request to ride on. The bearer token has to be attached
                // deliberately by the client.
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // The only endpoints reachable without a token are the ones used to
                        // obtain or surrender one. Logout is here because a client whose access
                        // token has already expired must still be able to revoke its refresh
                        // token — the refresh token in the body is the credential.
                        .requestMatchers(
                                "/customers/create",
                                "/customers/login",
                                "/customers/refresh",
                                "/customers/logout"
                        ).permitAll()
                        .requestMatchers("/", "/*.html", "/css/**", "/js/**", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/ws/**", "/gs-guide-websocket/**", "/chat.html").permitAll()
                        // Role checks live on the controller methods as @PreAuthorize, so that
                        // the rule sits next to the thing it protects rather than in a list that
                        // has to be kept in step with the routes.
                        .anyRequest().authenticated()
                )
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(securityErrorResponder)
                        .accessDeniedHandler(securityErrorResponder))
                .addFilterBefore(
                        jwtAuthenticationFilter,
                        UsernamePasswordAuthenticationFilter.class
                );

        return http.build();
    }
}
