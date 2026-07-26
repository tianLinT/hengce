package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyAnalysisClient;
import net.lab1024.sa.admin.module.business.quant.analysis.service.QuantFundFlowService;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.dto.CandidateQuoteRowDTO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.CandidateQueryForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidatePoolVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantCandidateServiceTest {

    @Mock
    private QuantCandidateDao quantCandidateDao;
    @Mock
    private QuantFundFlowService quantFundFlowService;
    @Mock
    private EastmoneyAnalysisClient eastmoneyAnalysisClient;
    @Mock
    private QuantFactorConfigService quantFactorConfigService;
    @Spy
    private QuantDecisionEngine quantDecisionEngine = new QuantDecisionEngine();
    @InjectMocks
    private QuantCandidateService service;

    @BeforeEach
    void setUpFactorConfig() {
        when(quantFactorConfigService.getConfig()).thenReturn(defaultConfig());
        ReflectionTestUtils.setField(quantDecisionEngine, "factorConfigService", quantFactorConfigService);
    }

    @Test
    void shouldBuildCandidateFromCompleteLocalDailyQuotes() {
        when(quantCandidateDao.selectRecentCandidateQuotes(80)).thenReturn(uptrendRows(80));
        when(quantFundFlowService.topInflowSectors(8)).thenReturn(Collections.emptyList());
        CandidateQueryForm form = new CandidateQueryForm();
        form.setMinAverageAmount(BigDecimal.ZERO);
        form.setMinScore(70);

        ResponseDTO<CandidatePoolVO> response = service.scan(form);
        CandidatePoolVO result = response.getData();

        assertEquals(1, result.getScannedCount());
        assertEquals(1, result.getQualifiedCount());
        assertEquals("600000.SH", result.getCandidates().get(0).getSymbol());
        assertTrue(result.getCandidates().get(0).getTotalScore() >= 70);
        assertEquals("未匹配强流入板块", result.getCandidates().get(0).getCapitalFlowStatus());
        assertEquals(1, result.getLocalDataSecurityCount());
        assertTrue(result.getDiagnostics().stream().anyMatch(item -> item.contains("最高综合评分")));
    }

    @Test
    void shouldReturnDiagnosticsWhenNoCandidateMatchesScore() {
        when(quantCandidateDao.selectRecentCandidateQuotes(80)).thenReturn(uptrendRows(80));
        when(quantFundFlowService.topInflowSectors(8)).thenReturn(Collections.emptyList());
        CandidateQueryForm form = new CandidateQueryForm();
        form.setMinAverageAmount(BigDecimal.ZERO);
        form.setMinScore(95);

        ResponseDTO<CandidatePoolVO> response = service.scan(form);
        CandidatePoolVO result = response.getData();

        assertEquals(1, result.getScannedCount());
        assertEquals(0, result.getQualifiedCount());
        assertEquals(1, result.getBelowScoreCount());
        assertTrue(result.getHighestScore() < 95);
        assertTrue(result.getDiagnostics().stream().anyMatch(item -> item.contains("低于最低评分95分")));
    }
    private List<CandidateQuoteRowDTO> uptrendRows(int size) {
        List<CandidateQuoteRowDTO> result = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            BigDecimal close = BigDecimal.TEN.add(BigDecimal.valueOf(i).multiply(new BigDecimal("0.10")));
            CandidateQuoteRowDTO row = new CandidateQuoteRowDTO();
            row.setSecurityId(1L);
            row.setSymbol("600000.SH");
            row.setSecurityName("测试银行");
            row.setSecurityType("STOCK");
            row.setMarket("SH");
            row.setTradeDate(LocalDate.of(2026, 1, 1).plusDays(i));
            row.setOpenPrice(close.subtract(new BigDecimal("0.05")));
            row.setHighPrice(close.add(new BigDecimal("0.20")));
            row.setLowPrice(close.subtract(new BigDecimal("0.20")));
            row.setClosePrice(close);
            row.setPrevClose(i == 0 ? close : result.get(i - 1).getClosePrice());
            row.setVolume(100000L + i * 1000L);
            row.setAmount(new BigDecimal("100000000"));
            result.add(row);
        }
        return result;
    }

    private QuantFactorConfigEntity defaultConfig() {
        QuantFactorConfigEntity config = new QuantFactorConfigEntity();
        config.setTrendWeight(30);
        config.setMomentumWeight(20);
        config.setVolumeWeight(15);
        config.setRiskWeight(20);
        config.setStabilityWeight(15);
        return config;
    }
}
