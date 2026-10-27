package net.lab1024.sa.admin.module.business.quant.monitor.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantDataSourceHealthVO;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantMonitorOverviewVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantOpsHealthServiceTest {

    @Mock
    private JdbcTemplate jdbcTemplate;
    @InjectMocks
    private QuantOpsHealthService service;

    @Test
    void missingProbeIsStale() {
        QuantDataSourceHealthVO source = new QuantDataSourceHealthVO();
        assertTrue(service.isStale(source, LocalDateTime.of(2026, 9, 4, 10, 0)));
    }

    @Test
    void probeOlderThanThirtyMinutesIsStale() {
        QuantDataSourceHealthVO source = new QuantDataSourceHealthVO();
        source.setLastCheckTime(LocalDateTime.of(2026, 9, 4, 9, 29));
        assertTrue(service.isStale(source, LocalDateTime.of(2026, 9, 4, 10, 0)));
    }

    @Test
    void recentProbeRemainsFresh() {
        QuantDataSourceHealthVO source = new QuantDataSourceHealthVO();
        source.setLastCheckTime(LocalDateTime.of(2026, 9, 4, 9, 45));
        assertFalse(service.isStale(source, LocalDateTime.of(2026, 9, 4, 10, 0)));
    }

    @Test
    void exactThirtyMinuteBoundaryRemainsFresh() {
        QuantDataSourceHealthVO source = new QuantDataSourceHealthVO();
        source.setLastCheckTime(LocalDateTime.of(2026, 9, 4, 9, 30));
        assertFalse(service.isStale(source, LocalDateTime.of(2026, 9, 4, 10, 0)));
    }

    @Test
    void excessiveFutureClockSkewIsStale() {
        QuantDataSourceHealthVO source = new QuantDataSourceHealthVO();
        source.setLastCheckTime(LocalDateTime.of(2026, 9, 4, 10, 6));
        LocalDateTime now = LocalDateTime.of(2026, 9, 4, 10, 0);
        assertTrue(service.isTooFarInFuture(source, now));
        assertTrue(service.isStale(source, now));
    }

    @Test
    void toleratedFutureClockSkewRemainsFresh() {
        QuantDataSourceHealthVO source = new QuantDataSourceHealthVO();
        source.setLastCheckTime(LocalDateTime.of(2026, 9, 4, 10, 5));
        LocalDateTime now = LocalDateTime.of(2026, 9, 4, 10, 0);
        assertFalse(service.isTooFarInFuture(source, now));
        assertFalse(service.isStale(source, now));
    }

    @Test
    void enabledCloseJobAndSnapshotsMustReportObservationReady() {
        Map<String, Object> job = new HashMap<>();
        job.put("enabled_flag", 1);
        job.put("trigger_value", "0 0 18 * * MON-FRI");
        job.put("last_execute_time", Timestamp.valueOf("2026-09-08 18:00:00"));
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("snapshot_day_count", 3L);
        snapshot.put("latest_snapshot_date", Date.valueOf("2026-09-08"));
        snapshot.put("stock_snapshot_count", 12L);
        snapshot.put("etf_snapshot_count", 4L);
        snapshot.put("matured10_count", 5L);
        when(jdbcTemplate.queryForList(anyString(), eq(QuantOpsHealthService.CLOSE_CONFIRMATION_JOB_CLASS)))
                .thenReturn(Collections.singletonList(job));
        when(jdbcTemplate.queryForList(anyString())).thenReturn(Collections.singletonList(snapshot));

        QuantMonitorOverviewVO.CandidateObservationHealth result = service.candidateObservation();

        assertEquals("READY", result.getStatus());
        assertTrue(result.getObservationStarted());
        assertEquals(12, result.getStockSnapshotCount());
        assertEquals(4, result.getEtfSnapshotCount());
        assertEquals(5, result.getMatured10Count());
        assertEquals(LocalDate.of(2026, 9, 8), result.getLatestSnapshotDate());
    }

    @Test
    void missingCloseJobMustExplainWhyObservationCannotStart() {
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("snapshot_day_count", 0L);
        snapshot.put("stock_snapshot_count", 0L);
        snapshot.put("etf_snapshot_count", 0L);
        snapshot.put("matured10_count", 0L);
        when(jdbcTemplate.queryForList(anyString(), eq(QuantOpsHealthService.CLOSE_CONFIRMATION_JOB_CLASS)))
                .thenReturn(Collections.emptyList());
        when(jdbcTemplate.queryForList(anyString())).thenReturn(Collections.singletonList(snapshot));

        QuantMonitorOverviewVO.CandidateObservationHealth result = service.candidateObservation();

        assertEquals("JOB_MISSING", result.getStatus());
        assertFalse(result.getJobRegistered());
        assertTrue(result.getMessage().contains("20260908"));
    }

    @Test
    void observationStorageFailureMustDegradeWithoutThrowing() {
        when(jdbcTemplate.queryForList(anyString(), eq(QuantOpsHealthService.CLOSE_CONFIRMATION_JOB_CLASS)))
                .thenThrow(new DataAccessResourceFailureException("database unavailable"));

        QuantMonitorOverviewVO.CandidateObservationHealth result = service.candidateObservation();

        assertEquals("STORAGE_UNAVAILABLE", result.getStatus());
        assertFalse(result.getObservationStarted());
    }

    @Test
    void sqlUpgradeLedgerMapsRecentRowsWithoutExposingScriptPath() {
        Map<String, Object> row = new HashMap<>();
        row.put("record_id", 7L);
        row.put("script_name", "20261012-smart-insight.sql");
        row.put("script_checksum", "0123456789abcdef0123456789abcdef");
        row.put("upgrade_version", "V62");
        row.put("execute_status", "SUCCESS");
        row.put("operator_name", "ubuntu");
        row.put("host_name", "quant-prod");
        row.put("start_time", Timestamp.valueOf("2026-10-12 18:00:00"));
        row.put("finish_time", Timestamp.valueOf("2026-10-12 18:00:02"));
        row.put("duration_millis", 2000L);
        row.put("message", "applied");
        when(jdbcTemplate.queryForList(anyString())).thenReturn(Collections.singletonList(row));

        QuantMonitorOverviewVO.SqlUpgradeLedger result = service.sqlUpgradeLedger();

        assertTrue(result.getStorageAvailable());
        assertEquals(1, result.getRecords().size());
        assertEquals("V62", result.getRecords().get(0).getUpgradeVersion());
        assertEquals(LocalDateTime.of(2026, 10, 12, 18, 0, 2), result.getRecords().get(0).getFinishTime());
    }

    @Test
    void missingSqlUpgradeLedgerTableMustDegradeWithoutThrowing() {
        when(jdbcTemplate.queryForList(anyString()))
                .thenThrow(new DataAccessResourceFailureException("table does not exist"));

        QuantMonitorOverviewVO.SqlUpgradeLedger result = service.sqlUpgradeLedger();

        assertFalse(result.getStorageAvailable());
        assertTrue(result.getMessage().contains("建表 SQL"));
        assertTrue(result.getRecords().isEmpty());
    }
}
