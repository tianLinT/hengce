package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.Data;

import java.time.LocalDate;

@Data
public class KlineSyncResultDTO {
    private Integer returnCount;
    private Integer writeCount;
    private LocalDate earliestDate;
    private LocalDate latestDate;
    private String qualityStatus;
    private String qualityProblemReason;
    /** 本次实际使用的远端数据源。 */
    private String dataSource;

    public KlineSyncResultDTO(Integer returnCount, Integer writeCount) {
        this(returnCount, writeCount, null, null, null, null);
    }

    public KlineSyncResultDTO(Integer returnCount, Integer writeCount, LocalDate earliestDate, LocalDate latestDate,
                              String qualityStatus, String qualityProblemReason) {
        this.returnCount = returnCount;
        this.writeCount = writeCount;
        this.earliestDate = earliestDate;
        this.latestDate = latestDate;
        this.qualityStatus = qualityStatus;
        this.qualityProblemReason = qualityProblemReason;
    }
}
