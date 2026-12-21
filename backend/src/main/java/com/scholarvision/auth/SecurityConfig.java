package com.scholarvision.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scholarvision.client.ModelCalls;
import com.scholarvision.exception.BusinessException;
import com.scholarvision.exception.GlobalExceptionHandler.Failure;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
class SecurityConfig {
    @Bean
    SecurityFilterChain security(HttpSecurity http, SessionStore sessions, ObjectMapper json) throws Exception {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(List.of("http://127.0.0.1:5173", "http://localhost:5173"));
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Request-Id", "Range", "X-Chunk-SHA256"));
        cors.setExposedHeaders(List.of("Retry-After"));

        RequestMatcher publicEntry = request -> HttpMethod.POST.matches(request.getMethod())
                && List.of("/api/user/register", "/api/user/login").contains(request.getRequestURI());

        // 媒体凭证只适用于签发时指定的 GET 路径。
        return http
                .csrf(csrf -> csrf.disable())
                .cors(config -> config.configurationSource(request -> cors))
                .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(config -> config.disable())
                .authorizeHttpRequests(config -> config.requestMatchers(publicEntry).permitAll()
                        .anyRequest().authenticated())
                .addFilterBefore(new OncePerRequestFilter() {
                    @Override
                    protected boolean shouldNotFilter(HttpServletRequest request) {
                        return publicEntry.matches(request);
                    }

                    @Override
                    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                                    FilterChain chain) throws ServletException, IOException {
                        String id;
                        try {
                            String header = request.getHeader(HttpHeaders.AUTHORIZATION);
                            String path = request.getRequestURI();
                            if (header == null && HttpMethod.GET.matches(request.getMethod())
                                    && path.matches("/api/videos/[1-9][0-9]*/(stream|audio)")) {
                                id = sessions.mediaOwner(request.getParameter("ticket"), path);
                            } else if (header != null && header.matches("(?i:Bearer) [A-Za-z0-9_-]{43}")) {
                                id = sessions.owner(header.substring(7));
                            } else {
                                throw SessionStore.invalid();
                            }
                        } catch (BusinessException ex) {
                            response.setStatus(ex.status.value());
                            response.setContentType("application/json;charset=UTF-8");
                            if (ex.status.value() == 401) response.setHeader("WWW-Authenticate", "Bearer");
                            json.writeValue(response.getOutputStream(),
                                    new Failure(ex.code, ex.getMessage(), new ModelCalls.Counts(0, 0)));
                            return;
                        }
                        // 上下文由外层 Spring Security 在请求结束时清理。
                        var context = SecurityContextHolder.createEmptyContext();
                        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(id, null, List.of()));
                        SecurityContextHolder.setContext(context);
                        chain.doFilter(request, response);
                    }
                }, AnonymousAuthenticationFilter.class)
                .build();
    }
}
