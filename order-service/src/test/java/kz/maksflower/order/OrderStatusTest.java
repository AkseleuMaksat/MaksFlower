package kz.maksflower.order;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class OrderStatusTest {
    @Test
    void allowsOnlyDocumentedTransitions() {
        String allowed = Arrays.stream(OrderStatus.values())
                .flatMap(from -> Arrays.stream(OrderStatus.values())
                        .filter(from::canBecome)
                        .map(to -> from + ">" + to))
                .collect(Collectors.joining(" "));
        assertThat(allowed)
                .isEqualTo("PENDING>RESERVED PENDING>CANCELLED RESERVED>PAID RESERVED>CANCELLED PAID>CONFIRMED");
    }
}
