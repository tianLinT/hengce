package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class QuantMarketCapHistoryDTO {
    private String provider;
    private String source;
    private String symbol;
    private String priceBasis;
    private Integer itemCount;
    private List<MarketCapItem> items = new ArrayList<>();

    @Data
    public static class MarketCapItem {
        private LocalDate tradeDate;
        private LocalDate shareEffectiveDate;
        private BigDecimal totalShares;
        private BigDecimal floatShares;
        private BigDecimal rawClosePrice;
        private BigDecimal totalMarketValue;
        private BigDecimal floatMarketValue;
        private String priceBasis;
        private Boolean reliableFlag;
        private String qualityMessage;
    }
}
