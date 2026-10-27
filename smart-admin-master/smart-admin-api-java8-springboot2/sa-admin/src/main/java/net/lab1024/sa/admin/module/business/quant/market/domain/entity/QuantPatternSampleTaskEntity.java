package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 行业均衡形态验证样本任务。 */
@Data
@TableName("t_quant_pattern_sample_task")
public class QuantPatternSampleTaskEntity {
    @TableId(type = IdType.AUTO)
    private Long taskId;
    private Long employeeId;
    private LocalDate sampleDate;
    private String ruleVersion;
    private Long randomSeed;
    private Integer targetCount;
    private Integer totalCount;
    private Integer processedCount;
    private Integer successCount;
    private Integer failedCount;
    private Integer skippedCount;
    private String taskStatus;
    private String currentSymbol;
    private String message;
    private String lastError;
    private String configJson;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
