package io.stockflow.model;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class Models {
    private Models() {}

    public enum ProductStatus { ACTIVE, INACTIVE }
    public enum OrderStatus { PENDING_PAYMENT, PAID, SHIPPED, COMPLETED, CANCELLED, CLOSED }
    public enum Role { USER, ADMIN, AUDITOR, OPERATOR, VIEWER }

    public record Register(
        @Schema(description="小写用户标识",example="demo_buyer") @NotBlank @Pattern(regexp = "[a-z0-9_]{3,40}") String username,
        @NotBlank @Size(min = 10, max = 72) String password,
        @NotNull @Valid Contact contact) {}

    public record Login(@NotBlank @Size(max = 40) String username,
                        @NotBlank @Size(max = 72) String password) {}
    public record Contact(@Schema(description="联系邮箱",example="demo@example.test") @NotBlank @Email @Size(max = 254) String email,
                          @Schema(description="11 位手机号",example="13812345678") @NotNull @Pattern(regexp = "1[0-9]{10}") String phone) {}
    public record UserRow(long id, String username, String passwordHash, String email,
                          String phone, boolean enabled) {}
    public record Profile(long id, String username, String email, String phone, boolean enabled) {}
    public record Token(String accessToken, long expiresIn) {}
    public record ProductInput(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,40}") String sku,
        @NotBlank @Size(max = 120) String name, @NotNull @Size(max = 1000) String description,
        @Schema(description="商品单价，最多两位小数",example="12.50") @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal price) {}
    public record Product(long id, String sku, String name, String description, BigDecimal price,
                          ProductStatus status, Instant createdAt, Instant updatedAt) {}
    public record Adjustment(@NotNull @Min(-1000000) @Max(1000000) Long delta) {}
    public record Inventory(long productId, long availableStock, long reservedStock, long version) {}
    public record StockChange(long id, long productId, String orderId, long actor, long delta, long reservedDelta,
                              String reason, Instant createdAt) {}
    public record Line(@Schema(description="已上架商品 ID",example="1") @NotNull @Positive Long productId, @NotNull @Min(1) @Max(1000) @Schema(description="购买数量",example="1") Integer quantity) {}
    public record CreateOrder(@NotEmpty @Size(max = 50) List<@NotNull @Valid Line> items,
        @Schema(description="收货人",example="张三") @NotBlank @Size(max = 80) String recipient, @Schema(description="收货地址",example="虚构路 5 号") @NotBlank @Size(max = 255) String address,
        @Schema(description="11 位手机号",example="13812345678") @NotNull @Pattern(regexp = "1[0-9]{10}") String phone) {}
    public record OrderRow(String id, long userId, String requestHash, BigDecimal total,
        OrderStatus status, String recipient, String address, String phone, Instant createdAt) {}
    public record Item(long productId, String productName, BigDecimal unitPrice, int quantity) {}
    public record OrderView(String id, long userId, BigDecimal total, OrderStatus status,
        String recipient, String address, String phone, Instant createdAt, List<Item> items) {}
    public record Audit(long id, Long actor, String roles, String action, String resource,
        String resourceId, String requestId, String outcome, String failure, long elapsedMs, Instant createdAt) {}
    public record Page<T>(int page, int size, List<T> items) {
        public static int offset(int page, int size) {
            if (page < 1 || page > 100000 || size < 1 || size > 100) {
                throw new io.stockflow.web.Api.Fault(io.stockflow.web.Api.Error.INVALID_INPUT);
            }
            return (page - 1) * size;
        }
    }
}



