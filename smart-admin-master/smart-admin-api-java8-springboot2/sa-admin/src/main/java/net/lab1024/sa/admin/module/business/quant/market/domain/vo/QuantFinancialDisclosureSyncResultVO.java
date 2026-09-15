package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class QuantFinancialDisclosureSyncResultVO {
    private LocalDate startReportDate;
    private LocalDate endReportDate;
    private Integer requestedPeriodCount = 0;
    private Integer succeededPeriodCount = 0;
    private Integer receivedDisclosureCount = 0;
    private Integer matchedSecurityCount = 0;
    private Integer unmatchedSecurityCount = 0;
    private Integer reconciledMetricCount = 0;
    private Integer removedPlaceholderCount = 0;
    private List<String> warnings = new ArrayList<>();
}
