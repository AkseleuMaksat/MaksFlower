package kz.maksflower.catalog.stock;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.UUID;

/** Карточка букета. Меняется редко и людьми, поэтому здесь оптимистическая блокировка уместна. */
@Entity
@Table(name = "bouquets")
class Bouquet {
    @Id
    private UUID id;

    @Column(name = "price_kzt")
    private long priceKzt;

    @Version
    private long version;

    protected Bouquet() {}

    long version() {
        return version;
    }

    void changePrice(long newPriceKzt) {
        this.priceKzt = newPriceKzt;
    }
}
