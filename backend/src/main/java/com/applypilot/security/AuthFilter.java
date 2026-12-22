package com.applypilot.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

@Component
public class AuthFilter extends OncePerRequestFilter {

    private final AuthService authService;

    public AuthFilter(AuthService authService) {
        this.authService = authService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            String path = request.getRequestURI();
            String method = request.getMethod();

            if ("OPTIONS".equalsIgnoreCase(method)
                    || !path.startsWith("/api/")
                    || path.startsWith("/api/auth/")
                    || path.equals("/api/health")
                    || path.equals("/api/gmail/oauth/callback")) {
                filterChain.doFilter(request, response);
                return;
            }

            String token = extractToken(request);
            Optional<AuthService.TokenClaims> claims = authService.verifyToken(token);
            if (claims.isEmpty()) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setContentType("application/json");
                response.getWriter().write("{\"error\":\"Authentication required. Please sign in.\"}");
                return;
            }

            AuthContext.set(claims.get());
            filterChain.doFilter(request, response);
        } finally {
            AuthContext.clear();
        }
    }

    private String extractToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7).trim();
        }
        String queryToken = request.getParameter("token");
        return queryToken != null ? queryToken.trim() : null;
    }
}
