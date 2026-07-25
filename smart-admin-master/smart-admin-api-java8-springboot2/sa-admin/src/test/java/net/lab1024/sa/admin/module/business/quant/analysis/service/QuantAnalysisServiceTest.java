package net.lab1024.sa.admin.module.business.quant.analysis.service;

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
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantAnalysisServiceTest {

    @Mock
    private EastmoneyAnalysisClient analysisClient;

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
        when(analysisClient.searchNews(anyString(), any(LocalDate.class), anyInt())).thenReturn(Collections.emptyList());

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

    private SectorHeatVO sector(String code, String name, String changePct) {
        SectorHeatVO sector = new SectorHeatVO();
        sector.setSectorCode(code);
        sector.setSectorName(name);
        sector.setSectorType("概念");
        sector.setChangePct(changePct == null ? null : new BigDecimal(changePct));
        return sector;
    }
}
