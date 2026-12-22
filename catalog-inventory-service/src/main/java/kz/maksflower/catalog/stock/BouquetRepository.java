package kz.maksflower.catalog.stock;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface BouquetRepository extends JpaRepository<Bouquet, UUID> {}
