package io.stockflow.web;

import io.stockflow.audit.Audited;
import io.stockflow.model.Models.*;
import io.stockflow.ops.Operations;
import io.stockflow.service.*;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Positive;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/ops")
@Tag(name="运营工作台")
@SecurityRequirement(name="bearer")
@PreAuthorize("hasAuthority('OPS_READ')")
public class OperationsController {
    private final Operations ops;
    private final OrderService orders;
    private final CatalogService catalog;

    public OperationsController(Operations ops,OrderService orders,CatalogService catalog) {
        this.ops=ops; this.orders=orders; this.catalog=catalog;
    }

    @GetMapping("/dashboard")
    public Api<?> dashboard() { return Api.ok(ops.dashboard()); }

    @GetMapping("/inventory")
    public Api<?> inventory(@RequestParam(required=false) @Positive Long productId) { return Api.ok(ops.inventory(productId)); }

    @GetMapping("/inventory/page")
    public Api<?> inventoryPage(@RequestParam(required=false) @Positive Long productId,
                                @RequestParam(defaultValue="1") int page) {
        int size=10;
        var rows=ops.inventoryPage(productId,Page.offset(page,size),size+1);
        return Api.ok(Map.of("page",page,"items",rows.stream().limit(size).toList(),"hasNext",rows.size()>size));
    }

    @GetMapping("/inventory/{id}/history")
    public Api<?> stockHistory(@PathVariable @Positive long id,@RequestParam(defaultValue="1") int page) {
        return Api.ok(catalog.history(id,page,20));
    }

    @GetMapping("/orders")
    public Api<?> list(@RequestParam(defaultValue="1") int page, @RequestParam(required=false) OrderStatus status) {
        return Api.ok(orders.list(null,page,20,status));
    }

    @GetMapping("/orders/{id}")
    @Audited(action="OPS_ORDER_DETAIL", resource="ORDER")
    public Api<?> order(@PathVariable UUID id) {
        var row=orders.detail(id.toString(),0,true);
        return Api.ok(Map.of("order",row,"history",ops.history(id.toString())));
    }

    @PostMapping("/orders/{id}/close")
    @PreAuthorize("hasAuthority('OPS_WRITE')")
    @Audited(action="OPS_CLOSE_EXPIRED", resource="ORDER")
    public Api<?> close(@PathVariable UUID id,Authentication auth) {
        return Api.ok(orders.transition(id.toString(),Long.parseLong(auth.getName()),OrderService.Action.CLOSE));
    }

    @GetMapping("/anomalies")
    public Api<?> anomalies() { return Api.ok(ops.anomalies(false)); }

    public enum AnomalyKind {
        PAYMENT_EXPIRED, FULFILLMENT_DELAY, FULFILLMENT_FAILED,
        RESERVATION_MISMATCH, STOCK_UNAVAILABLE, LOW_STOCK
    }

    @GetMapping("/anomalies/page")
    public Api<?> anomalyPage(@RequestParam(required=false) AnomalyKind kind,
                              @RequestParam(defaultValue="1") int page) {
        int size=10;
        var rows=ops.anomalyPage(kind==null ? null : kind.name(),Page.offset(page,size),size+1);
        return Api.ok(Map.of("page",page,"items",rows.stream().limit(size).toList(),"hasNext",rows.size()>size));
    }

    @PostMapping("/scan")
    @PreAuthorize("hasAuthority('OPS_WRITE')")
    @Audited(action="OPS_SCAN", resource="ANOMALY")
    public Api<?> scan() { ops.scan(); return anomalies(); }
}
