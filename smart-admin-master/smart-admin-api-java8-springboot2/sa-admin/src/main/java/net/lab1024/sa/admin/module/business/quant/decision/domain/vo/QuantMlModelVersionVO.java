package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class QuantMlModelVersionVO {
    private Long modelId;
    private String modelVersion;
    private String schemaVersion;
    private String algorithm;
    private String status;
    private Integer predictionHorizonDays;
    private List<String> featureNames = new ArrayList<>();
    private LocalDate trainingStartDate;
    private LocalDate trainingEndDate;
    private LocalDate validationStartDate;
    private LocalDate validationEndDate;
    private String validationSummaryJson;
    private String featureImportanceJson;
    private String artifactSha256;
    private String artifactFileName;
    private Long createdBy;
    private LocalDateTime createTime;
    private String remark;
}
