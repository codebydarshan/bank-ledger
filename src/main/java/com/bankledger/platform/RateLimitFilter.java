package com.bankledger.platform;

import java.io.IOException;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Stops one user from sending too many requests. It runs after the token check, because it counts
 * per user, and before any work on the database.
 */
class RateLimitFilter extends OncePerRequestFilter {

    private static final Set<String> READS = Set.of("GET", "HEAD", "OPTIONS");

    private final RateLimiter reads;
    private final RateLimiter changes;
    private final HandlerExceptionResolver errors;

    RateLimitFilter(RateLimiter reads, RateLimiter changes, HandlerExceptionResolver errors) {
        this.reads = reads;
        this.changes = changes;
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // Only the health check gets here without a token. A token without a user is refused later.
        if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken user
                && user.getName() != null) {
            var limiter = READS.contains(request.getMethod()) ? reads : changes;
            long seconds = limiter.secondsToWait(user.getName());
            if (seconds > 0) {
                response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
                errors.resolveException(request, response, null, new ApiException(ErrorCode.RATE_LIMITED,
                        "Nothing was changed. Seconds to wait before trying again: " + seconds + "."));
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
