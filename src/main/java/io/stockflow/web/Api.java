package io.stockflow.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

public record Api<T>(@Schema(description="业务状态码", example="OK") String code,
                     @Schema(description="处理结果") String message,
                     @Schema(description="业务数据") T data,
                     @Schema(description="服务器 UTC 时间") Instant timestamp) {
    public static <T> Api<T> ok(T data) {
        return new Api<>("OK", "成功", data, Instant.now());
    }

    public static Api<Void> error(Error error) {
        return new Api<>(error.name(), error.message, null, Instant.now());
    }

    public enum Error {
        INVALID_INPUT(400,"请求参数不合法"), AUTH_FAILED(401,"认证失败"),
        FORBIDDEN(403,"无权执行操作"), USER_MISSING(404,"用户不存在"),
        PRODUCT_MISSING(404,"商品不存在"), ORDER_MISSING(404,"订单不存在"),
        PRODUCT_INACTIVE(409,"商品已下架"), OUT_OF_STOCK(409,"库存不足"),
        INVALID_STATE(409,"订单状态不支持该操作"),
        DUPLICATE(409,"唯一字段已存在"), IDEMPOTENCY_CONFLICT(409,"幂等键已用于不同请求"),
        RATE_LIMITED(429,"请求过于频繁"), DATABASE_BUSY(503,"数据服务暂时不可用"), INTERNAL(500,"系统错误");

        public final int status;
        private final String message;
        Error(int status, String message) {
            this.status = status;
            this.message = message;
        }
    }

    public static final class Fault extends RuntimeException {
        public final Error error;
        public final Object context;
        public Fault(Error error) {
            this(error,null);
        }
        public Fault(Error error, Object context) {
            super(error.name());
            this.context=context;
            this.error = error;
        }
    }
}


