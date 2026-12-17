package com.vigil.identity.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vigil.api.error.ApiProblem;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

@Configuration(proxyBeanMethods = false)
public class SecurityConfiguration {
    private static final PathPatternRequestMatcher ACTUATOR = PathPatternRequestMatcher.withDefaults().matcher("/actuator/**");

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper json,
            @Value("${vigil.security.cors-allowed-origin}") String origin) throws Exception {
        return http
                .addFilterBefore(corsFilter(origin, json), CsrfFilter.class)
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/health", "/api/v1/health/db", "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login").permitAll()
                        .requestMatchers(ACTUATOR).denyAll()
                        .anyRequest().hasAuthority("SCOPE_" + JwtConfiguration.SCOPE))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, ex) -> writeProblem(json, request, response, HttpStatus.UNAUTHORIZED))
                        .accessDeniedHandler((request, response, ex) -> writeProblem(json, request, response, HttpStatus.FORBIDDEN)))
                .oauth2ResourceServer(server -> server
                        .authenticationEntryPoint((request, response, ex) -> writeProblem(json, request, response, HttpStatus.UNAUTHORIZED))
                        .accessDeniedHandler((request, response, ex) -> writeProblem(json, request, response, HttpStatus.FORBIDDEN))
                        .jwt(jwt -> {}))
                .build();
    }

    private static CorsFilter corsFilter(String origin, ObjectMapper json) {
        CorsConfiguration cors = new CorsConfiguration();
        if (!origin.isBlank()) {
            URI uri = URI.create(origin);
            if (!("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()))
                    || uri.getHost() == null || !origin.equals(uri.getScheme() + "://" + uri.getRawAuthority())
                    || uri.getRawUserInfo() != null) {
                throw new IllegalStateException("CORS_ALLOWED_ORIGIN must be a single HTTP(S) origin.");
            }
            cors.setAllowedOrigins(List.of(origin));
        }
        cors.setAllowedMethods(List.of("GET", "POST", "PATCH", "PUT", "DELETE"));
        cors.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE));
        cors.setExposedHeaders(List.of(HttpHeaders.WWW_AUTHENTICATE, HttpHeaders.RETRY_AFTER));
        cors.setAllowCredentials(false);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        CorsFilter filter = new CorsFilter(source);
        filter.setCorsProcessor(new DefaultCorsProcessor() {
            @Override
            protected void rejectRequest(ServerHttpResponse response) throws IOException {
                response.setStatusCode(HttpStatus.FORBIDDEN);
                response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
                json.writeValue(response.getBody(), problem(HttpStatus.FORBIDDEN));
            }
        });
        return filter;
    }

    private static void writeProblem(ObjectMapper json, HttpServletRequest request, HttpServletResponse response,
                                     HttpStatus requestedStatus) throws IOException {
        HttpStatus status = ACTUATOR.matches(request) ? HttpStatus.NOT_FOUND : requestedStatus;
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        if (status == HttpStatus.UNAUTHORIZED) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        json.writeValue(response.getOutputStream(), problem(status));
    }

    private static ApiProblem problem(HttpStatus status) {
        String detail = switch (status) {
            case UNAUTHORIZED -> "Authentication is required or invalid.";
            case FORBIDDEN -> "Access is forbidden.";
            default -> "The requested resource was not found.";
        };
        return new ApiProblem("about:blank", status.getReasonPhrase(), status.value(), detail, status.name(), Map.of());
    }
}
