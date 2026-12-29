package com.expense.expenseservice.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Rejects requests without a valid identity-service token and passes the caller's id on as "callerId". */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtParser parser;

    public JwtAuthenticationFilter(@Value("${jwt.secret}") String secret) {
        parser = Jwts.parserBuilder()
                .setSigningKey(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
                .build();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.equals("/api/expenses/test") || path.equals("/actuator/health");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Long callerId = callerId(request.getHeader("Authorization"));
        if (callerId == null) {
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        request.setAttribute("callerId", callerId);
        chain.doFilter(request, response);
    }

    private Long callerId(String authHeader) {
        if (authHeader == null || !authHeader.startsWith("Bearer "))
            return null;
        try {
            return parser.parseClaimsJws(authHeader.substring(7)).getBody().get("userId", Long.class);
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }
}
