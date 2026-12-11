package io.stockflow.service;

import io.stockflow.mapper.AccountMapper;
import io.stockflow.model.Models.*;
import io.stockflow.security.SecurityConfig;
import io.stockflow.web.Api.Fault;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import static io.stockflow.web.Api.Error.*;

@Service
public class AccountService {
    private final AccountMapper accounts;
    private final BCryptPasswordEncoder passwords;
    private final JwtEncoder jwt;
    private final String dummyHash;

    public AccountService(AccountMapper accounts, BCryptPasswordEncoder passwords, JwtEncoder jwt) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.jwt = jwt;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public Profile register(Register input) {
        requireBcryptLength(input.password(), INVALID_INPUT);
        accounts.insert(input.username(), passwords.encode(input.password()), input.contact());
        var user = accounts.byName(input.username());
        accounts.addRole(user.id(), Role.USER);
        return profile(user.id(), true);
    }

    public Token login(Login input, jakarta.servlet.http.HttpServletRequest request) {
        requireBcryptLength(input.password(), AUTH_FAILED);
        var user = accounts.byName(input.username());
        if (user != null) {
            request.setAttribute("actor", user.id());
            request.setAttribute("roles", String.join(",", accounts.roles(user.id())));
            request.setAttribute("resourceId", Long.toString(user.id()));
        }
        boolean valid = passwords.matches(input.password(), user == null ? dummyHash : user.passwordHash());
        if (!valid || user == null || !user.enabled()) throw new Fault(AUTH_FAILED);
        Instant now = Instant.now();
        long ttl = 1800;
        var claims = JwtClaimsSet.builder().issuer(SecurityConfig.ISSUER).subject(Long.toString(user.id()))
            .issuedAt(now).expiresAt(now.plusSeconds(ttl)).id(UUID.randomUUID().toString()).build();
        return new Token(jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
            .getTokenValue(), ttl);
    }

    private void requireBcryptLength(String password, io.stockflow.web.Api.Error error) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72 || password.indexOf(0) >= 0) throw new Fault(error);
    }

    public Profile profile(long id, boolean owner) {
        var user = accounts.byId(id);
        if (user == null) throw new Fault(USER_MISSING);
        return new Profile(id, user.username(), owner ? user.email() : Masking.email(user.email()),
            owner ? user.phone() : Masking.phone(user.phone()), user.enabled());
    }

    @Transactional
    public Profile contact(long id, Contact contact) {
        accounts.update(id, contact);
        return profile(id, true);
    }

    @Transactional
    public void enabled(long actor, long target, boolean enabled) {
        checkTarget(actor, target);
        accounts.setEnabled(target, enabled);
    }

    @Transactional
    public void role(long actor, long target, Role role) {
        checkTarget(actor, target);
        accounts.clearRoles(target);
        accounts.addRole(target, role);
    }

    private void checkTarget(long actor, long target) {
        if (actor == target) throw new Fault(FORBIDDEN);
        if (accounts.lockEnabled(target) == null) throw new Fault(USER_MISSING);
    }
}
