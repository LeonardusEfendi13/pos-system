package com.pos.posApps.DTO.Dtos;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ReturSaveResponseDTO {
    private boolean status;
    private String message;
    private Long returId;
    private String returNumber;
}
