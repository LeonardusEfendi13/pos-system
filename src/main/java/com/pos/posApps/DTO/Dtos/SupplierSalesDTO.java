package com.pos.posApps.DTO.Dtos;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class SupplierSalesDTO {
    // Null when the row is new (create/edit request).
    private Long salesId;
    private String salesName;
    private String salesPhone;
}
