package net.lab1024.sa.admin.module.business.quant.market.domain.form;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import net.lab1024.sa.base.common.domain.PageParam;
import org.hibernate.validator.constraints.Length;

@Data
public class SecurityQueryForm extends PageParam {
    @Length(max = 50, message = "搜索词最多50个字符")
    private String searchWord;
    @Schema(description = "STOCK/ETF/INDEX/FUND/OTHER")
    private String securityType;
    @Schema(description = "SH/SZ/BJ")
    private String market;
    @Schema(description = "COMPLETE/INSUFFICIENT_HISTORY/MISSING_LATEST/MIDDLE_GAP/PRICE_ANOMALY/SYNC_FAILED/UNCHECKED")
    private String qualityStatus;
}
