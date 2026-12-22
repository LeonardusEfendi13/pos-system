package com.pos.posApps.Repository;

import com.pos.posApps.Entity.ProductEntity;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface ProductRepository extends JpaRepository<ProductEntity, Long> {

    @Query("SELECT p FROM ProductEntity p " +
            "WHERE p.clientEntity.clientId = :clientId " +
            "AND p.deletedAt IS NULL " +
            "AND (:supplierId IS NULL OR p.supplierEntity.supplierId = :supplierId) " +
            "AND (:categoryId IS NULL OR p.categoryEntity.categoryId = :categoryId) " +
            "AND (" +
            "    LOWER(p.shortName) LIKE LOWER(CONCAT('%', :search, '%')) " +
            "    OR LOWER(p.fullName) LIKE LOWER(CONCAT('%', :search, '%'))" +
            ")")
    Page<ProductEntity> searchProducts(
            @Param("clientId") Long clientId,
            @Param("search") String search,
            Pageable pageable,
            @Param("supplierId") Long supplierId,
            @Param("categoryId") Long categoryId
    );

    @Query("""
                SELECT p FROM ProductEntity p
                WHERE p.clientEntity.clientId = :clientId
                  AND (:supplierId IS NULL OR p.supplierEntity.supplierId = :supplierId)
                  AND (:categoryId IS NULL OR p.categoryEntity.categoryId = :categoryId)
                  AND p.deletedAt IS NULL
            """)
    Page<ProductEntity> findAllWithPricesByClientId(
            @Param("clientId") Long clientId,
            Pageable pageable,
            @Param("supplierId") Long supplierId,
            @Param("categoryId") Long categoryId
    );

    @Query("""
                SELECT p FROM ProductEntity p
                WHERE (p.fullName = :fullName OR p.shortName = :shortName OR p.productId = :productId)
                  AND p.clientEntity.clientId = :clientId
                  AND p.deletedAt IS NULL
            """)
    ProductEntity findFirstActiveProduct(String fullName, String shortName, Long productId, Long clientId);


    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints({
            @QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"),
            @QueryHint(name = "jakarta.persistence.cache.storeMode", value = "REFRESH") // ⬅ WAJIB
    })
    @Query("""
                SELECT p
                FROM ProductEntity p
                WHERE p.fullName = :fullname
                  AND p.shortName = :shortName
                  AND p.deletedAt IS NULL
                  AND p.clientEntity.clientId = :clientId
            """)
    ProductEntity findAndLockProduct(
            @Param("fullname") String fullname,
            @Param("shortName") String shortName,
            @Param("clientId") Long clientId
    );

    Optional<ProductEntity> findFirstByProductIdAndDeletedAtIsNull(Long productId);

    Optional<ProductEntity> findFirstByProductIdAndClientEntity_ClientIdAndDeletedAtIsNull(Long productId, Long clientId);

    Optional<ProductEntity> findFirstByFullNameAndShortNameAndClientEntity_ClientIdAndDeletedAtIsNull(
            String fullName,
            String shortName,
            Long clientId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints({
            @QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"),
            @QueryHint(name = "jakarta.persistence.cache.storeMode", value = "REFRESH")
    })
    @Query("""
            SELECT p
            FROM ProductEntity p
            WHERE p.productId = :productId
              AND p.deletedAt IS NULL
              AND p.clientEntity.clientId = :clientId
            """)
    Optional<ProductEntity> findAndLockByProductId(
            @Param("productId") Long productId,
            @Param("clientId") Long clientId
    );

    // Pretel reversal still books stock on products retired after the sale
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints({
            @QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"),
            @QueryHint(name = "jakarta.persistence.cache.storeMode", value = "REFRESH")
    })
    @Query("""
            SELECT p
            FROM ProductEntity p
            WHERE p.productId = :productId
              AND p.clientEntity.clientId = :clientId
            """)
    Optional<ProductEntity> findAndLockByProductIdIncludingDeleted(
            @Param("productId") Long productId,
            @Param("clientId") Long clientId
    );

    boolean existsByFullNameAndClientEntity_ClientIdAndDeletedAtIsNullAndProductIdNot(
            String fullName, Long clientId, Long excludedProductId
    );

    boolean existsByShortNameAndClientEntity_ClientIdAndDeletedAtIsNullAndProductIdNot(
            String shortName, Long clientId, Long excludedProductId
    );

    boolean existsByProductIdAndClientEntity_ClientIdAndDeletedAtIsNullAndProductIdNot(
            Long productId, Long clientId, Long excludedProductId
    );

    @Query("""
                SELECT p.productId
                FROM ProductEntity p
                WHERE p.clientEntity.clientId = :clientId
                  AND p.deletedAt IS NULL
                  AND p.productPricesEntity IS NOT EMPTY
                ORDER BY p.productId DESC
            """)
    Page<Long> findProductIds(@Param("clientId") Long clientId, Pageable pageable);

    @Query("SELECT SUM(p.stock * p.supplierPrice) FROM ProductEntity p WHERE p.clientEntity.clientId = :clientId")
    BigDecimal sumInventoryValue(@Param("clientId") Long clientId);


    @Query("""
                SELECT p FROM ProductEntity p
                LEFT JOIN FETCH p.productPricesEntity
                WHERE p.clientEntity.clientId = :clientId
                AND p.deletedAt IS NULL
                AND (
                    LOWER(p.shortName) LIKE LOWER(CONCAT('%', :keyword, '%'))
                    OR LOWER(p.fullName) LIKE LOWER(CONCAT('%', :keyword, '%'))
                )
                ORDER BY p.fullName
            """)
    List<ProductEntity> findAllWithPricesByClientId(
            @Param("clientId") Long clientId,
            @Param("keyword") String keyword
    );


    // Search by shortName only
    @Query("""
                SELECT p FROM ProductEntity p
                LEFT JOIN FETCH p.productPricesEntity
                WHERE p.clientEntity.clientId = :clientId
                AND LOWER(p.shortName) LIKE LOWER(CONCAT('%', :keyword, '%'))
                AND p.deletedAt IS NULL
                ORDER BY p.fullName
            """)
    List<ProductEntity> findByShortNameContaining(
            @Param("clientId") Long clientId,
            @Param("keyword") String keyword
    );

    // Search by fullName only
    @Query("""
                SELECT p FROM ProductEntity p
                LEFT JOIN FETCH p.productPricesEntity
                WHERE p.clientEntity.clientId = :clientId
                AND LOWER(p.fullName) LIKE LOWER(CONCAT('%', :keyword, '%'))
                AND p.deletedAt IS NULL
                ORDER BY p.fullName
            """)
    List<ProductEntity> findByFullNameContaining(
            @Param("clientId") Long clientId,
            @Param("keyword") String keyword
    );

    ProductEntity findByShortNameAndClientEntity_ClientIdAndDeletedAtIsNull(String shortName, Long clientId);

    @Query("""
                SELECT p FROM ProductEntity p
                WHERE p.clientEntity.clientId = :clientId
                AND (:supplierId IS NULL OR p.supplierEntity.supplierId = :supplierId)
                AND p.minimumStock > 0
                AND p.stock <= p.minimumStock
                AND p.deletedAt IS NULL
                ORDER BY p.fullName
            """)
    List<ProductEntity> getUnderstockProductData(Long clientId, Long supplierId);

    @Query("""
            SELECT DISTINCT p
            FROM ProductEntity p
            WHERE
                (
                    (:field = 'shortName' AND LOWER(p.shortName) LIKE LOWER(CONCAT('%', :keyword, '%')))
                    OR
                    (:field = 'fullName' AND LOWER(p.fullName) LIKE LOWER(CONCAT('%', :keyword, '%')))
                )
            AND p.deletedAt IS NULL
            ORDER BY p.fullName
            """)
    List<ProductEntity> searchByProductName(
            @Param("keyword") String keyword,
            @Param("field") String field
    );

    @Query("""
            SELECT DISTINCT p
            FROM ProductEntity p
            JOIN CompatibleProductsEntity cp ON cp.productEntity = p
            JOIN VehicleEntity v ON cp.vehicleEntity = v
            WHERE
                LOWER(v.model) LIKE LOWER(CONCAT('%', :vehicleKeyword, '%'))
            AND (
                    (:field = 'shortName' AND LOWER(p.shortName) LIKE LOWER(CONCAT('%', :productKeyword, '%')))
                 OR (:field = 'fullName' AND LOWER(p.fullName) LIKE LOWER(CONCAT('%', :productKeyword, '%')))
                )
            AND p.deletedAt IS NULL
            ORDER BY p.fullName
            """)
    List<ProductEntity> searchByVehicleAndProductKeyword(
            @Param("vehicleKeyword") String vehicleKeyword,
            @Param("productKeyword") String productKeyword,
            @Param("field") String field
    );

    List<ProductEntity> findAllByShortNameInAndClientEntity_ClientIdAndDeletedAtIsNull(
            List<String> shortNames, Long clientId);

    List<ProductEntity> findAllByProductIdInAndDeletedAtIsNull(Collection<Long> productIds);

    List<ProductEntity> findAllByProductIdInAndClientEntity_ClientIdAndDeletedAtIsNull(Collection<Long> productIds, Long clientId);

    boolean existsByCategoryEntity_CategoryIdAndDeletedAtIsNull(Long categoryId);

    @Query("""
            SELECT p FROM ProductEntity p
            LEFT JOIN FETCH p.supplierEntity
            WHERE p.productId = :productId
              AND p.clientEntity.clientId = :clientId
            """)
    Optional<ProductEntity> findByProductIdAndClientId(
            @Param("productId") Long productId,
            @Param("clientId") Long clientId
    );

}
