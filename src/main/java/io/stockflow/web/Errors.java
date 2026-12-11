package io.stockflow.web;

import jakarta.validation.ConstraintViolationException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.LoggerFactory;
import org.springframework.dao.*;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.ErrorResponse;
import static io.stockflow.web.Api.Error.*;

@RestControllerAdvice
public class Errors {
    @ExceptionHandler(Exception.class)
    ResponseEntity<Api<Void>> handle(Exception exception, HttpServletRequest request) {
        if (exception instanceof ErrorResponse response &&
            !(exception instanceof MethodArgumentNotValidException) &&
            !(exception instanceof HandlerMethodValidationException)) {
            int status = response.getStatusCode().value();
            request.setAttribute("failure", "HTTP_" + status);
            return ResponseEntity.status(status)
                .body(new Api<>("HTTP_" + status, "请求处理失败", null, java.time.Instant.now()));
        }
        Api.Error error = switchError(exception);
        request.setAttribute("failure", error.name());
        if (error.status >= 500) {
            LoggerFactory.getLogger(Errors.class).warn("Request failed: code={} type={}",
                error, exception.getClass().getSimpleName());
        }
        return ResponseEntity.status(error.status).body(Api.error(error));
    }

    private Api.Error switchError(Exception error) {
        if (error instanceof Api.Fault fault) return fault.error;
        if (error instanceof AccessDeniedException) return FORBIDDEN;
        if (error instanceof MethodArgumentNotValidException ||
            error instanceof HandlerMethodValidationException ||
            error instanceof ConstraintViolationException ||
            error instanceof MethodArgumentTypeMismatchException ||
            error instanceof ServletRequestBindingException ||
            error instanceof HttpMessageNotReadableException) return INVALID_INPUT;
        if (error instanceof DuplicateKeyException) return DUPLICATE;
        if (error instanceof DataAccessException) return DATABASE_BUSY;
        return INTERNAL;
    }
}
