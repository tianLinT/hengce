package net.lab1024.sa.admin.module.business.quant.validation.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_live_validation_account")
public class QuantLiveValidationAccountEntity {
    @TableId(type = IdType.AUTO)
    private Long validationAccountId;
    private Long employeeId;
    private Long paperAccountId;
    private String accountName;
    private String brokerAlias;
    private BigDecimal initialCapital;
    private Integer capitalStagePct;
    private LocalDate stageStartDate;
    private String accountStatus;
    private String note;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
