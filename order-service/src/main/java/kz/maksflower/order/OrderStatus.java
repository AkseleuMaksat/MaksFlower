package kz.maksflower.order;

public enum OrderStatus {
    PENDING,
    RESERVED,
    PAID,
    CONFIRMED,
    CANCELLED;

    public boolean canBecome(OrderStatus next) {
        return switch (this) {
            case PENDING -> next == RESERVED || next == CANCELLED;
            case RESERVED -> next == PAID || next == CANCELLED;
            case PAID -> next == CONFIRMED;
            case CONFIRMED, CANCELLED -> false;
        };
    }
}
