package net.lab1024.sa.admin.module.business.quant.intraday.service;

import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayReplayDetailVO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantIntradayReplayServiceTest {

    private final QuantIntradayReplayService service = new QuantIntradayReplayService();

    @Test
    void detailPagingValuesAreBounded() {
        assertEquals(0, service.sanitizeDetailOffset(-10));
        assertEquals(100000, service.sanitizeDetailOffset(999999));
        assertEquals(1, service.sanitizeDetailLimit(0));
        assertEquals(2000, service.sanitizeDetailLimit(999999));
    }

    @Test
    void detailPagingReturnsStableNextOffset() {
        QuantIntradayReplayDetailVO result = new QuantIntradayReplayDetailVO();
        service.applyDetailPaging(result, 4500, 2000, 2000, 2000);
        assertEquals(4500, result.getTotalDecisionCount());
        assertEquals(2000, result.getReturnedDecisionCount());
        assertEquals(4000, result.getNextOffset());
        assertTrue(result.getHasMore());
        assertTrue(result.getTruncated());
    }

    @Test
    void detailPagingMarksLastPartialPageComplete() {
        QuantIntradayReplayDetailVO result = new QuantIntradayReplayDetailVO();
        service.applyDetailPaging(result, 4500, 4000, 2000, 500);
        assertEquals(500, result.getReturnedDecisionCount());
        assertNull(result.getNextOffset());
        assertFalse(result.getHasMore());
        assertFalse(result.getTruncated());
    }

    @Test
    void emptyPageDoesNotLoopAtSameOffset() {
        QuantIntradayReplayDetailVO result = new QuantIntradayReplayDetailVO();
        service.applyDetailPaging(result, 4500, 2000, 2000, 0);
        assertNull(result.getNextOffset());
        assertFalse(result.getHasMore());
    }
}
