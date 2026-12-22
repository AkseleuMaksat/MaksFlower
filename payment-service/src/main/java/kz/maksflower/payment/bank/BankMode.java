package kz.maksflower.payment.bank;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** Поломка банка по кнопке. Сама проходит через две минуты: забытый режим не должен сломать магазин. */
@Component
public class BankMode {
    public enum Mode {
        NORMAL,
        SLOW,
        DECLINE,
        DOWN
    }

    private static final Duration LIFETIME = Duration.ofMinutes(2);

    private record State(Mode mode, Instant until) {}

    private final Clock clock = Clock.systemUTC();
    private volatile State state = new State(Mode.NORMAL, Instant.MIN);

    public void set(Mode mode) {
        state = new State(mode, clock.instant().plus(LIFETIME));
    }

    public Mode current() {
        State now = state;
        return clock.instant().isBefore(now.until()) ? now.mode() : Mode.NORMAL;
    }

    public long secondsLeft() {
        return current() == Mode.NORMAL
                ? 0
                : Duration.between(clock.instant(), state.until()).toSeconds();
    }
}
