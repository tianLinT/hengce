package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 东方财富概念板块成分的可追溯快照。 */
@Data
@TableName("t_quant_security_concept")
public class QuantSecurityConceptEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long securityId;
    private String symbol;
    private String conceptCode;
    private String conceptName;
    private String conceptType;
    private String source;
    private LocalDate snapshotDate;
    private Boolean effectiveFlag;
    private LocalDateTime fetchedAt;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
