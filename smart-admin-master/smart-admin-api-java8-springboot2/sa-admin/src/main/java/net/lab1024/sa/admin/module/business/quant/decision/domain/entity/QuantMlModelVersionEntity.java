package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 离线训练后人工导入的机器学习挑战者模型版本。 */
@Data
@TableName("t_quant_ml_model_version")
public class QuantMlModelVersionEntity {
    @TableId(type = IdType.AUTO)
    private Long modelId;
    private String modelVersion;
    private String schemaVersion;
    private String algorithm;
    private String status;
    private Integer predictionHorizonDays;
    private String featureNamesJson;
    private String modelPayloadJson;
    private LocalDate trainingStartDate;
    private LocalDate trainingEndDate;
    private LocalDate validationStartDate;
    private LocalDate validationEndDate;
    private String validationSummaryJson;
    private String featureImportanceJson;
    private String calibrationJson;
    private String artifactSha256;
    private String artifactFileName;
    private Long createdBy;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private String remark;
}
