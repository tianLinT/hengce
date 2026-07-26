package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class PaperOperationResultVO {
    private LocalDate businessDate;
    private Integer createdPlanCount = 0;
    private Integer processedPlanCount = 0;
    private Integer filledOrderCount = 0;
    private Integer partialOrderCount = 0;
    private Integer failedOrderCount = 0;
    private List<String> notes = new ArrayList<>();
}
