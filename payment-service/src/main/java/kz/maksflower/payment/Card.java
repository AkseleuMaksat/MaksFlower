package kz.maksflower.payment;

/** Тестовые карты: каждая заставляет банк вести себя по-своему. */
public enum Card {
    SUCCESS,
    DECLINE,
    TIMEOUT,
    FLAKY,
    DOWN
}
