package net.lab1024.sa.admin.module.business.quant.analysis.client;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.dto.HistoricalSnapshotDTO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.MarketEventVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.SectorHeatVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.ThemeSecurityVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowKlineDTO;
import net.lab1024.sa.admin.module.business.quant.market.client.AkshareSecurityDataClient;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Slf4j
@Service
public class EastmoneyAnalysisClient {

    private static final String QUOTE_URL = "https://push2.eastmoney.com/api/qt/clist/get";
    private static final String HISTORY_URL = "https://push2his.eastmoney.com/api/qt/stock/kline/get";
    private static final String NEWS_URL = "https://search-api-web.eastmoney.com/search/jsonp";
    private static final DateTimeFormatter DATE_PARAM_FORMATTER = DateTimeFormatter.BASIC_ISO_DATE;
    private static final DateTimeFormatter NEWS_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Resource
    private RestTemplate restTemplate;

    @Resource
    private AkshareSecurityDataClient akshareSecurityDataClient;

    public List<SectorHeatVO> getAllSectors() {
        List<SectorHeatVO> result = new ArrayList<>();
        result.addAll(getSectors("m:90+t:2", "行业"));
        result.addAll(getSectors("m:90+t:3", "概念"));
        return result;
    }

    public List<ThemeSecurityVO> getSectorSecurities(String sectorCode, String sectorName, int count) {
        try {
            List<ThemeSecurityVO> result = getEastmoneySectorSecurities(sectorCode, sectorName, count);
            if (!result.isEmpty()) return result;
            throw new BusinessException("东方财富未返回概念成分");
        } catch (RuntimeException exception) {
            if (!akshareSecurityDataClient.isConfigured()) throw exception;
            log.warn("东方财富概念成分不可用，降级AKShare：{}({}) {}", sectorName, sectorCode, exception.getMessage());
            return akshareSecurityDataClient.getConceptSecurities(sectorCode, sectorName, count);
        }
    }

