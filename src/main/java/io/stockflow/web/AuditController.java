package io.stockflow.web;

import io.stockflow.audit.AuditMapper;
import io.stockflow.model.Models.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;

@RestController
@RequestMapping("/api/audit")
@Tag(name="安全审计")
@SecurityRequirement(name="bearer")
public class AuditController {
    private final AuditMapper audit;

    public AuditController(AuditMapper audit) {
        this.audit = audit;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('READ_AUDIT')")
    @Operation(summary="按操作者、动作和 UTC 时间区间分页查询审计")
    public Api<Page<Audit>> list(@RequestParam(required=false) @Positive Long actor,
                                @RequestParam(required=false) @Pattern(regexp="[A-Z_]{1,40}") String action,
                                @RequestParam(required=false) Instant from,
                                @RequestParam(required=false) Instant until,
                                @RequestParam(defaultValue="1") int page,
                                @RequestParam(defaultValue="20") int size) {
        if (from != null && until != null && !from.isBefore(until)) throw new Api.Fault(Api.Error.INVALID_INPUT);
        return Api.ok(new Page<>(page, size, audit.list(actor,action,from,until,Page.offset(page,size),size)));
    }
}
