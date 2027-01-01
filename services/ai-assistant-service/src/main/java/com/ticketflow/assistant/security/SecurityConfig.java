package com.ticketflow.assistant.security;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.util.Assert;

@Configuration
public class SecurityConfig {
    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    @Bean
    JwtDecoder jwtDecoder(
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuer,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwks,
            @Value("${ticketflow.security.audience}") String audience) {
        Assert.hasText(audience, "A non-empty JWT audience is required");
        var decoder = NimbusJwtDecoder.withJwkSetUri(jwks).jwsAlgorithm(SignatureAlgorithm.RS256).build();
        OAuth2TokenValidator<Jwt> required = jwt -> {
            String subject = jwt.getSubject();
            boolean valid = jwt.getExpiresAt() != null && subject != null && !subject.isBlank()
                    && subject.length() <= 255 && issuer.length() <= 512
                    && jwt.getAudience() != null && jwt.getAudience().contains(audience);
            return valid ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_token", "Invalid required identity, expiration or audience", null));
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ofSeconds(30)), new JwtIssuerValidator(issuer), required));
        return decoder;
    }

    @Bean
    SecurityFilterChain assistantSecurity(HttpSecurity http) throws Exception {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Object realm = jwt.getClaims().get("realm_access");
            Object roles = realm instanceof Map<?, ?> map ? map.get("roles") : null;
            return roles instanceof Collection<?> values
                    ? values.stream().filter(String.class::isInstance).map(String.class::cast)
                            .filter(Set.of("CUSTOMER", "ORGANIZER", "ADMIN")::contains).distinct()
                            .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                            .map(org.springframework.security.core.GrantedAuthority.class::cast).toList()
                    : List.of();
        });
        return http.csrf(csrf -> csrf.disable()) // Stateless Bearer API; no authentication cookies.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable())
                .httpBasic(basic -> basic.disable()).formLogin(form -> form.disable()).logout(logout -> logout.disable())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        // Tout utilisateur connecté ; ses droits réels restent ceux de son jeton.
                        .requestMatchers("/api/assistant/**").authenticated()
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(converter))
                        // Mêmes réponses 401 et 403 que Spring, avec une trace côté serveur.
                        .authenticationEntryPoint((request, response, error) -> {
                            log.warn("401 sent to the client, {} {}", request.getMethod(), request.getRequestURI());
                            new BearerTokenAuthenticationEntryPoint().commence(request, response, error);
                        })
                        .accessDeniedHandler((request, response, error) -> {
                            log.warn("403 sent to the client, {} {}", request.getMethod(), request.getRequestURI());
                            new BearerTokenAccessDeniedHandler().handle(request, response, error);
                        }))
                .build();
    }
}
