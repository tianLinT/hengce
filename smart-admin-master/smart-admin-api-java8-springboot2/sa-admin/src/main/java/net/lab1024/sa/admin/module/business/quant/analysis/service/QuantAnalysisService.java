package net.lab1024.sa.admin.module.business.quant.analysis.service;

import net.lab1024.sa.admin.module.business.quant.analysis.client.MavenChoiceNewsClient;
import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyAnalysisClient;
import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyIndexClient;
import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyNewsClient;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.dto.HistoricalSnapshotDTO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.form.MarketAnalysisQueryForm;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexQuoteVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexTrendVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.MarketAnalysisVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.MarketEventVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.SectorHeatVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.ThemeSecurityVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 市场行情分析业务实现。
 *
 * <p>聚合主要指数、行业/概念热度、代表标的和财经事件，并在数据源不可用时返回明确降级信息。</p>
 */
@Service
public class QuantAnalysisService {

    private static final ZoneId CHINA_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Map<String, List<String>> THEME_KEYWORDS = new LinkedHashMap<>();

    static {
        THEME_KEYWORDS.put("科技芯片", Arrays.asList("科技", "芯片", "半导体", "集成电路", "算力", "人工智能", "AI"));
        THEME_KEYWORDS.put("人工智能", Arrays.asList("人工智能", "AI", "算力", "机器人", "大模型", "数据要素"));
        THEME_KEYWORDS.put("新能源", Arrays.asList("新能源", "光伏", "风电", "锂电", "储能", "充电桩"));
        THEME_KEYWORDS.put("医药生物", Arrays.asList("医药", "生物", "医疗", "创新药", "中药", "医疗器械"));
        THEME_KEYWORDS.put("金融", Arrays.asList("银行", "证券", "保险", "金融科技", "多元金融"));
        THEME_KEYWORDS.put("军工", Arrays.asList("军工", "国防", "航空", "航天", "船舶"));
        THEME_KEYWORDS.put("消费", Arrays.asList("消费", "食品饮料", "白酒", "家电", "零售", "旅游"));
    }

    @Resource
    private EastmoneyAnalysisClient analysisClient;

    @Resource
    private EastmoneyIndexClient indexClient;

    @Resource
    private EastmoneyNewsClient newsClient;

    @Resource
    private MavenChoiceNewsClient mavenChoiceNewsClient;

