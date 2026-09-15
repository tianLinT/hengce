package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** BaoStock或交易所官方证据返回的批量历史ST状态。 */
@Data
public class QuantSecurityStatusHistoryBatchDTO {
    private String provider;
    private String source;
    private LocalDate startDate;
    private LocalDate endDate;
    private Integer requestedCount;
    private Integer succeededCount;
    private Integer failedCount;
    private List<SecurityHistoryItem> items = new ArrayList<>();
    private List<String> warnings = new ArrayList<>();

    @Data
    public static class SecurityHistoryItem {
        private String symbol;
        private String provider;
        private LocalDate firstObservationDate;
        private LocalDate lastObservationDate;
        private String error;
        private List<StatusSegment> segments = new ArrayList<>();
    }

    @Data
    public static class StatusSegment {
        private LocalDate effectiveStartDate;
        private LocalDate effectiveEndDate;
        private Boolean listedFlag;
        private Boolean stFlag;
    }
}
