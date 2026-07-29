package net.lab1024.sa.admin.module.business.quant.analysis.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** ETF 资金与机构持仓分组概览。 */
@Data
public class EtfCapitalOverviewVO {

    private String dataSource;
    private String dataNote;
    private String dataTime;
    private String selectedGroup;
    private List<GroupVO> groups = new ArrayList<>();
    private List<EtfVO> etfs = new ArrayList<>();

    /** ETF 分类选项。 */
    @Data
    public static class GroupVO {
        private String groupName;
        private Integer etfCount;
        private Integer availableCount;
    }

    /** 单只 ETF 的资金与披露摘要。 */
    @Data
    public static class EtfVO {
        private String code;
        private String name;
        private String exchange;
        private String displayGroup;
        private String manager;
        private Boolean dashboardEligible;
        private String latestReportDate;
        private BigDecimal holdingRatioPct;
        private BigDecimal holdingValueYi;
        private Integer holdingRank;
        private String latestDate;
        private BigDecimal latestPrice;
        private BigDecimal latestUnitsYi;
        private BigDecimal dailyFlowAmountYi;
        private BigDecimal flow5dYi;
        private BigDecimal flow20dYi;
        private BigDecimal flow5dPercentile;
        private BigDecimal flow20dPercentile;
        private Integer capitalTemperature;
        private String temperatureLabel;
        private String flowSignal;
        private String divergenceSignal;
        private String dataNote;
    }
}
