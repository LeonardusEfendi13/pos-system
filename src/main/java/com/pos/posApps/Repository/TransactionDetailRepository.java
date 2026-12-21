package com.pos.posApps.Repository;

import com.pos.posApps.DTO.Dtos.Home.HomeProductDTO;
import com.pos.posApps.Entity.TransactionDetailEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface TransactionDetailRepository extends JpaRepository<TransactionDetailEntity, Long> {
    List<TransactionDetailEntity> findAllByTransactionEntity_TransactionIdAndDeletedAtIsNullOrderByTransactionDetailIdDesc(Long transactionId);
    void deleteAllByTransactionEntity_TransactionId(Long transactionId);

    @Query("""
    SELECT new com.pos.posApps.DTO.Dtos.Home.HomeProductDTO(
        p.productId,
        p.fullName,
        SUM(td.qty)
    )
    FROM TransactionDetailEntity td
    JOIN td.transactionEntity t
    JOIN ProductEntity p ON p.productId = td.productId
    WHERE td.deletedAt IS NULL
      AND t.deletedAt IS NULL
      AND p.deletedAt IS NULL
      AND td.productId IS NOT NULL
      AND t.clientEntity.clientId = :clientId
      AND p.clientEntity.clientId = :clientId
      AND td.createdAt BETWEEN :startDate AND :endDate
    GROUP BY p.productId, p.fullName
    ORDER BY SUM(td.qty) DESC
""")
    List<HomeProductDTO> findTopProducts(
            @Param("clientId") Long clientId,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            Pageable pageable
    );

    // Aggregates per product first and joins product/supplier afterwards, so those joins run once per
    // product instead of once per sold line. product_id is the entity id, so a product matches one row
    // per client (the migrated dump has no unique constraint, but no duplicates either), which keeps the
    // result identical to grouping by the product name columns.
    @Query(value = """
            SELECT
                a.product_id AS product_id,
                COALESCE(
                    NULLIF(p.full_name, ''),
                    NULLIF(a.line_full_name, ''),
                    NULLIF(p.short_name, ''),
                    NULLIF(a.line_short_name, ''),
                    'Tanpa nama'
                ) AS product_name,
                COALESCE(NULLIF(p.short_name, ''), NULLIF(a.line_short_name, ''), '') AS short_name,
                COALESCE(s.supplier_name, '') AS supplier_name,
                a.qty AS qty,
                a.total_harga AS total_harga,
                a.laba AS laba
            FROM (
                SELECT
                    d.product_id AS product_id,
                    MAX(d.full_name) AS line_full_name,
                    MAX(d.short_name) AS line_short_name,
                    SUM(d.qty) AS qty,
                    SUM(d.total_price) AS total_harga,
                    SUM(COALESCE(d.total_profit, 0)) AS laba
                FROM transaction t
                JOIN transaction_detail d ON d.transaction_id = t.transaction_id
                WHERE t.client_id = :clientId
                  AND t.deleted_at IS NULL
                  AND d.deleted_at IS NULL
                  AND d.product_id IS NOT NULL
                  AND t.created_at BETWEEN :startDate AND :endDate
                GROUP BY d.product_id
                HAVING SUM(d.qty) > 0
            ) a
            LEFT JOIN product p
                ON p.product_id = a.product_id
               AND p.client_id = :clientId
            LEFT JOIN supplier s ON s.supplier_id = p.supplier_id
            WHERE (:supplierId IS NULL OR p.supplier_id = :supplierId)
            """, nativeQuery = true)
    List<Object[]> findPenjualanPerBarang(
            @Param("clientId") Long clientId,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            @Param("supplierId") Long supplierId
    );

    @Query(value = """
            SELECT
                d.product_id AS product_id,
                CASE
                    WHEN t.is_cash = FALSE THEN 'credit'
                    WHEN tp.transaction_payment_id IS NOT NULL
                        THEN COALESCE(NULLIF(LOWER(tp.payment_method_type), ''), 'cash')
                    ELSE COALESCE(NULLIF(LOWER(t.payment_method_type), ''), 'cash')
                END AS method_type,
                CASE
                    WHEN t.is_cash = FALSE THEN COALESCE(NULLIF(t.payment_type_name, ''), 'Kredit')
                    WHEN tp.transaction_payment_id IS NOT NULL
                        THEN COALESCE(NULLIF(tp.payment_type_name, ''), 'Cash')
                    ELSE COALESCE(NULLIF(t.payment_type_name, ''), 'Cash')
                END AS type_name,
                CASE
                    WHEN t.is_cash = FALSE THEN COALESCE(NULLIF(t.payment_type_name, ''), 'Kredit')
                    WHEN tp.transaction_payment_id IS NOT NULL
                        THEN COALESCE(NULLIF(tp.payment_method_name, ''), NULLIF(tp.payment_type_name, ''), 'Cash')
                    ELSE COALESCE(NULLIF(t.payment_method_name, ''), NULLIF(t.payment_type_name, ''), 'Cash')
                END AS method_name,
                SUM(
                    CASE
                        WHEN t.is_cash = FALSE THEN COALESCE(d.total_price, 0)
                        WHEN tp.transaction_payment_id IS NOT NULL THEN
                            COALESCE(d.total_price, 0) * COALESCE(tp.amount, 0)
                                / NULLIF(pay.pay_sum, 0)
                        ELSE COALESCE(d.total_price, 0)
                    END
                ) AS amount
            FROM transaction t
            JOIN transaction_detail d ON d.transaction_id = t.transaction_id
            LEFT JOIN product p
                ON p.product_id = d.product_id
               AND p.client_id = t.client_id
            LEFT JOIN transaction_payment tp
                ON tp.transaction_id = t.transaction_id
               AND t.is_cash = TRUE
            LEFT JOIN (
                SELECT transaction_id, SUM(amount) AS pay_sum
                FROM transaction_payment
                GROUP BY transaction_id
            ) pay ON pay.transaction_id = t.transaction_id
            WHERE t.client_id = :clientId
              AND t.deleted_at IS NULL
              AND d.deleted_at IS NULL
              AND d.product_id IS NOT NULL
              AND t.created_at BETWEEN :startDate AND :endDate
              AND (:supplierId IS NULL OR p.supplier_id = :supplierId)
            GROUP BY 1, 2, 3, 4
            """, nativeQuery = true)
    List<Object[]> findPenjualanMetodePerBarang(
            @Param("clientId") Long clientId,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            @Param("supplierId") Long supplierId
    );

    @Query(value = """
            SELECT
                CASE
                    WHEN :filter = 'year' THEN TO_CHAR(t.created_at, 'YYYY')
                    WHEN :filter = 'month' THEN TO_CHAR(t.created_at, 'YYYY-MM')
                    ELSE TO_CHAR(t.created_at, 'YYYY-MM-DD')
                END AS period,
                SUM(d.qty) AS qty,
                SUM(d.total_price) AS total_harga,
                SUM(COALESCE(d.total_profit, 0)) AS laba
            FROM transaction t
            JOIN transaction_detail d ON d.transaction_id = t.transaction_id
            WHERE t.client_id = :clientId
              AND d.product_id = :productId
              AND t.deleted_at IS NULL
              AND d.deleted_at IS NULL
              AND t.created_at BETWEEN :startDate AND :endDate
            GROUP BY period
            ORDER BY period ASC
            """, nativeQuery = true)
    List<Object[]> findPenjualanBarangPerWaktu(
            @Param("clientId") Long clientId,
            @Param("productId") Long productId,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            @Param("filter") String filter
    );

    @Query(value = """
            SELECT
                COALESCE(
                    NULLIF(MAX(d.full_name), ''),
                    NULLIF(MAX(d.short_name), ''),
                    'Tanpa nama'
                ) AS product_name
            FROM transaction_detail d
            JOIN transaction t ON t.transaction_id = d.transaction_id
            WHERE t.client_id = :clientId
              AND d.product_id = :productId
              AND t.deleted_at IS NULL
              AND d.deleted_at IS NULL
            HAVING COUNT(d.transaction_detail_id) > 0
            """, nativeQuery = true)
    List<String> findSoldProductLabel(
            @Param("clientId") Long clientId,
            @Param("productId") Long productId
    );
}
