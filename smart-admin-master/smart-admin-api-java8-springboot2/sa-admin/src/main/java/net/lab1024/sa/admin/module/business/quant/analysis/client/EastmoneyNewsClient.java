package net.lab1024.sa.admin.module.business.quant.analysis.client;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.MarketEventVO;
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
import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Slf4j
@Service
public class EastmoneyNewsClient {

    private static final String NEWS_URL = "https://search-api-web.eastmoney.com/search/jsonp";
    private static final DateTimeFormatter NEWS_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Resource
    private RestTemplate restTemplate;

    public List<MarketEventVO> searchNews(String keyword, LocalDate tradeDate, int limit) {
        List<MarketEventVO> result = new ArrayList<>();
        for (int page = 1; page <= 6 && result.size() < limit; page++) {
            try {
                JSONArray rows = queryPage(keyword, page);
                if (rows.isEmpty()) {
                    break;
                }
                appendEvents(result, rows, tradeDate, limit);
            } catch (Exception e) {
                if (result.isEmpty()) {
                    throw e;
                }
                log.warn("东方财富公开资讯第{}页读取失败，保留已取得的{}条资讯", page, result.size(), e);
                break;
            }
        }
        return result;
    }

    private JSONArray queryPage(String keyword, int page) {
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
        URI uri = UriComponentsBuilder.fromHttpUrl(NEWS_URL)
                .queryParam("cb", "callback")
                .queryParam("param", param.toJSONString())
                .build().encode().toUri();
        String body = exchange(uri);
        int start = body.indexOf('(');
        int end = body.lastIndexOf(')');
        if (start < 0 || end <= start) {
            throw new BusinessException("资讯数据源返回格式异常");
        }
        JSONObject root = JSONObject.parseObject(body.substring(start + 1, end));
        JSONObject data = root == null ? null : root.getJSONObject("result");
        JSONArray rows = data == null ? null : data.getJSONArray("cmsArticleWebOld");
        return rows == null ? new JSONArray() : rows;
    }

    private void appendEvents(List<MarketEventVO> result, JSONArray rows, LocalDate tradeDate, int limit) {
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

    private String exchange(URI uri) {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.ALL));
        headers.set(HttpHeaders.USER_AGENT, "Mozilla/5.0 HengceQuant/1.0");
        try {
            ResponseEntity<String> response = restTemplate.exchange(uri, HttpMethod.GET, new HttpEntity<>(headers), String.class);
            if (StringUtils.isBlank(response.getBody())) {
                throw new BusinessException("资讯数据源返回空响应");
            }
            return response.getBody();
        } catch (RestClientException e) {
            log.error("东方财富公开资讯调用失败", e);
            throw new BusinessException("热点资讯暂时不可用");
        }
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
}
