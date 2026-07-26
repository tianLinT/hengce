package net.lab1024.sa.admin.module.business.quant.analysis.client;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexQuoteVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexTrendPointVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexTrendVO;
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
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class EastmoneyIndexClient {

    private static final String INDEX_QUOTE_URL = "https://push2.eastmoney.com/api/qt/ulist.np/get";
    private static final String TREND_URL = "https://push2his.eastmoney.com/api/qt/stock/trends2/get";
    private static final String HISTORY_URL = "https://push2his.eastmoney.com/api/qt/stock/kline/get";
    private static final ZoneId CHINA_ZONE = ZoneId.of("Asia/Shanghai");
    private static final List<IndexDefinition> MAJOR_INDICES = Arrays.asList(
            new IndexDefinition("000001.SH", "1.000001", "上证指数"),
            new IndexDefinition("399001.SZ", "0.399001", "深证成指"),
            new IndexDefinition("399006.SZ", "0.399006", "创业板指"),
            new IndexDefinition("000688.SH", "1.000688", "科创50"),
            new IndexDefinition("000300.SH", "1.000300", "沪深300"),
            new IndexDefinition("000016.SH", "1.000016", "上证50"),
            new IndexDefinition("000905.SH", "1.000905", "中证500"),
            new IndexDefinition("000852.SH", "1.000852", "中证1000"),
            new IndexDefinition("000010.SH", "1.000010", "上证180"),
            new IndexDefinition("399330.SZ", "0.399330", "深证100"),
            new IndexDefinition("399673.SZ", "0.399673", "创业板50"),
            new IndexDefinition("899050.BJ", "0.899050", "北证50")
    );

    @Resource
    private RestTemplate restTemplate;

    public List<IndexQuoteVO> getMajorIndexQuotes() {
        String secIds = String.join(",", MAJOR_INDICES.stream().map(IndexDefinition::getSecId).toArray(String[]::new));
        String url = UriComponentsBuilder.fromHttpUrl(INDEX_QUOTE_URL)
                .queryParam("fltt", 2).queryParam("invt", 2)
                .queryParam("fields", "f12,f14,f2,f3,f4,f5,f6,f7,f15,f16,f17,f18,f124")
                .queryParam("secids", secIds)
                .build().encode().toUriString();
        JSONArray rows = getDiff(url);
        Map<String, JSONObject> rowMap = new LinkedHashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            JSONObject item = rows.getJSONObject(i);
            rowMap.put(item.getString("f12"), item);
        }

        List<IndexQuoteVO> result = new ArrayList<>();
        for (IndexDefinition definition : MAJOR_INDICES) {
            JSONObject item = rowMap.get(definition.getSecurityCode());
            if (item == null) {
                continue;
            }
            IndexQuoteVO vo = new IndexQuoteVO();
            vo.setCode(definition.getCode());
            vo.setName(StringUtils.defaultIfBlank(item.getString("f14"), definition.getName()));
            vo.setLastPrice(decimal(item, "f2"));
            vo.setChangePct(decimal(item, "f3"));
            vo.setChangeAmount(decimal(item, "f4"));
            vo.setVolume(decimal(item, "f5"));
            vo.setAmount(decimal(item, "f6"));
            vo.setAmplitude(decimal(item, "f7"));
            vo.setHighPrice(decimal(item, "f15"));
            vo.setLowPrice(decimal(item, "f16"));
            vo.setOpenPrice(decimal(item, "f17"));
            vo.setPrevClose(decimal(item, "f18"));
            Long timestamp = item.getLong("f124");
            if (timestamp != null && timestamp > 0) {
                vo.setQuoteTime(LocalDateTime.ofInstant(Instant.ofEpochSecond(timestamp), CHINA_ZONE));
            }
            result.add(vo);
        }
        return result;
    }

    public IndexTrendVO getIndexTrend(String code, String period) {
        IndexDefinition definition = findIndex(code);
        if (definition == null) {
            throw new BusinessException("不支持的指数代码");
        }
        if ("intraday".equals(period) || "5d".equals(period)) {
            return getMinuteTrend(definition, period);
        }
        if ("day".equals(period) || "week".equals(period) || "month".equals(period)) {
            return getKlineTrend(definition, period);
        }
        throw new BusinessException("不支持的走势周期");
    }

    public IndexTrendVO getIndexDailyHistory(String code, int limit) {
        IndexDefinition definition = findIndex(code);
        if (definition == null) throw new BusinessException("不支持的指数代码");
        return getKlineTrend(definition, "day", Math.max(1, Math.min(limit, 2000)));
    }

    private IndexTrendVO getMinuteTrend(IndexDefinition definition, String period) {
        int days = "5d".equals(period) ? 5 : 1;
        String url = UriComponentsBuilder.fromHttpUrl(TREND_URL)
                .queryParam("secid", definition.getSecId()).queryParam("ndays", days).queryParam("iscr", 0)
                .queryParam("fields1", "f1,f2,f3,f4,f5,f6,f7,f8,f9,f10,f11,f12,f13")
                .queryParam("fields2", "f51,f52,f53,f54,f55,f56,f57,f58")
                .build().encode().toUriString();
        JSONObject data = getJson(url).getJSONObject("data");
        IndexTrendVO result = createTrend(definition, period);
        if (data == null) {
            return result;
        }
        result.setPrevClose(decimal(data, "preClose"));
        JSONArray trends = data.getJSONArray("trends");
        if (trends == null) {
            return result;
        }
        for (int i = 0; i < trends.size(); i++) {
            String[] values = trends.getString(i).split(",", -1);
            if (values.length < 8) {
                continue;
            }
            IndexTrendPointVO point = new IndexTrendPointVO();
            point.setTime(values[0]);
            point.setOpenPrice(parseDecimal(values[1]));
            point.setClosePrice(parseDecimal(values[2]));
            point.setHighPrice(parseDecimal(values[3]));
            point.setLowPrice(parseDecimal(values[4]));
            point.setVolume(parseDecimal(values[5]));
            point.setAmount(parseDecimal(values[6]));
            point.setAveragePrice(parseDecimal(values[7]));
            result.getPoints().add(point);
        }
        return result;
    }

    private IndexTrendVO getKlineTrend(IndexDefinition definition, String period) {
        int klt = "week".equals(period) ? 102 : "month".equals(period) ? 103 : 101;
        int limit = "month".equals(period) ? 120 : 180;
        return getKlineTrend(definition, period, limit);
    }

    private IndexTrendVO getKlineTrend(IndexDefinition definition, String period, int limit) {
        int klt = "week".equals(period) ? 102 : "month".equals(period) ? 103 : 101;
        String url = UriComponentsBuilder.fromHttpUrl(HISTORY_URL)
                .queryParam("secid", definition.getSecId()).queryParam("klt", klt).queryParam("fqt", 0)
                .queryParam("end", 20500101).queryParam("lmt", limit)
                .queryParam("fields1", "f1,f2,f3,f4,f5,f6")
                .queryParam("fields2", "f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61")
                .build().encode().toUriString();
        JSONObject data = getJson(url).getJSONObject("data");
        IndexTrendVO result = createTrend(definition, period);
        if (data == null) {
            return result;
        }
        result.setPrevClose(decimal(data, "preKPrice"));
        JSONArray klines = data.getJSONArray("klines");
        if (klines == null) {
            return result;
        }
        for (int i = 0; i < klines.size(); i++) {
            String[] values = klines.getString(i).split(",", -1);
            if (values.length < 7) {
                continue;
            }
            IndexTrendPointVO point = new IndexTrendPointVO();
            point.setTime(values[0]);
            point.setOpenPrice(parseDecimal(values[1]));
            point.setClosePrice(parseDecimal(values[2]));
            point.setHighPrice(parseDecimal(values[3]));
            point.setLowPrice(parseDecimal(values[4]));
            point.setVolume(parseDecimal(values[5]));
            point.setAmount(parseDecimal(values[6]));
            result.getPoints().add(point);
        }
        return result;
    }

    private IndexTrendVO createTrend(IndexDefinition definition, String period) {
        IndexTrendVO result = new IndexTrendVO();
        result.setCode(definition.getCode());
        result.setName(definition.getName());
        result.setPeriod(period);
        result.setSource("东方财富公开行情");
        result.setDataTime(LocalDateTime.now(CHINA_ZONE));
        return result;
    }

    private IndexDefinition findIndex(String code) {
        for (IndexDefinition definition : MAJOR_INDICES) {
            if (definition.getCode().equalsIgnoreCase(StringUtils.defaultString(code))) {
                return definition;
            }
        }
        return null;
    }

    private JSONArray getDiff(String url) {
        JSONObject data = getJson(url).getJSONObject("data");
        JSONArray diff = data == null ? null : data.getJSONArray("diff");
        return diff == null ? new JSONArray() : diff;
    }

    private JSONObject getJson(String url) {
        JSONObject root = JSONObject.parseObject(exchange(url));
        if (root == null || root.getIntValue("rc") != 0) {
            throw new BusinessException("指数行情数据源返回异常");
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
                throw new BusinessException("指数行情数据源返回空响应");
            }
            return response.getBody();
        } catch (RestClientException e) {
            log.error("指数行情数据源调用失败: {}", url, e);
            throw new BusinessException("指数行情数据源暂时不可用");
        }
    }

    private BigDecimal decimal(JSONObject item, String field) {
        Object value = item.get(field);
        return value == null || "-".equals(String.valueOf(value)) ? null : new BigDecimal(String.valueOf(value));
    }

    private BigDecimal parseDecimal(String value) {
        return StringUtils.isBlank(value) || "-".equals(value) ? null : new BigDecimal(value);
    }

    private static class IndexDefinition {
        private final String code;
        private final String secId;
        private final String name;

        private IndexDefinition(String code, String secId, String name) {
            this.code = code;
            this.secId = secId;
            this.name = name;
        }

        private String getCode() {
            return code;
        }

        private String getSecId() {
            return secId;
        }

        private String getName() {
            return name;
        }

        private String getSecurityCode() {
            return code.substring(0, code.indexOf('.'));
        }
    }
}
