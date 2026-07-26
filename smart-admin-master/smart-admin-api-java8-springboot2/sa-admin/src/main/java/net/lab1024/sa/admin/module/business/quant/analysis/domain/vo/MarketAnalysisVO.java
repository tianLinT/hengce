package net.lab1024.sa.admin.module.business.quant.analysis.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class MarketAnalysisVO {
    private String keyword;
    private String sectorType;
    private LocalDate tradeDate;
    private Boolean realtimeFlag;
    private LocalDateTime dataTime;
    private String marketSource;
    private String newsSource;
    private String dataNote;
    private List<String> matchedKeywords = new ArrayList<>();
    private List<String> industryOptions = new ArrayList<>();
    private List<String> conceptOptions = new ArrayList<>();
    private List<SectorHeatVO> hotSectors = new ArrayList<>();
    private List<SectorHeatVO> relatedSectors = new ArrayList<>();
    private List<ThemeSecurityVO> relatedSecurities = new ArrayList<>();
    private List<MarketEventVO> events = new ArrayList<>();
    private List<String> warnings = new ArrayList<>();
}
