package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class KlineSyncResultDTO {
    private Integer returnCount;
    private Integer writeCount;
}
