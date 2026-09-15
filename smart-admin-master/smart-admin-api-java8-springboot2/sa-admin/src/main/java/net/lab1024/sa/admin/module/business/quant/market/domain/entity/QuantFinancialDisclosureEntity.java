package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_financial_disclosure")
public class QuantFinancialDisclosureEntity {
    @TableId(type = IdType.AUTO)
    private Long financialDisclosureId;
    private Long securityId;
    private LocalDate reportDate;
    private LocalDate disclosureDate;
    private String provider;
    private String source;
    private LocalDateTime sourceFetchedAt;
    private LocalDateTime updateTime;
}
