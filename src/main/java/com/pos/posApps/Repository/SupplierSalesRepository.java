package com.pos.posApps.Repository;

import com.pos.posApps.Entity.SupplierSalesEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface SupplierSalesRepository extends JpaRepository<SupplierSalesEntity, Long> {
    List<SupplierSalesEntity> findAllBySupplierEntity_SupplierIdAndDeletedAtIsNullOrderBySalesIdAsc(Long supplierId);

    List<SupplierSalesEntity> findAllBySupplierEntity_SupplierIdInAndDeletedAtIsNullOrderBySalesIdAsc(Collection<Long> supplierIds);

    Optional<SupplierSalesEntity> findFirstBySalesIdAndSupplierEntity_SupplierIdAndDeletedAtIsNull(Long salesId, Long supplierId);

    // Includes soft-deleted rows: an old retur keeps showing the sales name.
    Optional<SupplierSalesEntity> findFirstBySalesIdAndClientEntity_ClientId(Long salesId, Long clientId);
}