    public ResponseDTO<MarketAnalysisVO> analyze(MarketAnalysisQueryForm form) {
        LocalDate today = LocalDate.now(CHINA_ZONE);
        LocalDate tradeDate = form.getTradeDate() == null ? today : form.getTradeDate();
        if (tradeDate.isAfter(today)) {
            return ResponseDTO.userErrorParam("不能查询未来日期的行情与资讯");
        }
        String keyword = StringUtils.defaultIfBlank(form.getKeyword(), "全市场").trim();
        String sectorType = normalizeSectorType(form.getSectorType());
        List<String> tokens = resolveTokens(keyword);
        MarketAnalysisVO vo = new MarketAnalysisVO();
        vo.setKeyword(keyword);
        vo.setSectorType(sectorType);
        vo.setTradeDate(tradeDate);
        vo.setRealtimeFlag(today.equals(tradeDate));
        vo.setDataTime(LocalDateTime.now(CHINA_ZONE));
        vo.setMarketSource("东方财富行业/概念公开行情");
        vo.setNewsSource("东方财富公开资讯搜索");
        vo.setMatchedKeywords(tokens);
        vo.setDataNote(today.equals(tradeDate)
                ? "今日数据为最新行情快照，盘中数值会持续变化。"
                : "板块和代表标的使用所选日期的日线行情；热门榜仍表示当前市场热度。未开市日期可能没有行情。"
        );

        List<SectorHeatVO> sectors = Collections.emptyList();
        try {
            sectors = analysisClient.getAllSectors();
            sectors.sort(changeComparator());
            vo.setIndustryOptions(sectorNames(sectors, "行业"));
            vo.setConceptOptions(sectorNames(sectors, "概念"));
            List<SectorHeatVO> scopedSectors = sectors.stream()
                    .filter(item -> matchesSectorType(item, sectorType))
                    .collect(Collectors.toList());
            vo.setHotSectors(limit(scopedSectors, 12));
            List<SectorHeatVO> related = isWholeMarket(keyword)
                    ? limit(scopedSectors, "INDUSTRY".equals(sectorType) ? scopedSectors.size() : 200)
                    : scopedSectors.stream().filter(item -> matchScore(item.getSectorName(), tokens) > 0)
                    .sorted(Comparator.<SectorHeatVO>comparingInt(item -> matchScore(item.getSectorName(), tokens)).reversed()
                            .thenComparing(changeComparator()))
                    .limit(50).collect(Collectors.toList());
            if (!today.equals(tradeDate)) {
                if (isWholeMarket(keyword) && related.size() > 30) {
                    related = limit(related, 30);
                    vo.getWarnings().add("历史总览展示当前热度靠前的30个板块；可选择具体行业或概念查询其历史行情");
                }
                enrichHistoricalSectors(related, tradeDate, vo.getWarnings());
                related.sort(changeComparator());
            }
            vo.setRelatedSectors(related);
            vo.setRelatedSecurities(loadRelatedSecurities(related, tradeDate, today, vo.getWarnings()));
        } catch (Exception e) {
            vo.getWarnings().add("行业行情暂时不可用，请稍后重试");
        }

        List<MarketEventVO> events = Collections.emptyList();
        if (mavenChoiceNewsClient != null && mavenChoiceNewsClient.isEnabledAndConfigured() && !vo.getRelatedSecurities().isEmpty()) {
            try {
                List<String> codes = vo.getRelatedSecurities().stream()
                        .map(ThemeSecurityVO::getSymbol)
                        .filter(StringUtils::isNotBlank)
                        .collect(Collectors.toList());
                events = mavenChoiceNewsClient.searchNews(codes, tradeDate, 20);
                if (!events.isEmpty()) {
                    vo.setNewsSource("东方财富Choice量化资讯");
                }
            } catch (Exception e) {
                vo.getWarnings().add("Choice资讯暂时不可用，已自动切换公开资讯源");
            }
        }
        if (events.isEmpty()) {
            try {
                String newsKeyword = isWholeMarket(keyword) ? "A股" : keyword;
                events = newsClient == null
                        ? analysisClient.searchNews(newsKeyword, tradeDate, 20)
                        : newsClient.searchNews(newsKeyword, tradeDate, 20);
                vo.setNewsSource("东方财富公开资讯搜索");
            } catch (Exception e) {
                vo.getWarnings().add("热点资讯暂时不可用，请稍后重试");
            }
        }
        vo.setEvents(events);
        if (events.isEmpty()) {
            vo.getWarnings().add("所选日期未检索到与主题直接相关的公开资讯");
        }
        return ResponseDTO.ok(vo);
    }

    public ResponseDTO<List<IndexQuoteVO>> getIndexQuotes() {
        return ResponseDTO.ok(indexClient.getMajorIndexQuotes());
    }

    public ResponseDTO<IndexTrendVO> getIndexTrend(String code, String period) {
        return ResponseDTO.ok(indexClient.getIndexTrend(code, StringUtils.defaultIfBlank(period, "intraday")));
    }

    private List<ThemeSecurityVO> loadRelatedSecurities(List<SectorHeatVO> sectors, LocalDate tradeDate,
                                                         LocalDate today, List<String> warnings) {
        Map<String, ThemeSecurityVO> securityMap = new LinkedHashMap<>();
        for (SectorHeatVO sector : sectors.stream().limit(3).collect(Collectors.toList())) {
            try {
                for (ThemeSecurityVO security : analysisClient.getSectorSecurities(sector.getSectorCode(), sector.getSectorName(), 15)) {
                    ThemeSecurityVO existing = securityMap.get(security.getCode());
                    if (existing == null) {
                        securityMap.put(security.getCode(), security);
                    } else if (!existing.getSectorNames().contains(sector.getSectorName())) {
                        existing.setSectorNames(existing.getSectorNames() + " / " + sector.getSectorName());
                    }
                }
            } catch (Exception e) {
                warnings.add("板块“" + sector.getSectorName() + "”的成分股暂时无法获取");
            }
        }
        List<ThemeSecurityVO> result = new ArrayList<>(securityMap.values());
        result.sort(securityChangeComparator());
        result = limit(result, 15);
        if (!today.equals(tradeDate)) {
            for (ThemeSecurityVO security : result) {
                try {
                    String marketCode = "SH".equals(security.getMarket()) ? "1" : "BJ".equals(security.getMarket()) ? "2" : "0";
                    HistoricalSnapshotDTO history = analysisClient.getHistoricalSnapshot(marketCode + "." + security.getCode(), tradeDate);
                    if (history == null) {
                        clearSecurityQuote(security, tradeDate);
                        continue;
                    }
                    security.setQuoteDate(history.getTradeDate());
                    security.setLastPrice(history.getClosePrice());
                    security.setChangePct(history.getChangePct());
                    security.setOpenPrice(history.getOpenPrice());
                    security.setHighPrice(history.getHighPrice());
                    security.setLowPrice(history.getLowPrice());
                    security.setAmount(history.getAmount());
                    security.setTurnoverRate(history.getTurnoverRate());
                } catch (Exception e) {
                    clearSecurityQuote(security, tradeDate);
                }
            }
            result.sort(securityChangeComparator());
        }
        return result;
    }

