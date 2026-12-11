package io.stockflow.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import java.time.Instant;
import java.util.Base64;
import static org.junit.jupiter.api.Assertions.*;

class JwtTest {
    @Test void authenticatesValidSignatureAndRejectsExpiredOrInvalidTokens() {
        var config = new SecurityConfig();
        var key = config.signingKey(Base64.getEncoder().encodeToString(new byte[32]));
        var encoder = config.jwtEncoder(key);
        var decoder = config.jwtDecoder(key);
        assertEquals("1",decoder.decode(token(encoder, 30)).getSubject());
        assertThrows(JwtException.class,() -> decoder.decode(token(encoder, -30)));
        assertThrows(JwtException.class,() -> decoder.decode("not-a-jwt"));
    }

    private String token(JwtEncoder encoder, long expiresIn) {
        Instant now = Instant.now();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
            JwtClaimsSet.builder().issuer(SecurityConfig.ISSUER).subject("1")
                .issuedAt(now.minusSeconds(60)).expiresAt(now.plusSeconds(expiresIn)).build())).getTokenValue();
    }
}
