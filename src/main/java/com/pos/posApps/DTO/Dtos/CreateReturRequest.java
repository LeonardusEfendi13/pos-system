package com.pos.posApps.DTO.Dtos;

import lombok.Data;

import java.util.List;

@Data
public class CreateReturRequest {
    private Long supplierId;
    private Long salesId;
    private List<ReturDetailDTO> details;
}
