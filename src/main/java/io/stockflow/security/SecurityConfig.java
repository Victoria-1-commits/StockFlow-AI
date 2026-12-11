package io.stockflow.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import io.stockflow.mapper.AccountMapper;
import io.stockflow.web.Api;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;

@Configuration
@EnableMethodSecurity
@SecurityScheme(name="bearer", type=SecuritySchemeType.HTTP, scheme="bearer", bearerFormat="JWT")
public class SecurityConfig {
    public static final String ISSUER = "stockflow";

    @Bean
    SecretKey signingKey(@Value("${stockflow.secret}") String encoded) {
        byte[] bytes = Base64.getDecoder().decode(encoded);
        if (bytes.length < 32) throw new IllegalArgumentException("JWT_SECRET requires at least 32 random bytes, Base64 encoded");
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey key) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
            new JwtTimestampValidator(java.time.Duration.ZERO), new JwtIssuerValidator(ISSUER),
            jwt -> jwt.getExpiresAt() != null && jwt.getSubject() != null && jwt.getSubject().matches("[1-9][0-9]{0,17}")
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"))));
        return decoder;
    }

    @Bean
    BCryptPasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, AccountMapper accounts, ObjectMapper json,
                                  @Value("${springdoc.api-docs.enabled}") boolean docs) throws Exception {
        return http.csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> {
                auth.requestMatchers("/actuator/health", "/", "/index.html", "/ui/**").permitAll();
                auth.requestMatchers(org.springframework.http.HttpMethod.POST, "/api/auth/register", "/api/auth/login").permitAll();
                if (docs) auth.requestMatchers("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**").permitAll();
                auth.anyRequest().authenticated();
            })
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((req, res, ex) -> write(res, json, Api.Error.AUTH_FAILED))
                .accessDeniedHandler((req, res, ex) -> write(res, json, Api.Error.FORBIDDEN)))
            .oauth2ResourceServer(resource -> resource
                .authenticationEntryPoint((req, res, ex) -> write(res, json, Api.Error.AUTH_FAILED))
                .jwt(jwt -> jwt.jwtAuthenticationConverter(token -> {
                    long id = Long.parseLong(token.getSubject());
                    var user = accounts.byId(id);
                    if (user == null || !user.enabled()) {
                        throw new OAuth2AuthenticationException(new OAuth2Error("invalid_token"));
                    }
                    var authorities = new ArrayList<SimpleGrantedAuthority>();
                    accounts.roles(id).forEach(role -> authorities.add(new SimpleGrantedAuthority("ROLE_" + role)));
                    accounts.permissions(id).forEach(permission -> authorities.add(new SimpleGrantedAuthority(permission)));
                    reqIdentity(id, authorities);
                    return new JwtAuthenticationToken(token, authorities, token.getSubject());
                }))).build();
    }

    private static void reqIdentity(long id, ArrayList<SimpleGrantedAuthority> authorities) {
        if (org.springframework.web.context.request.RequestContextHolder.getRequestAttributes()
                instanceof org.springframework.web.context.request.ServletRequestAttributes attributes) {
            attributes.getRequest().setAttribute("actor", id);
            attributes.getRequest().setAttribute("roles", authorities.stream().map(SimpleGrantedAuthority::getAuthority)
                .filter(value -> value.startsWith("ROLE_")).map(value -> value.substring(5)).sorted().collect(java.util.stream.Collectors.joining(",")));
        }
    }

    private static void write(HttpServletResponse response, ObjectMapper json, Api.Error error) throws IOException {
        response.setStatus(error.status);
        if (error.status == 401) response.setHeader("WWW-Authenticate", "Bearer");
        response.setContentType("application/json;charset=UTF-8");
        json.writeValue(response.getOutputStream(), Api.error(error));
    }
}


