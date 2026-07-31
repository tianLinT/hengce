package net.lab1024.sa.admin.module.business.quant.analysis.client;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.MarketEventVO;
import net.lab1024.sa.admin.module.business.quant.market.config.AkshareMarketDataConfig;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * AKShare财经资讯客户端。
 *
 * <p>通过本地Python服务聚合个股资讯、东方财富财经快讯和财联社快讯，
 * Java端只负责请求、协议校验和领域对象转换。</p>
 */
@Slf4j
@Service
public class AkshareNewsClient {

    @Resource
    private AkshareMarketDataConfig config;

    private RestTemplate restTemplate;

    @PostConstruct
    public void init() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(1000, config.getConnectTimeoutMillis()));
        factory.setReadTimeout(Math.max(3000, config.getReadTimeoutMillis()));
        restTemplate = new RestTemplate(factory);
    }

    /**
     * 按交易日、主题词和关联标的查询公开资讯。
     *
     * @param keyword 页面选择的主题
     * @param matchedKeywords 主题扩展词，例如芯片、半导体、人工智能
     * @param symbols 关联股票代码，最多使用Python服务配置的数量
     * @param tradeDate 资讯发布日期
     * @param limit 最大返回条数
     */
    public List<MarketEventVO> searchNews(String keyword,
                                          List<String> matchedKeywords,
                                          List<String> symbols,
                                          LocalDate tradeDate,
                                          int limit) {
        ensureConfigured();
        String baseUrl = StringUtils.removeEnd(StringUtils.trimToEmpty(config.getBaseUrl()), "/");
        String keywordText = matchedKeywords == null ? "" : matchedKeywords.stream()
                .filter(StringUtils::isNotBlank)
                .distinct()
                .collect(Collectors.joining(","));
        String symbolText = symbols == null ? "" : symbols.stream()
                .filter(StringUtils::isNotBlank)
                .distinct()
                .collect(Collectors.joining(","));
        String url = UriComponentsBuilder.fromHttpUrl(baseUrl)
                .path("/api/news/search")
                .queryParam("keyword", StringUtils.defaultIfBlank(keyword, "A股"))
                .queryParam("keywords", keywordText)
                .queryParam("tradeDate", tradeDate)
                .queryParam("limit", Math.max(1, Math.min(100, limit)))
                .queryParam("symbols", symbolText)
                .build()
                .encode()
                .toUriString();

        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        headers.set(HttpHeaders.USER_AGENT, "HengCe-Quant-Java/1.0");
        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
            JSONObject root = JSON.parseObject(response.getBody());
            if (root == null || !"AKShare".equalsIgnoreCase(root.getString("provider"))) {
                throw new BusinessException("AKShare资讯服务返回格式异常");
            }
            return parseEvents(root.getJSONArray("items"));
        } catch (HttpStatusCodeException exception) {
            log.warn("AKShare资讯服务返回HTTP状态：{}", exception.getRawStatusCode());
            String detail = parseDetail(exception.getResponseBodyAsString());
            throw new BusinessException(StringUtils.defaultIfBlank(detail, "AKShare资讯服务请求失败"));
        } catch (RestClientException exception) {
            log.warn("无法连接AKShare资讯服务：{}", exception.getClass().getSimpleName());
            throw new BusinessException("无法连接本地AKShare服务，请确认start.bat已经启动");
        } catch (BusinessException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            log.warn("AKShare资讯服务响应解析失败", exception);
            throw new BusinessException("AKShare资讯返回格式无法识别");
        }
    }

    private List<MarketEventVO> parseEvents(JSONArray rows) {
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyList();
        }
        List<MarketEventVO> result = new ArrayList<>(rows.size());
        for (int index = 0; index < rows.size(); index++) {
            JSONObject row = rows.getJSONObject(index);
            LocalDateTime publishTime = parseTime(row.getString("publishTime"));
            if (publishTime == null || StringUtils.isBlank(row.getString("title"))) {
                continue;
            }
            MarketEventVO event = new MarketEventVO();
            event.setEventId(row.getString("eventId"));
            event.setTitle(row.getString("title"));
            event.setSummary(row.getString("summary"));
            event.setMediaName(row.getString("mediaName"));
            event.setSourceUrl(row.getString("sourceUrl"));
            event.setPublishTime(publishTime);
            result.add(event);
        }
        return result;
    }

    private LocalDateTime parseTime(String value) {
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException exception) {
            return null;
        }
    }

    private void ensureConfigured() {
        if (!config.isEnabled()) {
            throw new BusinessException("AKShare资讯数据源未启用");
        }
        if (StringUtils.isBlank(config.getBaseUrl())) {
            throw new BusinessException("请在后端YAML中配置akshare-market.base-url");
        }
    }

    private String parseDetail(String body) {
        try {
            JSONObject root = JSON.parseObject(body);
            return root == null ? null : root.getString("detail");
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
