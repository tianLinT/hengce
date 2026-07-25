package net.lab1024.sa.admin.module.business.quant.analysis.client;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.dto.HistoricalSnapshotDTO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.MarketEventVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.SectorHeatVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.ThemeSecurityVO;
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

    public List<SectorHeatVO> getAllSectors() {
        List<SectorHeatVO> result = new ArrayList<>();
        result.addAll(getSectors("m:90+t:2", "行业"));
        result.addAll(getSectors("m:90+t:3", "概念"));
        return result;
    }

    public List<ThemeSecurityVO> getSectorSecurities(String sectorCode, String sectorName, int count) {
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
        String url = UriComponentsBuilder.fromHttpUrl(QUOTE_URL)
                .queryParam("pn", 1).queryParam("pz", 500).queryParam("po", 1)
                .queryParam("np", 1).queryParam("fltt", 2).queryParam("invt", 2)
                .queryParam("fid", "f3").queryParam("fs", filter)
                .queryParam("fields", "f12,f14,f2,f3,f4,f6,f62,f104,f105,f106")
                .build().encode().toUriString();
        JSONArray rows = getDiff(url);
        List<SectorHeatVO> result = new ArrayList<>();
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
        try {
            ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
            if (StringUtils.isBlank(response.getBody())) {
                throw new BusinessException("行业资讯数据源返回空响应");
            }
            return response.getBody();
        } catch (RestClientException e) {
            log.error("行业资讯数据源调用失败: {}", url, e);
            throw new BusinessException("行业资讯数据源暂时不可用");
        }
    }

    private BigDecimal decimal(JSONObject item, String field) {
        Object value = item.get(field);
        return value == null || "-".equals(String.valueOf(value)) ? null : new BigDecimal(String.valueOf(value));
    }

    private BigDecimal parseDecimal(String value) {
        return StringUtils.isBlank(value) || "-".equals(value) ? null : new BigDecimal(value);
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
        if (Integer.valueOf(1).equals(marketCode)) {
            return "SH";
        }
        if (Integer.valueOf(2).equals(marketCode)) {
            return "BJ";
        }
        return "SZ";
    }
}
