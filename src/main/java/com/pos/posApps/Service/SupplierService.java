package com.pos.posApps.Service;

import com.pos.posApps.DTO.Dtos.SupplierSalesDTO;
import com.pos.posApps.Entity.ClientEntity;
import com.pos.posApps.Entity.SupplierEntity;
import com.pos.posApps.Entity.SupplierSalesEntity;
import com.pos.posApps.Repository.SupplierRepository;
import com.pos.posApps.Repository.SupplierSalesRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Optional;

import static com.pos.posApps.Util.Generator.getCurrentTimestamp;

@Service
public class SupplierService {
    @Autowired
    SupplierRepository supplierRepository;

    @Autowired
    SupplierSalesRepository supplierSalesRepository;

    public String getSupplierDataById(Long supplierId, Long clientId){
        Optional<SupplierEntity> supplierOpt =  supplierRepository.findFirstBySupplierIdAndDeletedAtIsNullAndClientEntity_ClientId(supplierId, clientId);
        if(supplierOpt.isEmpty()){
            return "INVALID";
        }
        return supplierOpt.get().getSupplierName();
    }

    public List<SupplierEntity> getSupplierList(Long clientId){
        return supplierRepository.findAllByClientEntity_ClientIdAndDeletedAtIsNullOrderBySupplierNameAsc(clientId);
    }

    public Boolean insertSupplier(String supplierName, ClientEntity clientData){
        return insertSupplier(supplierName, clientData, null);
    }

    @Transactional
    public Boolean insertSupplier(String supplierName, ClientEntity clientData, List<SupplierSalesDTO> sales){
        try{
            SupplierEntity supplierEntity = supplierRepository.findFirstBySupplierNameIgnoreCaseAndClientEntity_ClientIdAndDeletedAtIsNull(supplierName, clientData.getClientId());
            if(supplierEntity != null){
                return false;
            }

//            SupplierEntity lastSupplierData = supplierRepository.findFirstByOrderBySupplierIdDesc();
//            Long lastSupplierId = lastSupplierData == null ? 0L : lastSupplierData.getSupplierId();
//            Long newSupplierId = Generator.generateId(lastSupplierId);
            SupplierEntity newSupplierEntity = new SupplierEntity();
//            newSupplierEntity.setSupplierId(newSupplierId);
            newSupplierEntity.setSupplierName(supplierName);
            newSupplierEntity.setClientEntity(clientData);
            supplierRepository.save(newSupplierEntity);
            syncSales(newSupplierEntity, clientData, sales);
            return true;
        }catch (Exception e){
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return false;
        }
    }

    public Boolean editSupplier(Long supplierId, String supplierName, ClientEntity clientData){
        return editSupplier(supplierId, supplierName, clientData, null);
    }

    @Transactional
    public Boolean editSupplier(Long supplierId, String supplierName, ClientEntity clientData, List<SupplierSalesDTO> sales){
        try{
            SupplierEntity supplierEntity = supplierRepository.findFirstBySupplierIdAndClientEntity_ClientIdAndDeletedAtIsNull(supplierId, clientData.getClientId());
            if(supplierEntity == null){
                return false;
            }

            // Check if another supplier with the same name exists (excluding the current one)
            boolean nameExists = supplierRepository.existsBySupplierNameIgnoreCaseAndClientEntity_ClientIdAndDeletedAtIsNullAndSupplierIdNot(
                    supplierName, clientData.getClientId(), supplierId
            );

            if (nameExists) {
                return false; // Duplicate name exists
            }

            supplierEntity.setSupplierName(supplierName);
            supplierRepository.save(supplierEntity);
            syncSales(supplierEntity, clientData, sales);
            return true;
        }catch (Exception e){
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return false;
        }
    }

    @Transactional
    public Boolean disableSupplier(Long supplierId, ClientEntity clientData){
        try{
            SupplierEntity supplierEntity = supplierRepository.findFirstBySupplierIdAndClientEntity_ClientIdAndDeletedAtIsNull(supplierId, clientData.getClientId());
            if(supplierEntity == null){
                return false;
            }

            supplierEntity.setDeletedAt(getCurrentTimestamp());
            supplierRepository.save(supplierEntity);
            return true;
        }catch (Exception e){
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return false;
        }
    }

    public Map<Long, List<SupplierSalesEntity>> getSalesBySupplierIds(List<Long> supplierIds){
        Map<Long, List<SupplierSalesEntity>> result = new HashMap<>();
        if (supplierIds == null || supplierIds.isEmpty()) {
            return result;
        }
        for (SupplierSalesEntity sales : supplierSalesRepository
                .findAllBySupplierEntity_SupplierIdInAndDeletedAtIsNullOrderBySalesIdAsc(supplierIds)) {
            result.computeIfAbsent(sales.getSupplierEntity().getSupplierId(), key -> new java.util.ArrayList<>())
                    .add(sales);
        }
        return result;
    }

    public List<SupplierSalesEntity> getSalesBySupplierId(Long supplierId){
        return supplierSalesRepository.findAllBySupplierEntity_SupplierIdAndDeletedAtIsNullOrderBySalesIdAsc(supplierId);
    }

    // null = the caller did not send a sales list, so leave the existing rows untouched.
    private void syncSales(SupplierEntity supplier, ClientEntity clientData, List<SupplierSalesDTO> requested){
        if (requested == null) {
            return;
        }
        List<SupplierSalesEntity> existing = supplierSalesRepository
                .findAllBySupplierEntity_SupplierIdAndDeletedAtIsNullOrderBySalesIdAsc(supplier.getSupplierId());
        Map<Long, SupplierSalesEntity> existingById = new HashMap<>();
        for (SupplierSalesEntity row : existing) {
            existingById.put(row.getSalesId(), row);
        }

        Set<Long> keptIds = new HashSet<>();
        for (SupplierSalesDTO dto : requested) {
            String name = dto.getSalesName() == null ? "" : dto.getSalesName().trim();
            if (name.isEmpty()) {
                continue;
            }
            String phone = dto.getSalesPhone() == null ? null : dto.getSalesPhone().trim();
            SupplierSalesEntity row = dto.getSalesId() == null ? null : existingById.get(dto.getSalesId());
            if (row == null) {
                row = new SupplierSalesEntity();
                row.setSupplierEntity(supplier);
                row.setClientEntity(clientData);
            } else {
                keptIds.add(row.getSalesId());
            }
            row.setSalesName(name);
            row.setSalesPhone(phone == null || phone.isEmpty() ? null : phone);
            supplierSalesRepository.save(row);
        }

        for (SupplierSalesEntity row : existing) {
            if (!keptIds.contains(row.getSalesId())) {
                row.setDeletedAt(getCurrentTimestamp());
                supplierSalesRepository.save(row);
            }
        }
    }
}
