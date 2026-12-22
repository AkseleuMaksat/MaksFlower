package kz.maksflower.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import kz.maksflower.catalog.stock.StockService;
import kz.maksflower.common.messaging.InventoryCommand.ConfirmStock;
import kz.maksflower.common.messaging.InventoryCommand.ReleaseStock;
import kz.maksflower.common.messaging.InventoryCommand.ReserveStock;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Вызываем сервис напрямую из многих потоков: проверяется БД-защита, без помощи очереди Kafka. */
class OversellingTest extends CatalogTestBase {
    @Autowired
    StockService service;

    @RepeatedTest(5)
    void fiftyThreadsBuyTheLastBouquet() throws Exception {
        supply(1);

        inParallel(50, i -> service.reserve(new ReserveStock(UUID.randomUUID(), bouquet, 1)));

        assertThat(stock()).isEqualTo(new Stock(0, 1, 0, 1));
        assertThat(reservations("RESERVED")).isEqualTo(1);
        assertThat(reservations("REJECTED")).isEqualTo(49);
    }

    @Test
    void nobodyIsRefusedWhileStockLasts() throws Exception {
        supply(30);

        inParallel(50, i -> service.reserve(new ReserveStock(UUID.randomUUID(), bouquet, 1)));

        assertThat(stock()).isEqualTo(new Stock(0, 30, 0, 30));
        assertThat(reservations("REJECTED")).isEqualTo(20);
    }

    @Test
    void sameCommandDeliveredFiftyTimesReservesOnce() throws Exception {
        supply(10);
        var command = new ReserveStock(UUID.randomUUID(), bouquet, 2);

        inParallel(50, i -> service.reserve(command));

        assertThat(stock()).isEqualTo(new Stock(8, 2, 0, 10));
    }

    @Test
    void confirmAndReleaseRaceClosesReservationOnce() throws Exception {
        supply(5);
        UUID order = UUID.randomUUID();
        service.reserve(new ReserveStock(order, bouquet, 1));

        inParallel(50, i -> {
            if (i % 2 == 0) {
                service.confirm(new ConfirmStock(order, bouquet));
            } else {
                service.release(new ReleaseStock(order, bouquet));
            }
        });

        var stock = stock();
        assertThat(stock.reserved()).isZero();
        assertThat(stock.available() + stock.sold()).isEqualTo(5);
    }

    @Test
    void replayedRejectionDoesNotReserveAfterRestock() {
        var command = new ReserveStock(UUID.randomUUID(), bouquet, 1);
        service.reserve(command);
        supply(1);

        service.reserve(command);

        assertThat(stock()).isEqualTo(new Stock(1, 0, 0, 1));
    }

    interface Task {
        void run(int index);
    }

    private static void inParallel(int threads, Task task) throws Exception {
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(threads)) {
            List<? extends Future<?>> results = IntStream.range(0, threads)
                    .mapToObj(i -> pool.submit(() -> {
                        start.await();
                        task.run(i);
                        return null;
                    }))
                    .toList();
            start.countDown();
            for (var result : results) {
                result.get();
            }
        }
    }
}
