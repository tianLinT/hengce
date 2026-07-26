package net.lab1024.sa.admin.module.business.quant.analysis.domain.form;

import lombok.Data;
import org.hibernate.validator.constraints.Length;

import javax.validation.constraints.Pattern;
import java.time.LocalDate;

@Data
public class MarketAnalysisQueryForm {

    private LocalDate tradeDate;

    @Length(max = 30, message = "主题关键词最多30个字符")
    private String keyword;

    @Pattern(regexp = "ALL|INDUSTRY|CONCEPT", message = "板块范围只能是全部、行业或概念")
    private String sectorType = "ALL";
}
