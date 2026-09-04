package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.base.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class QuantIndustryHistoryBackfillServiceTest {

    private final QuantIndustryHistoryBackfillService service = new QuantIndustryHistoryBackfillService();
    private final LocalDate today = LocalDate.of(2026, 8, 30);

    @Test
    void shouldBuildMonthEndObservationsAndAlwaysIncludeEndDate() {
        List<LocalDate> dates = service.buildSnapshotDates(
                LocalDate.of(2022, 1, 1), LocalDate.of(2022, 8, 15), 3, today);

        assertEquals(Arrays.asList(
                LocalDate.of(2022, 1, 1),
                LocalDate.of(2022, 4, 30),
                LocalDate.of(2022, 7, 31),
                LocalDate.of(2022, 8, 15)), dates);
    }

    @Test
    void shouldRejectInvalidRangeCurrentDateAndStep() {
        assertThrows(BusinessException.class, () -> service.buildSnapshotDates(
                LocalDate.of(2022, 2, 1), LocalDate.of(2022, 1, 1), 3, today));
        assertThrows(BusinessException.class, () -> service.buildSnapshotDates(
                LocalDate.of(2022, 1, 1), today, 3, today));
        assertThrows(BusinessException.class, () -> service.buildSnapshotDates(
                LocalDate.of(2022, 1, 1), LocalDate.of(2022, 2, 1), 0, today));
    }

    @Test
    void stopWithoutRunningTaskIsSafe() {
        assertEquals(false, service.stop());
        assertEquals(false, service.getStatus().isStopRequested());
    }
}
