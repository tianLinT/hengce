package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class RealtimeQuoteVO {
    private Long securityId;
    private String symbol;
    private String securityName;
    private String securityType;
    private BigDecimal lastPrice;
    private BigDecimal prevClose;
    private BigDecimal openPrice;
    private BigDecimal highPrice;
    private BigDecimal lowPrice;
    @Schema(description = "交易所当日涨停价；数据源无法可靠提供时为空")
    private BigDecimal upperLimitPrice;
    @Schema(description = "交易所当日跌停价；数据源无法可靠提供时为空")
    private BigDecimal lowerLimitPrice;
    @Schema(description = "买一价；数据源无法可靠提供时为空")
    private BigDecimal bid1Price;
    @Schema(description = "买一量，单位：股/份；数据源无法可靠提供时为空")
    private Long bid1Volume;
    @Schema(description = "卖一价；数据源无法可靠提供时为空")
    private BigDecimal ask1Price;
    @Schema(description = "卖一量，单位：股/份；数据源无法可靠提供时为空")
    private Long ask1Volume;
    @Schema(description = "封单比：涨停取买一量/当日成交量，跌停取卖一量/当日成交量；无法计算时为空")
    private BigDecimal limitOrderRatio;
    private Long volume;
    private BigDecimal amount;
    @Schema(description = "小数形式，例如0.01表示1%")
    private BigDecimal changePct;
    private BigDecimal changeAmount;
    private BigDecimal amplitude;
    @Schema(description = "换手率，百分数值，例如1.25表示1.25%")
    private BigDecimal turnoverRate;
    @Schema(description = "总市值，单位：元；ETF等不适用标的为空")
    private BigDecimal totalMarketValue;
    @Schema(description = "流通市值，单位：元；ETF等不适用标的为空")
    private BigDecimal floatMarketValue;
    @Schema(description = "滚动市盈率（TTM）；ETF等不适用标的为空")
    private BigDecimal peTtm;
    private String session;
    private Long sourceTimestamp;
    private LocalDateTime quoteTime;
    private BigDecimal ma26;
    private BigDecimal ma60;
    private String trendStatus;
    private Boolean delayedFlag;
}
