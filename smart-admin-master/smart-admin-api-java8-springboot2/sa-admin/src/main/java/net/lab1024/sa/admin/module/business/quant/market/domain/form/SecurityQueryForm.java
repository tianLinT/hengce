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
    @Schema(description = "所属行业，支持精确筛选")
    private String industryName;
    @Length(max = 100, message = "概念搜索词最多100个字符")
    @Schema(description = "相关概念，支持模糊筛选；多个概念以逗号分隔")
    private String conceptKeyword;
    @Schema(description = "风格标签：MAIN_BOARD/CHINEXT/STAR/BSE/ETF/CONVERTIBLE_BOND/OTHER")
    private String styleTag;
    @Schema(description = "COMPLETE/INSUFFICIENT_HISTORY/MISSING_LATEST/MIDDLE_GAP/PRICE_ANOMALY/SYNC_FAILED/UNCHECKED")
    private String qualityStatus;
    @Schema(description = "是否包含停牌、退市等当前不可交易标的；默认false")
    private Boolean includeInactive;
}
