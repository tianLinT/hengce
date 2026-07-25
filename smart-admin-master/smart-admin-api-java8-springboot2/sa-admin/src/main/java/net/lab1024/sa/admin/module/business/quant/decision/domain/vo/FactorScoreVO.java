package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class FactorScoreVO {
    private String factorCode;
    private String factorName;
    private Integer score;
    private Integer maxScore;
    private String status;
    private String description;
    private BigDecimal value;
}
