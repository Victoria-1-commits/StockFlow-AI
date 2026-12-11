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
@Tag(name="账户与权限")
public class AccountController {
    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary="注册普通用户")
    @Audited(action="REGISTER", resource="USER")
    public Api<Profile> register(@Valid @RequestBody Register input) {
        return Api.ok(accounts.register(input));
    }

    @PostMapping("/auth/login")
    @Operation(summary="验证密码并签发 30 分钟 JWT")
    @Audited(action="LOGIN", resource="USER")
    public Api<Token> login(@Valid @RequestBody Login input, HttpServletRequest request) {
        return Api.ok(accounts.login(input, request));
    }

    @GetMapping("/me")
    @Operation(summary="读取本人联系方式", security=@SecurityRequirement(name="bearer"))
    @Audited(action="READ_CONTACT", resource="USER")
    public Api<Profile> me(Authentication auth, HttpServletRequest request) {
        request.setAttribute("resourceId", auth.getName());
        return Api.ok(accounts.profile(Long.parseLong(auth.getName()), true));
    }

    @PutMapping("/me")
    @Operation(summary="更新本人联系方式", security=@SecurityRequirement(name="bearer"))
    @Audited(action="UPDATE_CONTACT", resource="USER")
    public Api<Profile> contact(Authentication auth, @Valid @RequestBody Contact value, HttpServletRequest request) {
        request.setAttribute("resourceId", auth.getName());
        return Api.ok(accounts.contact(Long.parseLong(auth.getName()), value));
    }

    @GetMapping("/admin/users/{id}")
    @PreAuthorize("hasAuthority('MANAGE_USERS')")
    @Operation(summary="查询用户并脱敏", security=@SecurityRequirement(name="bearer"))
    @Audited(action="READ_USER", resource="USER")
    public Api<Profile> user(@PathVariable @Positive long id) {
        return Api.ok(accounts.profile(id, false));
    }

    @PutMapping("/admin/users/{id}/enabled")
    @PreAuthorize("hasAuthority('MANAGE_USERS')")
    @Operation(summary="启用或停用用户", security=@SecurityRequirement(name="bearer"))
    @Audited(action="SET_ENABLED", resource="USER")
    public Api<Void> enabled(Authentication auth, @PathVariable @Positive long id, @RequestParam boolean enabled) {
        accounts.enabled(Long.parseLong(auth.getName()), id, enabled);
        return Api.ok(null);
    }

    @PutMapping("/admin/users/{id}/role")
    @PreAuthorize("hasAuthority('MANAGE_USERS')")
    @Operation(summary="替换目标用户角色", security=@SecurityRequirement(name="bearer"))
    @Audited(action="SET_ROLE", resource="USER")
    public Api<Void> role(Authentication auth, @PathVariable @Positive long id, @RequestParam Role role) {
        accounts.role(Long.parseLong(auth.getName()), id, role);
        return Api.ok(null);
    }
}
