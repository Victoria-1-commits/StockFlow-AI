package io.stockflow.agent;

import io.stockflow.mapper.CatalogMapper;
import io.stockflow.ops.Operations;
import io.stockflow.service.OrderService;
import io.stockflow.web.Api.Fault;
import java.util.*;
import org.springframework.ai.tool.annotation.Tool;
import static io.stockflow.web.Api.Error.INVALID_INPUT;

public class AgentTools {
    private final String execution;
    private final long actor;
    private final Operations ops;
    private final OrderService orders;
    private final CatalogMapper catalog;
    private final Proposals proposals;
    private final org.springframework.boot.actuate.health.HealthEndpoint health;

    public AgentTools(String execution, long actor, Operations ops, OrderService orders, CatalogMapper catalog,
                      Proposals proposals, org.springframework.boot.actuate.health.HealthEndpoint health) {
        this.execution=execution;
        this.actor=actor;
        this.ops=ops;
        this.orders=orders;
        this.catalog=catalog;
        this.proposals=proposals;
        this.health=health;
    }

    @Tool(description="Get order ID, status, value, date and product ID/quantity lines. No recipient information.")
    public Object getOrderDetails(String orderId) {
        var row = orders.detail(id(orderId),actor,true);
        return Map.of("id",row.id(),"status",row.status(),"total",row.total(),"createdAt",row.createdAt(),
            "items",row.items().stream().map(item -> Map.of("productId",item.productId(),"quantity",item.quantity())).toList());
    }

    @Tool(description="Get recent status changes for an order UUID.")
    public Object getOrderHistory(String orderId) {
        var id=id(orderId);
        orders.detail(id,actor,true);
        return ops.history(id);
    }

    @Tool(description="Get inventory for a product ID. Use 0 for a bounded list sorted by lowest available stock.")
    public Object getInventoryStatus(long skuId) {
        if (skuId<0) throw new Fault(INVALID_INPUT);
        return ops.inventory(skuId==0 ? null : skuId);
    }

    @Tool(description="Get up to 10 stock history changes for a positive product ID.")
    public Object getInventoryTransactions(long skuId) {
        if (skuId<=0) throw new Fault(INVALID_INPUT);
        return catalog.history(skuId,0,10).stream().map(r -> Map.of(
            "delta",r.delta(),"reservedDelta",r.reservedDelta(),"reason",r.reason(),"createdAt",r.createdAt())).toList();
    }

    @Tool(description="List up to 30 open anomalies ordered by risk. Set todayOnly true for current UTC day.")
    public Object findAbnormalOrders(boolean todayOnly) {
        return ops.anomalies(todayOnly);
    }

    @Tool(description="Get order status counts and paid quantity by product for the last 1 to 168 hours.")
    public Object getOrderStatistics(int hours) {
        if (hours<1 || hours>168) throw new Fault(INVALID_INPUT);
        return Map.of("statusCounts",ops.statistics(hours),"paidUnits",ops.sales(hours),"hours",hours);
    }

    @Tool(description="Get recorded fulfillment status and last workflow event. This system has no carrier integration.")
    public Object getFulfillmentStatus(String orderId) {
        var row=orders.detail(id(orderId),actor,true);
        return Map.of("state",row.status(),"lastEvent",ops.history(row.id()).stream().findFirst().orElse(Map.of()));
    }

    @Tool(description="Get overall application health status only.")
    public Object getSystemHealthSummary() {
        return Map.of("status",health.health().getStatus().getCode());
    }

    @Tool(description="Create pending approval to close a payment-expired order. Never executes an operation.")
    public Object proposeCancelExpiredOrder(String orderId, String reason) {
        return proposals.propose(execution,id(orderId),reason(reason),Proposals.Kind.CLOSE_EXPIRED);
    }

    @Tool(description="Create pending approval to retry simulated shipment on eligible delayed paid order.")
    public Object proposeRetryFulfillment(String orderId, String reason) {
        return proposals.propose(execution,id(orderId),reason(reason),Proposals.Kind.RETRY_FULFILLMENT);
    }

    private String id(String input) {
        if (input==null || !input.matches("(?i)[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")) throw new Fault(INVALID_INPUT);
        return input.toLowerCase(Locale.ROOT);
    }

    private String reason(String input) {
        if (input==null || input.isBlank() || input.length()>300) throw new Fault(INVALID_INPUT);
        return input;
    }
}

