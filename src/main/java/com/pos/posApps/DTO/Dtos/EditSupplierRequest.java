package com.pos.posApps.DTO.Dtos;

import lombok.Data;

import java.util.List;

@Data
public class EditSupplierRequest {
    private Long supplierId;
    private String supplierName;
    // Full list: rows without salesId are added, listed ids are updated, missing ids are soft-deleted.
    private List<SupplierSalesDTO> sales;
}
