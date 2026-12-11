package io.stockflow.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.stockflow.mapper.*;
import io.stockflow.ops.OrderLifecycleMapper;
import io.stockflow.model.Models.*;
import io.stockflow.web.Api.Fault;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.util.*;
import static io.stockflow.model.Models.OrderStatus.*;
import static io.stockflow.web.Api.Error.*;

@Service
public class OrderService {
    public enum Action { PAY, CANCEL, SHIP, COMPLETE, CLOSE, RETRY }

    private final OrderMapper orders;
    private final OrderLifecycleMapper lifecycle;
    private final CatalogMapper catalog;
    private final AccountMapper accounts;
    private final ObjectMapper json;
    private final boolean demoPayment;

    public OrderService(OrderMapper orders, CatalogMapper catalog, AccountMapper accounts, OrderLifecycleMapper lifecycle,
                        ObjectMapper json, @Value("${stockflow.demo-payment}") boolean demoPayment) {
        this.orders = orders;
        this.lifecycle = lifecycle;
        this.catalog = catalog;
        this.accounts = accounts;
        this.json = json;
        this.demoPayment = demoPayment;
    }

    @Transactional
    public OrderView create(long owner, String key, CreateOrder request) {
        // 统一商品顺序并合并重复行，让等价载荷生成相同指纹。
        var quantities = new TreeMap<Long, Integer>();
        for (Line line : request.items()) {
            if (quantities.merge(line.productId(), line.quantity(), Integer::sum) > 1000) {
                throw new Fault(INVALID_INPUT);
            }
        }
        String hash = fingerprint(request, quantities);
        // 用户行先锁定，同一用户的并发创建顺序读取已提交的幂等结果。
        if (!Boolean.TRUE.equals(accounts.lockEnabled(owner))) throw new Fault(AUTH_FAILED);
        OrderRow existing = orders.byRequest(owner, key);
        if (existing != null) {
            if (!existing.requestHash().equals(hash)) throw new Fault(IDEMPOTENCY_CONFLICT);
            return view(existing, true, orders.items(existing.id()));
        }

        var items = new ArrayList<Item>();
        BigDecimal total = BigDecimal.ZERO;
        for (var line : quantities.entrySet()) {
            Product product = catalog.forPurchase(line.getKey());
            if (product == null) throw new Fault(PRODUCT_MISSING);
            if (product.status() != ProductStatus.ACTIVE) throw new Fault(PRODUCT_INACTIVE);
            if (lifecycle.reserve(product.id(), line.getValue()) != 1) throw new Fault(OUT_OF_STOCK,product.id());
            items.add(new Item(product.id(), product.name(), product.price(), line.getValue()));
            total = total.add(product.price().multiply(BigDecimal.valueOf(line.getValue())));
        }
        String id = UUID.randomUUID().toString();
        orders.insert(id, owner, key, hash, total, request);
        lifecycle.history(id,owner,null,PENDING_PAYMENT.name());
        for (Item item : items) {
            orders.insertItem(id, item);
            lifecycle.movement(item.productId(),id,owner,-item.quantity(),item.quantity(),"ORDER_RESERVE");
        }
        return view(orders.byId(id), true, items);
    }

    private String fingerprint(CreateOrder request, Map<Long, Integer> quantities) {
        try {
            byte[] bytes = json.writeValueAsBytes(List.of(quantities, request.recipient(), request.address(), request.phone()));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException | com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new Fault(INTERNAL);
        }
    }

    @Transactional
    public OrderView transition(String id, long actor, Action action) {
        boolean staff = action == Action.SHIP || action == Action.CLOSE || action == Action.RETRY;
        OrderRow row = orders.lock(id);
        checkAccess(row, actor, staff);
        if (action == Action.PAY && !demoPayment) throw new Fault(FORBIDDEN);
        List<Item> items = orders.items(id);
        OrderStatus target = switch (action) {
            case PAY -> PAID;
            case CANCEL -> CANCELLED;
            case SHIP, RETRY -> SHIPPED;
            case COMPLETE -> COMPLETED;
            case CLOSE -> CLOSED;
        };
        if (action == Action.RETRY && row.status() != PAID || action == Action.CLOSE && row.status() != PENDING_PAYMENT) throw new Fault(INVALID_STATE);
        if (row.status() == target) return view(row, row.userId() == actor, items);
        // 模拟支付取消无需退款。发货后禁止取消，行锁保证并发取消只恢复一次。
        boolean allowed = switch (action) {
            case PAY -> row.status() == PENDING_PAYMENT;
            case CANCEL -> row.status() == PENDING_PAYMENT || row.status() == PAID;
            case SHIP, RETRY -> row.status() == PAID;
            case COMPLETE -> row.status() == SHIPPED;
            case CLOSE -> row.status() == PENDING_PAYMENT && lifecycle.expired(id) == 1;
        };
        if (!allowed) throw new Fault(INVALID_STATE);
        orders.status(id, target);
        lifecycle.history(id,actor,row.status().name(),target.name());
        if (target == CANCELLED || target == CLOSED || target == SHIPPED) {
            boolean release = target != SHIPPED;
            for (Item item : items) {
                if (lifecycle.settle(item.productId(),item.quantity(),release ? item.quantity() : 0) != 1) throw new Fault(INTERNAL);
                lifecycle.movement(item.productId(),id,actor,release ? item.quantity() : 0,-item.quantity(),release ? "ORDER_RELEASE" : "ORDER_CONFIRM");
            }
        }
        return view(orders.byId(id), row.userId() == actor, items);
    }

    public OrderView detail(String id, long viewer, boolean staff) {
        OrderRow row = orders.byId(id);
        checkAccess(row, viewer, staff);
        return view(row, row.userId() == viewer, orders.items(id));
    }

    public Page<OrderView> list(Long owner, int page, int size) {
        return list(owner,page,size,null);
    }

    public Page<OrderView> list(Long owner,int page,int size,OrderStatus status) {
        var result = orders.list(owner, Page.offset(page, size), size,status).stream()
            .map(row -> view(row, owner != null, List.of())).toList();
        return new Page<>(page, size, result);
    }

    private void checkAccess(OrderRow row, long actor, boolean staff) {
        if (row == null) throw new Fault(ORDER_MISSING);
        if (!staff && row.userId() != actor) throw new Fault(FORBIDDEN);
    }

    private OrderView view(OrderRow row, boolean owner, List<Item> items) {
        return new OrderView(row.id(), row.userId(), row.total(), row.status(),
            owner ? row.recipient() : Masking.name(row.recipient()),
            owner ? row.address() : Masking.address(row.address()),
            owner ? row.phone() : Masking.phone(row.phone()), row.createdAt(), items);
    }
}