    private List<ThemeSecurityVO> getEastmoneySectorSecurities(String sectorCode, String sectorName, int count) {
        String url = UriComponentsBuilder.fromHttpUrl(QUOTE_URL)
                .queryParam("pn", 1).queryParam("pz", count).queryParam("po", 1)
                .queryParam("np", 1).queryParam("fltt", 2).queryParam("invt", 2)
                .queryParam("fid", "f3").queryParam("fs", "b:" + sectorCode + "+f:!50")
                .queryParam("fields", "f12,f13,f14,f2,f3,f4,f5,f6,f8,f9,f15,f16,f17,f18")
                .build().encode().toUriString();
        JSONArray rows = getDiff(url);
        List<ThemeSecurityVO> result = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            JSONObject item = rows.getJSONObject(i);
            ThemeSecurityVO vo = new ThemeSecurityVO();
            vo.setCode(item.getString("f12"));
            vo.setSecurityName(item.getString("f14"));
            Integer marketCode = item.getInteger("f13");
            vo.setMarket(resolveMarket(marketCode));
            vo.setSymbol(vo.getCode() + "." + vo.getMarket());
            vo.setSectorNames(sectorName);
            vo.setQuoteDate(LocalDate.now());
            vo.setLastPrice(decimal(item, "f2"));
            vo.setChangePct(decimal(item, "f3"));
            vo.setAmount(decimal(item, "f6"));
            vo.setTurnoverRate(decimal(item, "f8"));
            vo.setPeRatio(decimal(item, "f9"));
            vo.setHighPrice(decimal(item, "f15"));
            vo.setLowPrice(decimal(item, "f16"));
            vo.setOpenPrice(decimal(item, "f17"));
            vo.setPrevClose(decimal(item, "f18"));
            result.add(vo);
        }
        return result;
    }

    /** 只返回概念板块目录，供后台成分快照任务使用。 */
    public List<SectorHeatVO> getConceptSectors() {
        // AKShare 的概念目录接口一次返回完整目录（当前约 500 个），优先使用它，
        // 避免东方财富分页接口在第二页被限流时只拿到前 100 个概念。
        if (akshareSecurityDataClient.isConfigured()) {
            try {
                List<SectorHeatVO> akshareResult = akshareSecurityDataClient.getConceptSectors();
                if (akshareResult != null && !akshareResult.isEmpty()) {
                    return akshareResult;
                }
            } catch (RuntimeException exception) {
                log.warn("AKShare概念目录不可用，降级东方财富：{}", exception.getMessage());
            }
        }
        try {
            List<SectorHeatVO> result = getSectors("m:90+t:3", "概念");
            if (!result.isEmpty()) return result;
            throw new BusinessException("东方财富未返回概念板块目录");
        } catch (RuntimeException exception) {
            throw exception;
        }
    }

    public HistoricalSnapshotDTO getHistoricalSnapshot(String secId, LocalDate tradeDate) {
        String date = tradeDate.format(DATE_PARAM_FORMATTER);
        String url = UriComponentsBuilder.fromHttpUrl(HISTORY_URL)
                .queryParam("secid", secId).queryParam("klt", 101).queryParam("fqt", 1)
                .queryParam("beg", date).queryParam("end", date)
                .queryParam("fields1", "f1,f2,f3,f4,f5,f6")
                .queryParam("fields2", "f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61")
                .build().encode().toUriString();
        JSONObject root = getJson(url);
        JSONObject data = root.getJSONObject("data");
        JSONArray klines = data == null ? null : data.getJSONArray("klines");
        if (klines == null || klines.isEmpty()) {
            return null;
        }
        String[] values = klines.getString(0).split(",", -1);
        if (values.length < 11) {
            return null;
        }
        HistoricalSnapshotDTO dto = new HistoricalSnapshotDTO();
        dto.setTradeDate(LocalDate.parse(values[0]));
        dto.setOpenPrice(parseDecimal(values[1]));
        dto.setClosePrice(parseDecimal(values[2]));
        dto.setHighPrice(parseDecimal(values[3]));
        dto.setLowPrice(parseDecimal(values[4]));
        dto.setAmount(parseDecimal(values[6]));
        dto.setChangePct(parseDecimal(values[8]));
        dto.setChangeAmount(parseDecimal(values[9]));
        dto.setTurnoverRate(parseDecimal(values[10]));
        return dto;
    }

    /** 拉取行业/概念板块自身的历史日K，板块 secid 使用 90.板块代码。 */
    public List<TickFlowKlineDTO> getSectorKlines(String sectorCode, int count) {
        try {
            List<TickFlowKlineDTO> result = getEastmoneySectorKlines(sectorCode, count);
            if (!result.isEmpty()) return result;
            throw new BusinessException("东方财富未返回板块日K");
        } catch (RuntimeException exception) {
            if (!akshareSecurityDataClient.isConfigured()) throw exception;
            log.warn("东方财富板块日K不可用，降级AKShare：{}", exception.getMessage());
            return akshareSecurityDataClient.getConceptKlines(sectorCode, count);
        }
    }

    private List<TickFlowKlineDTO> getEastmoneySectorKlines(String sectorCode, int count) {
        String url = UriComponentsBuilder.fromHttpUrl(HISTORY_URL)
                .queryParam("secid", "90." + sectorCode)
                .queryParam("klt", 101).queryParam("fqt", 0)
                .queryParam("beg", "19900101").queryParam("end", "20500101")
                .queryParam("lmt", Math.min(Math.max(count, 60), 1500))
                .queryParam("fields1", "f1,f2,f3,f4,f5,f6")
                .queryParam("fields2", "f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61")
                .build().encode().toUriString();
        JSONObject root = getJson(url);
        JSONObject data = root.getJSONObject("data");
        JSONArray klines = data == null ? null : data.getJSONArray("klines");
        if (klines == null || klines.isEmpty()) return Collections.emptyList();
        List<TickFlowKlineDTO> result = new ArrayList<>();
        for (int i = 0; i < klines.size(); i++) {
            String[] values = klines.getString(i).split(",", -1);
            if (values.length < 11) continue;
            try {
                TickFlowKlineDTO dto = new TickFlowKlineDTO();
                dto.setTradeDate(LocalDate.parse(values[0]));
                dto.setOpenPrice(parseDecimal(values[1]));
                dto.setClosePrice(parseDecimal(values[2]));
                dto.setHighPrice(parseDecimal(values[3]));
                dto.setLowPrice(parseDecimal(values[4]));
                dto.setVolume(parseLong(values[5]));
                dto.setAmount(parseDecimal(values[6]));
                BigDecimal changeAmount = parseDecimal(values[9]);
                BigDecimal close = dto.getClosePrice();
                dto.setPrevClose(close != null && changeAmount != null ? close.subtract(changeAmount) : null);
                result.add(dto);
            } catch (RuntimeException ignored) {
                log.debug("忽略无法解析的板块日K：{}", klines.getString(i));
            }
        }
        return result;
    }

    public List<MarketEventVO> searchNews(String keyword, LocalDate tradeDate, int limit) {
        List<MarketEventVO> result = new ArrayList<>();
        for (int page = 1; page <= 6 && result.size() < limit; page++) {
            JSONObject articleParam = new JSONObject();
            articleParam.put("searchScope", "default");
            articleParam.put("sort", "default");
            articleParam.put("pageIndex", page);
            articleParam.put("pageSize", 20);
            articleParam.put("preTag", "");
            articleParam.put("postTag", "");
            JSONObject typeParam = new JSONObject();
            typeParam.put("cmsArticleWebOld", articleParam);
            JSONObject param = new JSONObject();
            param.put("uid", "");
            param.put("keyword", StringUtils.defaultIfBlank(keyword, "A股"));
            param.put("type", Collections.singletonList("cmsArticleWebOld"));
            param.put("client", "web");
            param.put("clientType", "web");
            param.put("clientVersion", "curr");
            param.put("param", typeParam);
            String url = UriComponentsBuilder.fromHttpUrl(NEWS_URL)
                    .queryParam("cb", "callback")
                    .queryParam("param", param.toJSONString())
                    .build().encode().toUriString();
            String body = exchange(url);
            int start = body.indexOf('(');
            int end = body.lastIndexOf(')');
            if (start < 0 || end <= start) {
                break;
            }
            JSONObject root = JSONObject.parseObject(body.substring(start + 1, end));
            JSONObject data = root.getJSONObject("result");
            JSONArray rows = data == null ? null : data.getJSONArray("cmsArticleWebOld");
            if (rows == null || rows.isEmpty()) {
                break;
            }
            for (int i = 0; i < rows.size() && result.size() < limit; i++) {
                JSONObject item = rows.getJSONObject(i);
                LocalDateTime publishTime = parseNewsTime(item.getString("date"));
                if (publishTime == null || !tradeDate.equals(publishTime.toLocalDate())) {
                    continue;
                }
                MarketEventVO vo = new MarketEventVO();
                vo.setEventId(item.getString("code"));
                vo.setTitle(stripHtml(item.getString("title")));
                vo.setSummary(StringUtils.abbreviate(stripHtml(item.getString("content")), 220));
                vo.setMediaName(item.getString("mediaName"));
                vo.setSourceUrl(toHttps(item.getString("url")));
                vo.setPublishTime(publishTime);
                result.add(vo);
            }
        }
        return result;
    }

    private List<SectorHeatVO> getSectors(String filter, String type) {
        List<SectorHeatVO> result = new ArrayList<>();
        // 东方财富该接口单页最多返回100条，pz=500只影响total，不会把全部目录放在一页。
        // 分页取完后，PCB(BK0877)、存储芯片(BK1137)等靠后板块才会进入独立标的目录。
        for (int page = 1; page <= 20; page++) {
            String url = UriComponentsBuilder.fromHttpUrl(QUOTE_URL)
                    .queryParam("pn", page).queryParam("pz", 100).queryParam("po", 1)
                    .queryParam("np", 1).queryParam("fltt", 2).queryParam("invt", 2)
                    .queryParam("fid", "f3").queryParam("fs", filter)
                    .queryParam("fields", "f12,f14,f2,f3,f4,f6,f62,f104,f105,f106")
                    .build().encode().toUriString();
            JSONObject root = getJson(url);
            JSONObject data = root.getJSONObject("data");
            JSONArray rows = data == null ? null : data.getJSONArray("diff");
            if (rows == null || rows.isEmpty()) break;
            for (int i = 0; i < rows.size(); i++) {
                JSONObject item = rows.getJSONObject(i);
                SectorHeatVO vo = new SectorHeatVO();
                vo.setSectorCode(item.getString("f12"));
                vo.setSectorName(item.getString("f14"));
                vo.setSectorType(type);
                vo.setQuoteDate(LocalDate.now());
                vo.setLatestPoint(decimal(item, "f2"));
                vo.setChangePct(decimal(item, "f3"));
                vo.setChangeAmount(decimal(item, "f4"));
                vo.setAmount(decimal(item, "f6"));
                vo.setMainNetInflow(decimal(item, "f62"));
                vo.setRiseCount(item.getInteger("f104"));
                vo.setFallCount(item.getInteger("f105"));
                vo.setFlatCount(item.getInteger("f106"));
                result.add(vo);
            }
            int total = data.getIntValue("total");
            if (total <= result.size() || rows.size() < 100) break;
        }
        return result;
    }

    private JSONArray getDiff(String url) {
        JSONObject root = getJson(url);
        JSONObject data = root.getJSONObject("data");
        JSONArray diff = data == null ? null : data.getJSONArray("diff");
        return diff == null ? new JSONArray() : diff;
    }

    private JSONObject getJson(String url) {
        JSONObject root = JSONObject.parseObject(exchange(url));
        if (root == null || root.getIntValue("rc") != 0) {
            throw new BusinessException("行业行情数据源返回异常");
        }
        return root;
    }

    private String exchange(String url) {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        headers.set(HttpHeaders.USER_AGENT, "Mozilla/5.0 HengceQuant/1.0");
        RuntimeException lastException = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
                if (StringUtils.isBlank(response.getBody())) {
                    throw new BusinessException("行业资讯数据源返回空响应");
                }
                return response.getBody();
            } catch (RestClientException exception) {
                lastException = exception;
                if (attempt < 2) {
                    try {
                        Thread.sleep(250L * (attempt + 1));
                    } catch (InterruptedException interruptedException) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }
        log.error("行业资讯数据源调用失败（已重试{}次）：{}", 3, url, lastException);
        throw new BusinessException("行业资讯数据源暂时不可用");
    }

    private BigDecimal decimal(JSONObject item, String field) {
        Object value = item.get(field);
        return value == null || "-".equals(String.valueOf(value)) ? null : new BigDecimal(String.valueOf(value));
    }

    private BigDecimal parseDecimal(String value) {
        return StringUtils.isBlank(value) || "-".equals(value) ? null : new BigDecimal(value);
    }

    private Long parseLong(String value) {
        return StringUtils.isBlank(value) || "-".equals(value) ? null : Long.valueOf(value.split("\\.", 2)[0]);
    }

    private LocalDateTime parseNewsTime(String value) {
        try {
            return LocalDateTime.parse(value, NEWS_TIME_FORMATTER);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private String stripHtml(String value) {
        return StringUtils.defaultString(value).replaceAll("<[^>]+>", "").replace("&nbsp;", " ").trim();
    }

    private String toHttps(String value) {
        return StringUtils.defaultString(value).replaceFirst("^http://", "https://");
    }

    private String resolveMarket(Integer marketCode) {
        // 东方财富 f13: 0=深市，1=沪市，2=北交所。
        if (Integer.valueOf(1).equals(marketCode)) {
            return "SH";
        }
        if (Integer.valueOf(2).equals(marketCode)) {
            return "BJ";
        }
        return "SZ";
    }
}
