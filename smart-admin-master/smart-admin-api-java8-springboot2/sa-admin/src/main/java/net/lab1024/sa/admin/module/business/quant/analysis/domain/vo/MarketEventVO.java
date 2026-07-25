package net.lab1024.sa.admin.module.business.quant.analysis.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class MarketEventVO {
    private String eventId;
    private String title;
    private String summary;
    private String mediaName;
    private String sourceUrl;
    private LocalDateTime publishTime;
}
