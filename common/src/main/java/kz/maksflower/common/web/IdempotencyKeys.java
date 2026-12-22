package kz.maksflower.common.web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;

public final class IdempotencyKeys {
    public static final String HEADER = "Idempotency-Key";

    private IdempotencyKeys() {}

    public static String validate(String key) {
        if (key == null || key.isBlank() || key.length() > 100) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "idempotency-key-required",
                    "Нужен заголовок Idempotency-Key до 100 символов");
        }
        return key;
    }

    /** Отпечаток тела запроса. Record даёт стабильный toString, поэтому порядок полей JSON не важен. */
    public static String fingerprint(Record request) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(request.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static ApiException reused() {
        return new ApiException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "idempotency-key-reused",
                "Этот Idempotency-Key уже использован с другими данными");
    }
}
