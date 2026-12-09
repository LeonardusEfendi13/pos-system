package com.pos.posApps.DTO.Dtos;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ReturBootstrapDTO {
    private KasirClientDTO client;
    private ReturDTO retur;
    private String role;
    // Active suppliers with their active sales, for the header selects.
    private List<SupplierDTO> suppliers;
}
