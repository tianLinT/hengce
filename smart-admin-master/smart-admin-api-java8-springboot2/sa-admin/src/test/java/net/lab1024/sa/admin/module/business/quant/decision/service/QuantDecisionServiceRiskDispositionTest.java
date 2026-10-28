package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioSettingEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.StockDecisionVO;
import net.lab1024.sa.admin.module.business.quant.monitor.service.QuantRiskGateService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class QuantDecisionServiceRiskDispositionTest {

    @Test
    void keepsDataFreshnessBlockWhenUnifiedBuyGateRunsAfterIt() {
        QuantDecisionService service = new QuantDecisionService();
        QuantRiskGateService riskGateService = mock(QuantRiskGateService.class);
        ReflectionTestUtils.setField(service, "riskGateService", riskGateService);
        StockDecisionVO decision = new StockDecisionVO();
        decision.setModelAction("BUY");
        decision.setAction("WAIT");
        decision.setBuyAllowed(false);
        decision.setRiskGateStatus("BLOCKED");
        decision.setBuyBlockReason("实时行情已延迟，禁止新增买入参考");
        decision.getExclusionReasons().add(decision.getBuyBlockReason());
        decision.getDegradationReasons().add("模型动作BUY因行情新鲜度门禁降级为WAIT");

        ReflectionTestUtils.invokeMethod(service, "applyBuyGate", 7L, decision,
                new QuantPortfolioSettingEntity());

        assertFalse(decision.getBuyAllowed());
        assertEquals("BLOCKED", decision.getRiskGateStatus());
        assertEquals("WAIT", decision.getAction());
        assertTrue(decision.getRiskGateReasons().stream().anyMatch(item -> item.contains("不再覆盖")));
        assertEquals(1, decision.getExclusionReasons().size());
        assertEquals(1, decision.getDegradationReasons().size());
        verifyNoInteractions(riskGateService);
    }
}
