package io.stockflow.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.stockflow.mapper.CatalogMapper;
import io.stockflow.model.Models.*;
import io.stockflow.web.Api.Fault;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import static io.stockflow.web.Api.Error.*;

@Service
public class CatalogService {
    private static final Logger LOG = LoggerFactory.getLogger(CatalogService.class);
    private final CatalogMapper catalog;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    public CatalogService(CatalogMapper catalog, StringRedisTemplate redis, ObjectMapper json) {
        this.catalog = catalog;
        this.redis = redis;
        this.json = json;
    }

    @Transactional
    public Product create(ProductInput input) {
        catalog.insert(input);
        long id = catalog.idBySku(input.sku());
        catalog.initStock(id);
        invalidateAfterCommit(id);
        return required(id);
    }

    @Transactional
    public Product update(long id, ProductInput input) {
        catalog.update(id, input);
        invalidateAfterCommit(id);
        return required(id);
    }

    @Transactional
    public Product status(long id, ProductStatus status) {
        catalog.status(id, status);
        invalidateAfterCommit(id);
        return required(id);
    }

    private Product required(long id) {
        Product product = catalog.byId(id);
        if (product == null) throw new Fault(PRODUCT_MISSING);
        return product;
    }

    public Product detail(long id, boolean manager) {
        if (manager) return required(id);
        String key = key(id);
        try {
            String cached = redis.opsForValue().get(key);
            if (cached != null) {
                if (cached.equals("-")) throw new Fault(PRODUCT_MISSING);
                return json.readValue(cached, Product.class);
            }
        } catch (DataAccessException | JsonProcessingException exception) {
            LOG.debug("Product cache read failed: {}", exception.getClass().getSimpleName());
        }
        Product product = catalog.byId(id);
        boolean visible = product != null && product.status() == ProductStatus.ACTIVE;
        try {
            long seconds = (visible ? 90 : 10) + ThreadLocalRandom.current().nextInt(15);
            redis.opsForValue().set(key, visible ? json.writeValueAsString(product) : "-", Duration.ofSeconds(seconds));
        } catch (DataAccessException | JsonProcessingException exception) {
            LOG.debug("Product cache write failed: {}", exception.getClass().getSimpleName());
        }
        if (!visible) throw new Fault(PRODUCT_MISSING);
        return product;
    }

    public Page<Product> list(boolean manager, String name, int page, int size) {
        String pattern = name == null || name.isBlank() ? null :
            "%" + name.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        return new Page<>(page, size, catalog.list(manager, pattern, Page.offset(page, size), size));
    }

    public Inventory stock(long id, boolean manager) {
        if (!manager && required(id).status() != ProductStatus.ACTIVE) throw new Fault(PRODUCT_MISSING);
        Inventory inventory = catalog.stock(id);
        if (inventory == null) throw new Fault(PRODUCT_MISSING);
        return inventory;
    }

    @Transactional
    public Inventory adjust(long id, long actor, long delta) {
        if (delta == 0) throw new Fault(INVALID_INPUT);
        stock(id, true);
        if (catalog.change(id, delta) != 1) throw new Fault(OUT_OF_STOCK);
        catalog.log(id, null, actor, delta, "ADMIN_ADJUST");
        return stock(id, true);
    }

    public Page<StockChange> history(long id, int page, int size) {
        stock(id, true);
        return new Page<>(page, size, catalog.history(id, Page.offset(page, size), size));
    }

    private void invalidateAfterCommit(long id) {
        // 提交后删除缓存，避免回滚时提前淘汰。并发读旧值回填由 TTL 限界。
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try {
                    redis.delete(key(id));
                } catch (DataAccessException exception) {
                    LOG.warn("Product cache invalidation failed for product {}", id);
                }
            }
        });
    }

    static String key(long id) {
        return "stockflow:public-product:v1:" + id;
    }
}
