package net.lab1024.sa.admin.module.business.quant.intraday.domain.vo;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 盘中分钟特征及其可解释评分。 */
@Data
public class QuantIntradayFeatureVO {
    private boolean sufficient;
    private String qualityStatus;
    private LocalDateTime lastBarTime;
    private Integer barCount;
    private BigDecimal currentPrice;
    private BigDecimal vwap;
    private boolean vwapReady;
    private BigDecimal ema5;
    private BigDecimal ema10;
    /** 只读技术证据，不参与当前盘中评分。 */
    private BigDecimal macd;
    private BigDecimal macdSignal;
    private BigDecimal macdHistogram;
    private BigDecimal kdjK;
    private BigDecimal kdjD;
    private BigDecimal kdjJ;
    private BigDecimal bollingerUpper;
    private BigDecimal bollingerMiddle;
    private BigDecimal bollingerLower;
    private BigDecimal momentum3Pct;
    private BigDecimal momentum6Pct;
    private BigDecimal volumeRatio;
    private BigDecimal priceToVwapPct;
    private BigDecimal openingRangeHigh;
    private BigDecimal openingRangeLow;
    private Integer consecutiveAboveVwap;
    private Integer consecutiveBelowVwap;
    private String benchmarkSymbol;
    private String benchmarkName;
    private BigDecimal benchmarkReturnPct;
    private BigDecimal relativeStrengthPct;
    private boolean bullishTrend;
    private boolean bearishTrend;
    private Integer score;
    private List<Factor> factors = new ArrayList<>();
    private List<String> warnings = new ArrayList<>();

    @Data
    public static class Factor {
        private String code;
        private String name;
        private Integer score;
        private Integer maxScore;
        private String status;
        private String description;

        public Factor(String code, String name, Integer score, Integer maxScore, String status, String description) {
            this.code = code;
            this.name = name;
            this.score = score;
            this.maxScore = maxScore;
            this.status = status;
            this.description = description;
        }
    }
}

