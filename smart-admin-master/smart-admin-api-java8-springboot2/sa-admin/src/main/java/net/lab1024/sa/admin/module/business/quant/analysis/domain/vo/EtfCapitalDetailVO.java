package net.lab1024.sa.admin.module.business.quant.analysis.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 单只 ETF 的资金趋势、估算申赎和机构披露详情。 */
@Data
public class EtfCapitalDetailVO {

    private EtfCapitalOverviewVO.EtfVO summary;
    private String priceBasis;
    private String turnoverBasis;
    private String sharesBasis;
    private List<SeriesPointVO> series = new ArrayList<>();
    private List<DisclosureVO> disclosures = new ArrayList<>();

    /** ETF 日度价格、份额和估算净申赎。 */
    @Data
    public static class SeriesPointVO {
        private String date;
        private BigDecimal closePrice;
        private BigDecimal turnoverYi;
        private BigDecimal totalUnitsYi;
        private BigDecimal deltaUnitsYi;
        private BigDecimal flowAmountYi;
    }

    /** 汇金、证金及关联主体定期报告披露。 */
    @Data
    public static class DisclosureVO {
        private String reportDate;
        private BigDecimal holdingRatioPct;
        private BigDecimal holdingValueYi;
        private BigDecimal totalSharesYi;
    }
}
