package net.lab1024.sa.admin.module.business.quant.analysis.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.admin.module.business.quant.analysis.client.AkshareInsightClient;
import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyFundFlowClient;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.FundFlowOverviewVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.SectorFundFlowVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantFundFlowServiceTest {

    @Mock
    private EastmoneyFundFlowClient eastmoneyFundFlowClient;

    @Mock
    private AkshareInsightClient akshareInsightClient;

    @InjectMocks
    private QuantFundFlowService service;

    @Test
    void shouldSeparateAndRankInflowAndOutflow() {
        when(eastmoneyFundFlowClient.getSectorFlows()).thenReturn(Arrays.asList(
                flow("半导体", "行业", "800000000"),
                flow("银行", "行业", "-500000000"),
                flow("机器人", "概念", "300000000"),
                flow("白酒", "概念", "-700000000")
        ));

        ResponseDTO<FundFlowOverviewVO> response = service.overview("ALL", 10);
        FundFlowOverviewVO result = response.getData();

        assertEquals("半导体", result.getInflowSectors().get(0).getSectorName());
        assertEquals("白酒", result.getOutflowSectors().get(0).getSectorName());
        assertEquals(new BigDecimal("300000000"), result.getIndustryMainNetInflow());
        assertEquals(2, result.getInflowSectorCount());
        assertEquals(2, result.getOutflowSectorCount());
    }

    @Test
    void shouldUseAkshareFallbackWhenEastmoneyIsUnavailable() {
        when(eastmoneyFundFlowClient.getSectorFlows())
                .thenThrow(new BusinessException("资金流向数据源暂时不可用"));
        when(akshareInsightClient.getMarket(eq("flow"), eq("industry"), anyString(), eq(""), eq(500), eq(false)))
                .thenReturn(akshareResult("半导体", "4.85", "88.56"));
        when(akshareInsightClient.getMarket(eq("flow"), eq("concept"), anyString(), eq(""), eq(500), eq(false)))
                .thenReturn(akshareResult("机器人", "2.10", "-3.25"));

        FundFlowOverviewVO result = service.overview("ALL", 10).getData();

        assertTrue(result.getDataSource().contains("AKShare"));
        assertEquals("半导体", result.getInflowSectors().get(0).getSectorName());
        assertEquals(new BigDecimal("8856000000.00"), result.getInflowSectors().get(0).getMainNetInflow());
        assertEquals("机器人", result.getOutflowSectors().get(0).getSectorName());
        assertEquals(new BigDecimal("-325000000.00"), result.getOutflowSectors().get(0).getMainNetInflow());
    }

    @Test
    void shouldKeepAvailableAkshareScopeWhenAnotherScopeFails() {
        when(eastmoneyFundFlowClient.getSectorFlows())
                .thenThrow(new BusinessException("资金流向数据源暂时不可用"));
        when(akshareInsightClient.getMarket(eq("flow"), eq("industry"), anyString(), eq(""), eq(500), eq(false)))
                .thenReturn(akshareResult("半导体", "4.85", "88.56"));
        when(akshareInsightClient.getMarket(eq("flow"), eq("concept"), anyString(), eq(""), eq(500), eq(false)))
                .thenThrow(new BusinessException("概念资金流暂时不可用"));

        FundFlowOverviewVO result = service.overview("ALL", 10).getData();

        assertEquals(1, result.getInflowSectorCount());
        assertEquals("半导体", result.getInflowSectors().get(0).getSectorName());
    }

    private JSONObject akshareResult(String name, String changePct, String netAmountYi) {
        return JSON.parseObject("{\"provider\":\"AKShare\",\"sections\":[{\"rows\":[{"
                + "\"行业\":\"" + name + "\",\"行业指数\":1234.56,"
                + "\"行业-涨跌幅\":" + changePct + ",\"净额\":" + netAmountYi
                + "}]}]}");
    }

    private SectorFundFlowVO flow(String name, String type, String amount) {
        SectorFundFlowVO result = new SectorFundFlowVO();
        result.setSectorName(name);
        result.setSectorType(type);
        result.setMainNetInflow(new BigDecimal(amount));
        return result;
    }
}
