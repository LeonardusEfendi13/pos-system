package com.pos.posApps.DTO.Dtos;

import lombok.Data;

import java.util.List;

@Data
public class CreateSupplierRequest {
    private String supplierName;
    private List<SupplierSalesDTO> sales;
}
