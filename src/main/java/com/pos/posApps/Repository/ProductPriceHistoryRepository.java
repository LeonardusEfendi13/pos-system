package com.pos.posApps.Repository;

import com.pos.posApps.Entity.ProductPriceHistoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface ProductPriceHistoryRepository extends JpaRepository<ProductPriceHistoryEntity, Long> {

    /** The active row of each product. history_id follows input order. */
    @Query(value = """
            SELECT DISTINCT ON (product_id) *
            FROM product_price_history
            WHERE product_id IN (:productIds) AND voided_at IS NULL
            ORDER BY product_id, history_id DESC
            """, nativeQuery = true)
    List<ProductPriceHistoryEntity> findLatestByProductIds(@Param("productIds") Collection<Long> productIds);

    List<ProductPriceHistoryEntity> findAllByPurchasingIdAndVoidedAtIsNull(Long purchasingId);
}
