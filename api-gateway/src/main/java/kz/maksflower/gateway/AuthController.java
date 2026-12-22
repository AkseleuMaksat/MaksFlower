package kz.maksflower.gateway;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** Выдаёт токены. Учебная замена Keycloak: покупатель анонимный, флорист один. */
@RestController
@RequestMapping("/api/auth")
class AuthController {
    record Credentials(String username, String password) {}

    record Token(String accessToken, long expiresIn, String role, String subject) {}

    private final JwtEncoder encoder;
    private final Duration ttl;
    private final byte[] florist;

    AuthController(
            JwtEncoder encoder,
            @Value("${maksflower.jwt.ttl}") Duration ttl,
            @Value("${maksflower.florist.username}") String username,
            @Value("${maksflower.florist.password}") String password) {
        this.encoder = encoder;
        this.ttl = ttl;
        this.florist = bytes(username, password);
    }

    @PostMapping("/guest")
    Token guest() {
        return issue(UUID.randomUUID().toString(), "CUSTOMER");
    }

    @PostMapping("/login")
    Mono<ResponseEntity<Token>> login(@RequestBody Credentials c, ServerWebExchange exchange) {
        // isEqual сравнивает за постоянное время
        if (!MessageDigest.isEqual(florist, bytes(c.username(), c.password()))) {
            return Problems.BAD_CREDENTIALS.write(exchange.getResponse()).then(Mono.empty());
        }
        return Mono.just(ResponseEntity.ok(issue(c.username(), "FLORIST")));
    }

    private Token issue(String subject, String role) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder()
                .issuer("maksflower")
                .subject(subject)
                .claim("role", role)
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        String value = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new Token(value, ttl.toSeconds(), role, subject);
    }

    private static byte[] bytes(String username, String password) {
        return (username + "\n" + password).getBytes(StandardCharsets.UTF_8);
    }
}
