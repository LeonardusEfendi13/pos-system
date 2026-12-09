package com.pos.posApps.DTO.Dtos;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ReturDTO {
    private Long id;
    private String returNumber;
    private LocalDateTime tanggalRetur;
    private Long supplierId;
    private String supplierName;
    private Long salesId;
    private String salesName;
    private String salesPhone;
    private String statusRetur;
    private String lastUpdateBy;
    // Count of lines and sum of qty.
    private long totalItem;
    private long jumlahItem;
    private List<ReturDetailDTO> details;
}
