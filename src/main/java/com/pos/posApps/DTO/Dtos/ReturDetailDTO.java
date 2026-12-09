package com.pos.posApps.DTO.Dtos;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ReturDetailDTO {
    private String shortName;
    private String fullName;
    private Long qty;
    private String reason;
    // Read side of the edit bootstrap only (null in list rows and in save requests).
    private Long productId;
    private Long stok;

    public ReturDetailDTO(String shortName, String fullName, Long qty, String reason) {
        this.shortName = shortName;
        this.fullName = fullName;
        this.qty = qty;
        this.reason = reason;
    }
}
