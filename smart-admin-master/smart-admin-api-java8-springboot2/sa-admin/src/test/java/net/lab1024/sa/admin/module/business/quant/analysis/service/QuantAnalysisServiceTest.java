package net.lab1024.sa.admin.module.business.quant.analysis.service;

import net.lab1024.sa.admin.module.business.quant.analysis.client.AkshareNewsClient;
import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyAnalysisClient;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.form.MarketAnalysisQueryForm;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.MarketAnalysisVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.SectorHeatVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.ThemeSecurityVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantAnalysisServiceTest {

    @Mock
    private EastmoneyAnalysisClient analysisClient;

    @Mock
    private AkshareNewsClient akshareNewsClient;

    @InjectMocks
    private QuantAnalysisService analysisService;

    @Test
    void shouldMatchTechnologySectorsAndSortNullChangeLast() {
        SectorHeatVO semiconductor = sector("BK1036", "半导体", "0.80");
        SectorHeatVO chip = sector("BK1127", "AI芯片", "1.50");
        SectorHeatVO technology = sector("BK1713", "科技风格", null);
        SectorHeatVO liquor = sector("BK0477", "白酒", "3.00");
        ThemeSecurityVO security = new ThemeSecurityVO();
        security.setCode("688981");
        security.setSymbol("688981.SH");
        security.setSecurityName("中芯国际");
        security.setChangePct(new BigDecimal("2.10"));

        when(analysisClient.getAllSectors()).thenReturn(Arrays.asList(semiconductor, chip, technology, liquor));
        when(analysisClient.getSectorSecurities(anyString(), anyString(), anyInt())).thenReturn(Collections.singletonList(security));
        when(akshareNewsClient.searchNews(anyString(), anyList(), anyList(), any(LocalDate.class), anyInt())).thenReturn(Collections.emptyList());

        MarketAnalysisQueryForm form = new MarketAnalysisQueryForm();
        form.setTradeDate(LocalDate.now());
        form.setKeyword("科技芯片");
        ResponseDTO<MarketAnalysisVO> response = analysisService.analyze(form);

        MarketAnalysisVO result = response.getData();
        assertNotNull(result);
        assertEquals(3, result.getRelatedSectors().size());
        assertEquals("AI芯片", result.getRelatedSectors().get(0).getSectorName());
        assertEquals("科技风格", result.getRelatedSectors().get(2).getSectorName());
        assertTrue(result.getRelatedSectors().stream().noneMatch(item -> "白酒".equals(item.getSectorName())));
        assertEquals("中芯国际", result.getRelatedSecurities().get(0).getSecurityName());
    }

    @Test
    void shouldReturnAllIndustriesAndKeepConceptsOutOfIndustryScope() {
        SectorHeatVO bank = sector("BK0475", "银行", "行业", "0.50");
        SectorHeatVO auto = sector("BK0481", "汽车整车", "行业", "1.20");
        SectorHeatVO autoChip = sector("BK0964", "汽车芯片", "概念", "2.30");
        when(analysisClient.getAllSectors()).thenReturn(Arrays.asList(bank, auto, autoChip));
        when(analysisClient.getSectorSecurities(anyString(), anyString(), anyInt())).thenReturn(Collections.emptyList());
        when(akshareNewsClient.searchNews(anyString(), anyList(), anyList(), any(LocalDate.class), anyInt())).thenReturn(Collections.emptyList());

        MarketAnalysisQueryForm form = new MarketAnalysisQueryForm();
        form.setTradeDate(LocalDate.now());
        form.setKeyword("全市场");
        form.setSectorType("INDUSTRY");
        MarketAnalysisVO result = analysisService.analyze(form).getData();

        assertEquals(2, result.getRelatedSectors().size());
        assertEquals(Arrays.asList("汽车整车", "银行"), result.getIndustryOptions());
        assertEquals(Collections.singletonList("汽车芯片"), result.getConceptOptions());
        assertTrue(result.getRelatedSectors().stream().allMatch(item -> "行业".equals(item.getSectorType())));
    }

    @Test
    void shouldUseSelectedIndustryAsAkshareNewsKeyword() {
        SectorHeatVO auto = sector("BK0481", "汽车整车", "行业", "1.20");
        when(analysisClient.getAllSectors()).thenReturn(Collections.singletonList(auto));
        when(analysisClient.getSectorSecurities(anyString(), anyString(), anyInt())).thenReturn(Collections.emptyList());
        when(akshareNewsClient.searchNews(anyString(), anyList(), anyList(), any(LocalDate.class), anyInt())).thenReturn(Collections.emptyList());

        MarketAnalysisQueryForm form = new MarketAnalysisQueryForm();
        form.setTradeDate(LocalDate.now());
        form.setKeyword("汽车");
        form.setSectorType("INDUSTRY");
        MarketAnalysisVO result = analysisService.analyze(form).getData();

        assertEquals(1, result.getRelatedSectors().size());
        verify(akshareNewsClient).searchNews(eq("汽车"), anyList(), anyList(), eq(LocalDate.now()), eq(20));
    }

    @Test
    void shouldLimitHistoricalWholeMarketOverviewToThirtySectors() {
        ArrayList<SectorHeatVO> industries = new ArrayList<>();
        for (int i = 0; i < 35; i++) {
            industries.add(sector("BK" + i, "行业" + i, "行业", String.valueOf(i)));
        }
        when(analysisClient.getAllSectors()).thenReturn(industries);
        when(analysisClient.getSectorSecurities(anyString(), anyString(), anyInt())).thenReturn(Collections.emptyList());
        when(akshareNewsClient.searchNews(anyString(), anyList(), anyList(), any(LocalDate.class), anyInt())).thenReturn(Collections.emptyList());

        MarketAnalysisQueryForm form = new MarketAnalysisQueryForm();
        form.setTradeDate(LocalDate.now().minusDays(1));
        form.setKeyword("全市场");
        form.setSectorType("INDUSTRY");
        MarketAnalysisVO result = analysisService.analyze(form).getData();

        assertEquals(30, result.getRelatedSectors().size());
        assertTrue(result.getWarnings().stream().anyMatch(item -> item.contains("历史总览展示")));
    }

    private SectorHeatVO sector(String code, String name, String changePct) {
        return sector(code, name, "概念", changePct);
    }

    private SectorHeatVO sector(String code, String name, String type, String changePct) {
        SectorHeatVO sector = new SectorHeatVO();
        sector.setSectorCode(code);
        sector.setSectorName(name);
        sector.setSectorType(type);
        sector.setChangePct(changePct == null ? null : new BigDecimal(changePct));
        return sector;
    }
}
