package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateManualReviewDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateManualReviewEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.CandidateManualReviewSaveForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidateManualReviewListVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidateManualReviewVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuantCandidateManualReviewServiceTest {

    private QuantCandidateManualReviewService service;
    private QuantCandidateManualReviewDao reviewDao;

    @BeforeEach
    void setUp() {
        service = new QuantCandidateManualReviewService();
        reviewDao = mock(QuantCandidateManualReviewDao.class);
        ReflectionTestUtils.setField(service, "reviewDao", reviewDao);
    }

    @Test
    void saveShouldPersistResearchOnlyReviewStatus() {
        when(reviewDao.upsert(any())).thenReturn(1);

        ResponseDTO<CandidateManualReviewVO> response = service.save(1001L, form("reviewed"));

        assertTrue(response.getOk());
        assertEquals("REVIEWED", response.getData().getReviewStatus());
        verify(reviewDao).upsert(any(QuantCandidateManualReviewEntity.class));
    }

    @Test
    void saveShouldRejectUnsupportedStatus() {
        ResponseDTO<CandidateManualReviewVO> response = service.save(1001L, form("BUY_NOW"));

        assertFalse(response.getOk());
    }

    @Test
    void listShouldReturnFallbackWhenTableIsUnavailable() {
        when(reviewDao.selectByQuoteDate(any(), any(), any())).thenThrow(new RuntimeException("table missing"));

        CandidateManualReviewListVO result = service.list(1001L, "stock", LocalDate.of(2026, 9, 22));

        assertFalse(result.getStorageAvailable());
        assertTrue(result.getNote().contains("V40"));
    }

    @Test
    void listShouldMapSavedRows() {
        QuantCandidateManualReviewEntity entity = new QuantCandidateManualReviewEntity();
        entity.setReviewId(1L);
        entity.setSecurityId(2L);
        entity.setSecurityType("STOCK");
        entity.setQuoteDate(LocalDate.of(2026, 9, 22));
        entity.setReviewStatus("WATCH");
        entity.setManualReviewReadinessScore(72);
        when(reviewDao.selectByQuoteDate(any(), any(), any())).thenReturn(Collections.singletonList(entity));

        CandidateManualReviewListVO result = service.list(1001L, "stock", LocalDate.of(2026, 9, 22));

        assertTrue(result.getStorageAvailable());
        assertEquals(1, result.getReviews().size());
        assertEquals("继续观察", result.getReviews().get(0).getReviewStatusLabel());
    }

    private CandidateManualReviewSaveForm form(String status) {
        CandidateManualReviewSaveForm form = new CandidateManualReviewSaveForm();
        form.setQuoteDate(LocalDate.of(2026, 9, 22));
        form.setSecurityType("stock");
        form.setSecurityId(1L);
        form.setSymbol("600000.SH");
        form.setSecurityName("浦发银行");
        form.setIndustryName("银行");
        form.setReviewStatus(status);
        form.setRecommendationActionStatus("RESEARCH_READY");
        form.setManualReviewReadinessScore(80);
        form.setRecommendationScore(new BigDecimal("72.5"));
        form.setRecommendationSummary("测试候选");
        return form;
    }
}
