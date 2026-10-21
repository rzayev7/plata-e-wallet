package com.plata.common.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Attaches a correlation ID to every request so that all log lines produced while handling it
 * can be tied back together.
 *
 * <p>An inbound {@code X-Correlation-Id} is honoured — this keeps the ID stable across a chain of
 * calls, which is what makes it useful once the platform is more than one process (Phase 9).
 * Anything else gets a freshly generated ID. The value is echoed back on the response so a
 * caller reporting a problem can quote the ID that identifies their request in the logs.
 *
 * <p>The MDC is cleared in a finally block: the servlet container reuses threads, and a leaked
 * correlation ID is worse than a missing one because it points the investigation at the wrong
 * request.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";


    /** Guards against a client using the header to inject arbitrary content into the logs. */
    private static final int MAX_INBOUND_LENGTH = 64;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String correlationId = resolveCorrelationId(request);

        MDC.put(MdcKeys.CORRELATION_ID, correlationId);
        response.setHeader(CORRELATION_ID_HEADER, correlationId);

        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MdcKeys.CORRELATION_ID);
        }
    }

    private String resolveCorrelationId(HttpServletRequest request) {
        String inbound = request.getHeader(CORRELATION_ID_HEADER);

        if (!StringUtils.hasText(inbound) || !isSafe(inbound)) {
            return UUID.randomUUID().toString();
        }

        return inbound;
    }

    private boolean isSafe(String value) {
        if (value.length() > MAX_INBOUND_LENGTH) {
            return false;
        }

        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean allowed = Character.isLetterOrDigit(c) || c == '-' || c == '_';
            if (!allowed) {
                return false;
            }
        }

        return true;
    }
}
