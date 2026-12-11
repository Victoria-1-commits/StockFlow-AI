package io.stockflow.audit;

import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.annotation.*;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerMapping;

@Aspect
@Component
public class AuditAspect {
    private final HttpServletRequest request;

    public AuditAspect(HttpServletRequest request) {
        this.request = request;
    }

    @Before("@annotation(audited)")
    public void mark(Audited audited) {
        request.setAttribute("auditAction", audited.action());
        request.setAttribute("auditResource", audited.resource());
        if (request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof java.util.Map<?, ?> variables) {
            Object id = variables.get("id");
            if (id != null && id.toString().matches("[0-9a-fA-F-]{1,36}")) {
                request.setAttribute("resourceId", id.toString());
            }
        }
    }
}
