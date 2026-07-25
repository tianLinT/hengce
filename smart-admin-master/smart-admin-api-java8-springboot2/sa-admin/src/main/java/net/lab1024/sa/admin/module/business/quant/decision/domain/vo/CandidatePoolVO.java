package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class CandidatePoolVO {
    private LocalDate quoteDate;
    private LocalDateTime generatedTime;
    private Integer scannedCount;
    private Integer qualifiedCount;
    private Boolean fundFlowAvailable;
    private String scanScope;
    private String dataNote;
    private List<QuantCandidateVO> candidates = new ArrayList<>();
}
