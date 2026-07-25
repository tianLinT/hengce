package net.lab1024.sa.admin.module.business.quant.analysis.domain.form;

import lombok.Data;
import org.hibernate.validator.constraints.Length;

import java.time.LocalDate;

@Data
public class MarketAnalysisQueryForm {

    private LocalDate tradeDate;

    @Length(max = 30, message = "主题关键词最多30个字符")
    private String keyword;
}
