package io.stockflow.audit;

import io.stockflow.model.Models.Audit;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
@Order(-101)
public class AuditFilter extends OncePerRequestFilter {
    private final AuditMapper audit;

    public AuditFilter(AuditMapper audit) {
        this.audit = audit;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String id = UUID.randomUUID().toString();
        response.setHeader("X-Request-Id", id);
        long started = System.nanoTime();
        boolean completed = false;
        try {
            chain.doFilter(request, response);
            completed = true;
        } finally {
            // 在业务事务退出并生成 HTTP 状态后写审计，业务回滚不撤销失败记录。
            int code = completed ? response.getStatus() : 500;
            record(request, id, code, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
        }
    }

    private void record(HttpServletRequest request, String id, int code, long elapsedMs) {
        String action = (String) request.getAttribute("auditAction");
        String resource = (String) request.getAttribute("auditResource");
        if (action == null && request.getMethod().equals("POST") &&
            request.getServletPath().equals("/api/auth/login")) {
            action = "LOGIN";
            resource = "USER";
        }
        if (action == null && (code == 401 || code == 403)) {
            action = "ACCESS_DENIED";
            resource = "HTTP";
        }
        if (action == null) return;
        String roles = (String) request.getAttribute("roles");
        String failure = (String) request.getAttribute("failure");
        try {
            audit.insert(new Audit(0, (Long) request.getAttribute("actor"), roles == null ? "" : roles,
                action, resource, (String) request.getAttribute("resourceId"), id, code < 400 ? "SUCCESS" : "FAILED",
                code < 400 ? null : failure == null ? "HTTP_" + code : failure, elapsedMs, Instant.now()));
        } catch (RuntimeException exception) {
            LoggerFactory.getLogger(AuditFilter.class).error("Audit write failed for request {}", id);
        }
    }
}
