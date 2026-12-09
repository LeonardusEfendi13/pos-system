package com.pos.posApps.Repository;

import com.pos.posApps.Entity.ReturEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface ReturRepository extends JpaRepository<ReturEntity, Long> {
    Optional<ReturEntity> findFirstByReturIdAndClientEntity_ClientIdAndDeletedAtIsNull(Long returId, Long clientId);

    // status and search are passed as "" when not filtering (a null String parameter
    // has no type on Postgres inside LIKE / comparison expressions).
    @Query("""
            SELECT r FROM ReturEntity r
            LEFT JOIN r.supplierEntity s
            LEFT JOIN r.salesEntity sa
            WHERE r.deletedAt IS NULL
            AND r.clientEntity.clientId = :clientId
            AND r.createdAt BETWEEN :startDate AND :endDate
            AND (:status = '' OR r.statusRetur = :status)
            AND (
                LOWER(r.returNumber) LIKE LOWER(CONCAT('%', :search, '%'))
                OR LOWER(COALESCE(s.supplierName, '')) LIKE LOWER(CONCAT('%', :search, '%'))
                OR LOWER(COALESCE(sa.salesName, '')) LIKE LOWER(CONCAT('%', :search, '%'))
            )
            ORDER BY r.returId DESC
            """)
    List<ReturEntity> search(
            @Param("clientId") Long clientId,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            @Param("status") String status,
            @Param("search") String search
    );
}
