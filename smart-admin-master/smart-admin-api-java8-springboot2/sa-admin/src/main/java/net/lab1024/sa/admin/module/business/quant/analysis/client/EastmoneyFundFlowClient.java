package net.lab1024.sa.admin.module.business.quant.analysis.client;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.SectorFundFlowVO;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Slf4j
@Service
public class EastmoneyFundFlowClient {

    private static final String QUOTE_URL = "https://push2.eastmoney.com/api/qt/clist/get";
    private static final String FLOW_FIELDS = "f12,f14,f2,f3,f62,f184,f66,f69,f72,f75,f78,f81,f84,f87";

    @Resource
    private RestTemplate restTemplate;

    public List<SectorFundFlowVO> getSectorFlows() {
        List<SectorFundFlowVO> result = new ArrayList<>();
        result.addAll(getSectorFlows("m:90+t:2", "行业"));
        result.addAll(getSectorFlows("m:90+t:3", "概念"));
        return result;
    }

    private List<SectorFundFlowVO> getSectorFlows(String filter, String sectorType) {
        String url = UriComponentsBuilder.fromHttpUrl(QUOTE_URL)
                .queryParam("pn", 1).queryParam("pz", 500).queryParam("po", 1)
                .queryParam("np", 1).queryParam("fltt", 2).queryParam("invt", 2)
                .queryParam("fid", "f62").queryParam("fs", filter)
                .queryParam("fields", FLOW_FIELDS)
                .build().encode().toUriString();
        JSONObject root = getJson(url);
        JSONObject data = root.getJSONObject("data");
        JSONArray rows = data == null ? null : data.getJSONArray("diff");
        if (rows == null) {
            return Collections.emptyList();
        }
        List<SectorFundFlowVO> result = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            JSONObject item = rows.getJSONObject(i);
            SectorFundFlowVO vo = new SectorFundFlowVO();
            vo.setSectorCode(item.getString("f12"));
            vo.setSectorName(item.getString("f14"));
            vo.setSectorType(sectorType);
            vo.setLatestPoint(decimal(item, "f2"));
            vo.setChangePct(decimal(item, "f3"));
            vo.setMainNetInflow(decimal(item, "f62"));
            vo.setMainNetInflowPct(decimal(item, "f184"));
            vo.setSuperLargeNetInflow(decimal(item, "f66"));
            vo.setSuperLargeNetInflowPct(decimal(item, "f69"));
            vo.setLargeNetInflow(decimal(item, "f72"));
            vo.setLargeNetInflowPct(decimal(item, "f75"));
            vo.setMediumNetInflow(decimal(item, "f78"));
            vo.setMediumNetInflowPct(decimal(item, "f81"));
            vo.setSmallNetInflow(decimal(item, "f84"));
            vo.setSmallNetInflowPct(decimal(item, "f87"));
            result.add(vo);
        }
        return result;
    }

    private JSONObject getJson(String url) {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        headers.set(HttpHeaders.USER_AGENT, "Mozilla/5.0 HengceQuant/1.0");
        try {
            ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
            JSONObject root = JSONObject.parseObject(response.getBody());
            if (root == null || root.getIntValue("rc") != 0) {
                throw new BusinessException("资金流向数据源返回异常");
            }
            return root;
        } catch (RestClientException e) {
            log.error("资金流向数据源调用失败", e);
            throw new BusinessException("资金流向数据源暂时不可用");
        }
    }

    private BigDecimal decimal(JSONObject item, String field) {
        Object value = item.get(field);
        return value == null || StringUtils.equals("-", String.valueOf(value)) ? null : new BigDecimal(String.valueOf(value));
    }
}
