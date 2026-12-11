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
@RequestMapping("/api/products")
@Tag(name="商品与库存")
@SecurityRequirement(name="bearer")
public class CatalogController {
    private final CatalogService catalog;

    public CatalogController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    @Operation(summary="按商品名称搜索并分页")
    public Api<Page<Product>> list(Authentication auth, @RequestParam(required=false) @Size(max=120) String name,
        @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return Api.ok(catalog.list(has(auth,"MANAGE_PRODUCTS"),name,page,size));
    }

    @GetMapping("/{id}")
    @Operation(summary="查询商品详情")
    public Api<Product> detail(Authentication auth, @PathVariable @Positive long id) {
        return Api.ok(catalog.detail(id,has(auth,"MANAGE_PRODUCTS")));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('MANAGE_PRODUCTS')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary="新增下架商品并初始化零库存")
    @Audited(action="CREATE_PRODUCT", resource="PRODUCT")
    public Api<Product> create(@Valid @RequestBody ProductInput input, HttpServletRequest request) {
        Product product = catalog.create(input);
        request.setAttribute("resourceId", Long.toString(product.id()));
        return Api.ok(product);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('MANAGE_PRODUCTS')")
    @Operation(summary="更新商品基本信息")
    @Audited(action="UPDATE_PRODUCT", resource="PRODUCT")
    public Api<Product> update(@PathVariable @Positive long id, @Valid @RequestBody ProductInput input) {
        return Api.ok(catalog.update(id,input));
    }

    @PutMapping("/{id}/status")
    @PreAuthorize("hasAuthority('MANAGE_PRODUCTS')")
    @Operation(summary="上架或下架商品")
    @Audited(action="SET_PRODUCT_STATUS", resource="PRODUCT")
    public Api<Product> status(@PathVariable @Positive long id, @RequestParam ProductStatus status) {
        return Api.ok(catalog.status(id,status));
    }

    @GetMapping("/{id}/stock")
    @Operation(summary="读取数据库中的可用库存")
    public Api<Inventory> stock(Authentication auth, @PathVariable @Positive long id) {
        return Api.ok(catalog.stock(id,has(auth,"MANAGE_STOCK")));
    }

    @PostMapping("/{id}/adjustments")
    @PreAuthorize("hasAuthority('MANAGE_STOCK')")
    @Operation(summary="调整库存并记录流水")
    @Audited(action="ADJUST_STOCK", resource="INVENTORY")
    public Api<Inventory> adjust(Authentication auth, @PathVariable @Positive long id,
                                 @Valid @RequestBody Adjustment input) {
        return Api.ok(catalog.adjust(id,Long.parseLong(auth.getName()),input.delta()));
    }

    @GetMapping("/{id}/adjustments")
    @PreAuthorize("hasAuthority('MANAGE_STOCK')")
    @Operation(summary="查询商品库存流水")
    public Api<Page<StockChange>> history(@PathVariable @Positive long id, @RequestParam(defaultValue="1") int page,
                                       @RequestParam(defaultValue="20") int size) {
        return Api.ok(catalog.history(id,page,size));
    }

    private boolean has(Authentication auth, String permission) {
        return auth.getAuthorities().stream().anyMatch(authority -> authority.getAuthority().equals(permission));
    }
}
