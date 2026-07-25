package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

@Data
public class KlineBatchSyncStatusVO {
    private Boolean running;
    private Integer total;
    private Integer processed;
    private Integer success;
    private Integer failed;
    private Integer skipped;
    private String currentSecurity;
    private String message;
}