    private void enrichHistoricalSectors(List<SectorHeatVO> sectors, LocalDate tradeDate, List<String> warnings) {
        int availableCount = 0;
        for (SectorHeatVO sector : sectors) {
            try {
                HistoricalSnapshotDTO history = analysisClient.getHistoricalSnapshot("90." + sector.getSectorCode(), tradeDate);
                sector.setQuoteDate(tradeDate);
                sector.setRiseCount(null);
                sector.setFallCount(null);
                sector.setFlatCount(null);
                sector.setMainNetInflow(null);
                if (history == null) {
                    sector.setLatestPoint(null);
                    sector.setChangePct(null);
                    sector.setChangeAmount(null);
                    sector.setAmount(null);
                    continue;
                }
                sector.setLatestPoint(history.getClosePrice());
                sector.setChangePct(history.getChangePct());
                sector.setChangeAmount(history.getChangeAmount());
                sector.setAmount(history.getAmount());
                availableCount++;
            } catch (Exception e) {
                sector.setChangePct(null);
            }
        }
        if (!sectors.isEmpty() && availableCount == 0) {
            warnings.add("所选日期可能不是交易日，未取得主题板块日行情");
        }
    }

    private void clearSecurityQuote(ThemeSecurityVO security, LocalDate tradeDate) {
        security.setQuoteDate(tradeDate);
        security.setLastPrice(null);
        security.setChangePct(null);
        security.setOpenPrice(null);
        security.setHighPrice(null);
        security.setLowPrice(null);
        security.setAmount(null);
        security.setTurnoverRate(null);
        security.setPeRatio(null);
    }

    private List<String> resolveTokens(String keyword) {
        if (isWholeMarket(keyword)) {
            return Collections.singletonList("A股");
        }
        Set<String> tokens = new LinkedHashSet<>();
        for (Map.Entry<String, List<String>> entry : THEME_KEYWORDS.entrySet()) {
            if (keyword.contains(entry.getKey()) || entry.getKey().contains(keyword)) {
                tokens.addAll(entry.getValue());
            }
        }
        tokens.add(keyword);
        return new ArrayList<>(tokens);
    }

    private String normalizeSectorType(String sectorType) {
        String value = StringUtils.defaultIfBlank(sectorType, "ALL").trim().toUpperCase();
        return "INDUSTRY".equals(value) || "CONCEPT".equals(value) ? value : "ALL";
    }

    private boolean matchesSectorType(SectorHeatVO sector, String sectorType) {
        if ("INDUSTRY".equals(sectorType)) {
            return "行业".equals(sector.getSectorType());
        }
        if ("CONCEPT".equals(sectorType)) {
            return "概念".equals(sector.getSectorType());
        }
        return true;
    }

    private List<String> sectorNames(List<SectorHeatVO> sectors, String sectorType) {
        return sectors.stream()
                .filter(item -> sectorType.equals(item.getSectorType()))
                .map(SectorHeatVO::getSectorName)
                .filter(StringUtils::isNotBlank)
                .distinct()
                .sorted()
                .collect(Collectors.toList());
    }

    private boolean isWholeMarket(String keyword) {
        return "全市场".equals(keyword) || "全部行业".equals(keyword) || "全部概念".equals(keyword);
    }

    private int matchScore(String sectorName, List<String> tokens) {
        if (StringUtils.isBlank(sectorName)) {
            return 0;
        }
        int score = 0;
        for (String token : tokens) {
            if (StringUtils.isNotBlank(token) && sectorName.toUpperCase().contains(token.toUpperCase())) {
                score += token.length() + 1;
            }
        }
        return score;
    }

    private Comparator<SectorHeatVO> changeComparator() {
        return Comparator.comparing(SectorHeatVO::getChangePct, Comparator.nullsLast(Comparator.reverseOrder()));
    }

    private Comparator<ThemeSecurityVO> securityChangeComparator() {
        return Comparator.comparing(ThemeSecurityVO::getChangePct, Comparator.nullsLast(Comparator.reverseOrder()));
    }

    private <T> List<T> limit(List<T> source, int count) {
        return new ArrayList<>(source.subList(0, Math.min(source.size(), count)));
    }
}
