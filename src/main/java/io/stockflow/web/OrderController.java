package io.stockflow.web;

import io.stockflow.audit.Audited;
import io.stockflow.model.Models.*;
import io.stockflow.service.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@Tag(name="订单与履约")
@SecurityRequirement(name="bearer")
public class OrderController {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(OrderController.class);
    private final OrderService orders;

    private final io.stockflow.ops.RateLimit rate;
    private final io.stockflow.ops.Operations ops;

    public OrderController(OrderService orders, io.stockflow.ops.RateLimit rate, io.stockflow.ops.Operations ops) {
        this.rate=rate;
        this.ops=ops;
        this.orders = orders;
    }

    @PostMapping("/orders")
    @PreAuthorize("!hasRole('VIEWER')")
    @Operation(summary="按幂等键创建订单，价格由服务端计算")
    @Audited(action="CREATE_ORDER", resource="ORDER")
    public Api<OrderView> create(Authentication auth, HttpServletRequest request,
        @io.swagger.v3.oas.annotations.Parameter(description="用户范围内唯一的请求键", example="checkout-001")
        @RequestHeader("Idempotency-Key") @Pattern(regexp="[A-Za-z0-9_.-]{1,80}") String key,
        @Valid @RequestBody CreateOrder body) {
        long actor=Long.parseLong(auth.getName());
        rate.check("order",actor,180,false);
        OrderView order;
        try {
            order=orders.create(actor,key,body);
        } catch (Api.Fault fault) {
            if (fault.error == Api.Error.OUT_OF_STOCK) {
                Object product = fault.context;
                if (product instanceof Long id) recordFailure(() -> ops.failure(null,id,"STOCK_UNAVAILABLE"));
            }
            throw fault;
        }
        request.setAttribute("resourceId", order.id());
        return Api.ok(order);
    }

    @GetMapping("/orders")
    @Operation(summary="分页查询本人订单")
    @Audited(action="LIST_ORDERS", resource="ORDER")
    public Api<Page<OrderView>> mine(Authentication auth, @RequestParam(defaultValue="1") int page,
                                     @RequestParam(defaultValue="20") int size) {
        return Api.ok(orders.list(Long.parseLong(auth.getName()),page,size));
    }

    @GetMapping("/orders/{id}")
    @Operation(summary="查询本人订单及明细")
    @Audited(action="READ_ORDER", resource="ORDER")
    public Api<OrderView> detail(Authentication auth, @PathVariable java.util.UUID id) {
        return Api.ok(orders.detail(id.toString(),Long.parseLong(auth.getName()),false));
    }

    @PostMapping("/orders/{id}/demo-payment")
    @PreAuthorize("!hasRole('VIEWER')")
    @Operation(summary="模拟支付确认")
    @Audited(action="PAY_ORDER", resource="ORDER")
    public Api<OrderView> pay(Authentication auth, @PathVariable java.util.UUID id) {
        return Api.ok(orders.transition(id.toString(),Long.parseLong(auth.getName()),OrderService.Action.PAY));
    }

    @PostMapping("/orders/{id}/cancel")
    @PreAuthorize("!hasRole('VIEWER')")
    @Operation(summary="取消未发货订单")
    @Audited(action="CANCEL_ORDER", resource="ORDER")
    public Api<OrderView> cancel(Authentication auth, @PathVariable java.util.UUID id) {
        return Api.ok(orders.transition(id.toString(),Long.parseLong(auth.getName()),OrderService.Action.CANCEL));
    }

    @PostMapping("/orders/{id}/complete")
    @PreAuthorize("!hasRole('VIEWER')")
    @Operation(summary="确认收货")
    @Audited(action="COMPLETE_ORDER", resource="ORDER")
    public Api<OrderView> complete(Authentication auth, @PathVariable java.util.UUID id) {
        return Api.ok(orders.transition(id.toString(),Long.parseLong(auth.getName()),OrderService.Action.COMPLETE));
    }

    @PostMapping("/admin/orders/{id}/ship")
    @PreAuthorize("hasAuthority('FULFILL')")
    @Operation(summary="管理员发货")
    @Audited(action="SHIP_ORDER", resource="ORDER")
    public Api<OrderView> ship(Authentication auth, @PathVariable java.util.UUID id) {
        try {
            return Api.ok(orders.transition(id.toString(),Long.parseLong(auth.getName()),OrderService.Action.SHIP));
        } catch (RuntimeException error) {
            // 业务事务已经回滚。仅为仍在待履约状态的订单创建失败信号。
            recordFailure(() -> ops.fulfillmentFailure(id.toString()));
            throw error;
        }
    }

    @GetMapping("/admin/orders")
    @PreAuthorize("hasAuthority('FULFILL')")
    @Operation(summary="分页查询全量订单，联系方式脱敏")
    @Audited(action="LIST_ALL_ORDERS", resource="ORDER")
    public Api<Page<OrderView>> all(@RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return Api.ok(orders.list(null,page,size));
    }

    @GetMapping("/admin/orders/{id}")
    @PreAuthorize("hasAuthority('FULFILL')")
    @Operation(summary="查询指定订单，非本人时联系方式脱敏")
    @Audited(action="READ_ANY_ORDER", resource="ORDER")
    public Api<OrderView> adminDetail(Authentication auth, @PathVariable java.util.UUID id) {
        return Api.ok(orders.detail(id.toString(),Long.parseLong(auth.getName()),true));
    }
    private void recordFailure(Runnable operation) {
        try {
            operation.run();
        } catch (org.springframework.dao.DataAccessException error) {
            // 异常记录是附加操作，不能覆盖已经回滚的订单请求所返回的原因。
            LOG.warn("Could not record order anomaly ({})",error.getClass().getSimpleName());
        }
    }
}

