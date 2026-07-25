package net.lab1024.sa.admin.module.business.quant.analysis.service;

import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyFundFlowClient;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.FundFlowOverviewVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.SectorFundFlowVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantFundFlowServiceTest {

    @Mock
    private EastmoneyFundFlowClient eastmoneyFundFlowClient;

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

    private SectorFundFlowVO flow(String name, String type, String amount) {
        SectorFundFlowVO result = new SectorFundFlowVO();
        result.setSectorName(name);
        result.setSectorType(type);
        result.setMainNetInflow(new BigDecimal(amount));
        return result;
    }
}
