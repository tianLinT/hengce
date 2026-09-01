package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantCandidateCrossSectionServiceTest {

    private final QuantCandidateCrossSectionService service = new QuantCandidateCrossSectionService();

    @Test
    void rankingIsIndependentFromInputOrder() {
        List<QuantCandidateVO> left = candidates();
        List<QuantCandidateVO> right = candidates();
        Collections.reverse(right);

        service.rank(left, true);
        service.rank(right, true);

        assertEquals(ids(left), ids(right));
        assertEquals(left.stream().map(QuantCandidateVO::getRecommendationScore).collect(Collectors.toList()),
                right.stream().map(QuantCandidateVO::getRecommendationScore).collect(Collectors.toList()));
    }

    @Test
    void industryPercentilePreventsSingleHighScoreIndustryFromOwningTopRanks() {
        List<QuantCandidateVO> candidates = candidates();

        service.rank(candidates, true);

        assertEquals("银行", candidates.get(0).getIndustryName());
        assertEquals("软件", candidates.get(1).getIndustryName());
        assertNotNull(candidates.get(0).getMarketPercentile());
        assertNotNull(candidates.get(0).getIndustryPercentile());
        assertNotNull(candidates.get(0).getIndustryNeutralPercentile());
        assertEquals("AVAILABLE", candidates.get(0).getCrossSectionStatus());
    }

    @Test
    void smallSampleFallsBackToAbsoluteScore() {
        List<QuantCandidateVO> candidates = new ArrayList<>(candidates().subList(0, 5));

        service.rank(candidates, true);

        assertEquals("SMALL_SAMPLE", candidates.get(0).getCrossSectionStatus());
        assertEquals(candidates.get(0).getAbsoluteScore().doubleValue(),
                candidates.get(0).getRecommendationScore().doubleValue());
    }

    @Test
    void missingIndustryIsExplicitlyDegraded() {
        List<QuantCandidateVO> candidates = candidates();
        candidates.get(0).setIndustryName(null);

        service.rank(candidates, true);

        QuantCandidateVO degraded = candidates.stream().filter(item -> item.getSecurityId().equals(1L))
                .findFirst().orElseThrow(AssertionError::new);
        assertEquals("INDUSTRY_MISSING", degraded.getCrossSectionStatus());
        assertTrue(degraded.getRankingNote().contains("行业缺失"));
    }

    private List<QuantCandidateVO> candidates() {
        List<QuantCandidateVO> result = new ArrayList<>();
        for (int i = 0; i < 6; i++) result.add(candidate((long) i + 1, "银行", 100 - i));
        for (int i = 0; i < 6; i++) result.add(candidate((long) i + 101, "软件", 90 - i));
        return result;
    }

    private QuantCandidateVO candidate(Long id, String industry, int score) {
        QuantCandidateVO item = new QuantCandidateVO();
        item.setSecurityId(id);
        item.setSecurityType("STOCK");
        item.setIndustryName(industry);
        item.setTotalScore(score);
        return item;
    }

    private List<Long> ids(List<QuantCandidateVO> values) {
        return values.stream().map(QuantCandidateVO::getSecurityId).collect(Collectors.toList());
    }
}
