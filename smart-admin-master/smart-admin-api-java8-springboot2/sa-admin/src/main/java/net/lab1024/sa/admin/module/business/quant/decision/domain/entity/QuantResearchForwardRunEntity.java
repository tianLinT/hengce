package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_research_forward_run")
public class QuantResearchForwardRunEntity {
    @TableId(type = IdType.AUTO)
    private Long forwardRunId;
    private Long employeeId;
    private Long baselineValidationRunId;
    private String protocolVersion;
    private String baselineMethodVersion;
    private String securityType;
    private LocalDate baselineEndDate;
    private LocalDate observationEndDate;
    private Integer sampleSecurityCount;
    private Integer availableDateCount;
    private Integer retainedDateCount;
    private String checkpointStatus;
    private String conclusion;
    private String resultJson;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
