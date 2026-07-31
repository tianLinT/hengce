package net.lab1024.sa.admin.module.business.quant.analysis.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.admin.module.business.quant.analysis.client.AkshareInsightClient;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantExternalDataCacheDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantExternalDataCacheEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantFinancialMetricEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantFinancialMetricService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantCompanyInsightServiceTest {

    @Mock private AkshareInsightClient insightClient;
    @Mock private QuantExternalDataCacheDao cacheDao;
    @Mock private QuantSecurityDao securityDao;
    @Mock private QuantFinancialMetricService financialMetricService;
    @InjectMocks private QuantCompanyInsightService service;

    @Test
    void shouldPersistRawResponseAndNormalizeFinancialMetrics() {
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(1L);
        security.setSymbol("000001.SZ");
        when(securityDao.selectOne(any())).thenReturn(security);
        when(cacheDao.selectOne(any())).thenReturn(null);
        JSONObject response = JSON.parseObject("{"
                + "\"provider\":\"AKShare\",\"module\":\"company-financial\","
                + "\"dataTime\":\"2026-07-30T15:00:00\",\"warnings\":[],\"sections\":[{"
                + "\"key\":\"financial\",\"rows\":["
                + "{\"选项\":\"常用指标\",\"指标\":\"净资产收益率(ROE)\",\"20251231\":12.5},"
                + "{\"选项\":\"成长能力\",\"指标\":\"营业总收入增长率\",\"20251231\":8.2},"
                + "{\"选项\":\"成长能力\",\"指标\":\"归属母公司净利润增长率\",\"20251231\":9.1}"
                + "]}]}" );
        when(insightClient.getCompany(anyString(), anyString(), anyInt(), anyBoolean()))
                .thenReturn(response);

        JSONObject result = service.getCompany("000001.SZ", "financial", 100, true);

        ArgumentCaptor<QuantExternalDataCacheEntity> cacheCaptor =
                ArgumentCaptor.forClass(QuantExternalDataCacheEntity.class);
        verify(cacheDao).upsert(cacheCaptor.capture());
        assertEquals("COMPANY_FINANCIAL", cacheCaptor.getValue().getDataType());
        ArgumentCaptor<List<QuantFinancialMetricEntity>> metricCaptor = ArgumentCaptor.forClass(List.class);
        verify(financialMetricService).upsertAkshareMetrics(eq(1L), eq(null), any(), metricCaptor.capture());
        assertEquals(1, metricCaptor.getValue().size());
        assertEquals(new BigDecimal("12.5"), metricCaptor.getValue().get(0).getRoePct());
        assertTrue(result.getBooleanValue("persisted"));
    }
}
