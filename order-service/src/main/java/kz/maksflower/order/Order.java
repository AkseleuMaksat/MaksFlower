package kz.maksflower.order;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Заказ сам охраняет свои переходы: недопустимый статус получить нельзя ни из API, ни из события. */
@Entity
@Table(name = "orders")
public class Order {
    @Id
    private UUID id;

    private UUID customerId;
    private String idempotencyKey;
    private String requestHash;
    private UUID bouquetId;
    private String bouquetName;
    private int quantity;
    private Long unitPriceKzt;

    @Enumerated(EnumType.STRING)
    private OrderStatus status;

    @Enumerated(EnumType.STRING)
    private CancelReason cancelReason;

    private Instant cancelRequestedAt;
    private Instant reservedUntil;
    private String recipientName;
    private String phone;
    private String address;
    private LocalDate deliveryDate;
    private String cardMessage;
    private Instant createdAt;

    @Version
    private Long version;

    protected Order() {}

    Order(UUID customerId, String idempotencyKey, String requestHash, CreateOrderRequest request) {
        this.id = UUID.randomUUID();
        this.customerId = customerId;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.bouquetId = request.bouquetId();
        this.quantity = request.quantity();
        this.recipientName = request.recipientName();
        this.phone = request.phone();
        this.address = request.address();
        this.deliveryDate = request.deliveryDate();
        this.cardMessage = request.cardMessage();
        this.status = OrderStatus.PENDING;
        this.createdAt = Instant.now();
    }

    void reserve(String bouquetName, long unitPriceKzt, Instant until) {
        moveTo(OrderStatus.RESERVED);
        this.bouquetName = bouquetName;
        this.unitPriceKzt = unitPriceKzt;
        this.reservedUntil = until;
    }

    /** Деньги списаны раньше, чем отмена дошла до платежей: заказ продолжается. */
    void pay() {
        moveTo(OrderStatus.PAID);
        this.cancelRequestedAt = null;
        this.cancelReason = null;
    }

    void confirm() {
        moveTo(OrderStatus.CONFIRMED);
    }

    void requestCancel(CancelReason reason) {
        this.cancelRequestedAt = Instant.now();
        this.cancelReason = reason;
    }

    void cancel(CancelReason reason) {
        moveTo(OrderStatus.CANCELLED);
        this.cancelReason = reason;
    }

    private void moveTo(OrderStatus next) {
        if (!status.canBecome(next)) {
            throw new IllegalStateException("Order " + id + ": " + status + " -> " + next);
        }
        this.status = next;
    }

    Long totalKzt() {
        return unitPriceKzt == null ? null : Math.multiplyExact(unitPriceKzt, (long) quantity);
    }

    boolean cancelRequested() {
        return cancelRequestedAt != null && status == OrderStatus.RESERVED;
    }

    UUID id() {
        return id;
    }

    UUID customerId() {
        return customerId;
    }

    String requestHash() {
        return requestHash;
    }

    UUID bouquetId() {
        return bouquetId;
    }

    String bouquetName() {
        return bouquetName;
    }

    int quantity() {
        return quantity;
    }

    Long unitPriceKzt() {
        return unitPriceKzt;
    }

    OrderStatus status() {
        return status;
    }

    CancelReason cancelReason() {
        return cancelReason;
    }

    Instant reservedUntil() {
        return reservedUntil;
    }

    String recipientName() {
        return recipientName;
    }

    String phone() {
        return phone;
    }

    String address() {
        return address;
    }

    LocalDate deliveryDate() {
        return deliveryDate;
    }

    String cardMessage() {
        return cardMessage;
    }

    Instant createdAt() {
        return createdAt;
    }
}
