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
import java.util.Arrays;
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
        job.put("job_id", 3005);
        job.put("enabled_flag", 1);
        job.put("trigger_value", "0 0 18 * * MON-FRI");
        job.put("last_execute_time", Timestamp.valueOf("2026-09-08 18:00:00"));
        Map<String, Object> log = new HashMap<>();
        log.put("success_flag", 1);
        log.put("execute_start_time", Timestamp.valueOf("2026-09-08 18:00:00"));
        log.put("execute_end_time", Timestamp.valueOf("2026-09-08 18:00:12"));
        log.put("execute_result", "收盘确认完成");
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("snapshot_day_count", 3L);
        snapshot.put("latest_snapshot_date", Date.valueOf("2026-09-08"));
        snapshot.put("latest_trade_date", Date.valueOf("2026-09-08"));
        snapshot.put("snapshot_lag_trading_days", 0L);
        snapshot.put("stock_snapshot_count", 12L);
        snapshot.put("etf_snapshot_count", 4L);
        snapshot.put("latest_stock_snapshot_count", 6L);
        snapshot.put("latest_etf_snapshot_count", 2L);
        snapshot.put("matured10_count", 5L);
        snapshot.put("pending5_count", 0L);
        snapshot.put("pending10_count", 0L);
        snapshot.put("pending20_count", 0L);
        when(jdbcTemplate.queryForList(anyString(), eq(QuantOpsHealthService.CLOSE_CONFIRMATION_JOB_CLASS)))
                .thenReturn(Collections.singletonList(job));
        when(jdbcTemplate.queryForList(anyString(), eq(3005)))
                .thenReturn(Collections.singletonList(log));
        when(jdbcTemplate.queryForList(anyString())).thenReturn(Collections.singletonList(snapshot));

        QuantMonitorOverviewVO.CandidateObservationHealth result = service.candidateObservation();

        assertEquals("READY", result.getStatus());
        assertTrue(result.getObservationStarted());
        assertEquals(12, result.getStockSnapshotCount());
        assertEquals(4, result.getEtfSnapshotCount());
        assertEquals(5, result.getMatured10Count());
        assertEquals(LocalDate.of(2026, 9, 8), result.getLatestSnapshotDate());
        assertEquals(LocalDate.of(2026, 9, 8), result.getLatestTradeDate());
        assertTrue(result.getLastRunSuccess());
        assertEquals(LocalDateTime.of(2026, 9, 8, 18, 0, 12), result.getLastRunTime());
    }

    @Test
    void failedCandidateGenerationTextMustNotBeReportedAsWaitingSnapshot() {
        Map<String, Object> job = new HashMap<>();
        job.put("job_id", 3005);
        job.put("enabled_flag", 1);
        job.put("trigger_value", "0 0 18 * * MON-FRI");
        job.put("last_execute_time", Timestamp.valueOf("2026-10-15 18:00:00"));
        Map<String, Object> log = new HashMap<>();
        log.put("success_flag", 1);
        log.put("execute_start_time", Timestamp.valueOf("2026-10-15 18:00:00"));
        log.put("execute_end_time", Timestamp.valueOf("2026-10-15 18:00:10"));
        log.put("execute_result", "收盘确认未生成候选：候选快照连续2次未成功：无法获取当前登录用户");
        Map<String, Object> priorLog = new HashMap<>();
        priorLog.put("success_flag", 0);
        priorLog.put("execute_start_time", Timestamp.valueOf("2026-10-14 18:00:00"));
        priorLog.put("execute_end_time", Timestamp.valueOf("2026-10-14 18:00:05"));
        priorLog.put("execute_result", "数据库连接超时");
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("snapshot_day_count", 0L);
        snapshot.put("stock_snapshot_count", 0L);
        snapshot.put("etf_snapshot_count", 0L);
        snapshot.put("matured10_count", 0L);
        when(jdbcTemplate.queryForList(anyString(), eq(QuantOpsHealthService.CLOSE_CONFIRMATION_JOB_CLASS)))
                .thenReturn(Collections.singletonList(job));
        when(jdbcTemplate.queryForList(anyString(), eq(3005)))
                .thenReturn(Arrays.asList(log, priorLog));
        when(jdbcTemplate.queryForList(anyString())).thenReturn(Collections.singletonList(snapshot));

        QuantMonitorOverviewVO.CandidateObservationHealth result = service.candidateObservation();

        assertEquals("JOB_FAILED", result.getStatus());
        assertFalse(result.getLastRunSuccess());
        assertEquals(2, result.getConsecutiveFailureCount());
        assertEquals(LocalDateTime.of(2026, 10, 15, 18, 0, 10), result.getLastRunTime());
        assertEquals(log.get("execute_result"), result.getLastRunResult());
        assertTrue(result.getMessage().contains("无法获取当前登录用户"));
        assertTrue(result.getMessage().contains("连续失败 2 次"));
    }

    @Test
    void snapshotLagBeyondOneTradingDayMustBeReported() {
        Map<String, Object> job = new HashMap<>();
        job.put("enabled_flag", 1);
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("snapshot_day_count", 4L);
        snapshot.put("latest_snapshot_date", Date.valueOf("2026-10-23"));
        snapshot.put("latest_trade_date", Date.valueOf("2026-10-27"));
        snapshot.put("snapshot_lag_trading_days", 2L);
        snapshot.put("stock_snapshot_count", 18L);
        snapshot.put("etf_snapshot_count", 6L);
        snapshot.put("matured10_count", 0L);
        snapshot.put("pending5_count", 0L);
        snapshot.put("pending10_count", 0L);
        snapshot.put("pending20_count", 0L);
        when(jdbcTemplate.queryForList(anyString(), eq(QuantOpsHealthService.CLOSE_CONFIRMATION_JOB_CLASS)))
                .thenReturn(Collections.singletonList(job));
        when(jdbcTemplate.queryForList(anyString())).thenReturn(Collections.singletonList(snapshot));

        QuantMonitorOverviewVO.CandidateObservationHealth result = service.candidateObservation();

        assertEquals("SNAPSHOT_STALE", result.getStatus());
        assertEquals(2, result.getSnapshotLagTradingDays());
        assertTrue(result.getMessage().contains("2 个交易日"));
    }

    @Test
    void maturedButMissingForwardOutcomesMustBeReportedAsBacklog() {
        Map<String, Object> job = new HashMap<>();
        job.put("enabled_flag", 1);
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("snapshot_day_count", 20L);
        snapshot.put("latest_snapshot_date", Date.valueOf("2026-10-27"));
        snapshot.put("latest_trade_date", Date.valueOf("2026-10-27"));
        snapshot.put("snapshot_lag_trading_days", 0L);
        snapshot.put("stock_snapshot_count", 100L);
        snapshot.put("etf_snapshot_count", 20L);
        snapshot.put("latest_stock_snapshot_count", 10L);
        snapshot.put("latest_etf_snapshot_count", 4L);
        snapshot.put("matured10_count", 60L);
        snapshot.put("pending5_count", 2L);
        snapshot.put("pending10_count", 3L);
        snapshot.put("pending20_count", 1L);
        when(jdbcTemplate.queryForList(anyString(), eq(QuantOpsHealthService.CLOSE_CONFIRMATION_JOB_CLASS)))
                .thenReturn(Collections.singletonList(job));
        when(jdbcTemplate.queryForList(anyString())).thenReturn(Collections.singletonList(snapshot));

        QuantMonitorOverviewVO.CandidateObservationHealth result = service.candidateObservation();

        assertEquals("OUTCOME_BACKLOG", result.getStatus());
        assertEquals(2, result.getPending5Count());
        assertEquals(3, result.getPending10Count());
        assertEquals(1, result.getPending20Count());
        assertTrue(result.getMessage().contains("T+10 3 条"));
    }

    @Test
    void runningCloseJobBeyondThirtyMinutesMustBeReportedAsTimeout() {
        Map<String, Object> job = new HashMap<>();
        job.put("job_id", 3005);
        job.put("enabled_flag", 1);
        Map<String, Object> log = new HashMap<>();
        log.put("success_flag", 1);
        log.put("execute_start_time", Timestamp.valueOf(LocalDateTime.now().minusMinutes(31)));
        log.put("execute_end_time", log.get("execute_start_time"));
        log.put("execute_time_millis", 0L);
        log.put("execute_result", null);
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("snapshot_day_count", 0L);
        snapshot.put("stock_snapshot_count", 0L);
        snapshot.put("etf_snapshot_count", 0L);
        when(jdbcTemplate.queryForList(anyString(), eq(QuantOpsHealthService.CLOSE_CONFIRMATION_JOB_CLASS)))
                .thenReturn(Collections.singletonList(job));
        when(jdbcTemplate.queryForList(anyString(), eq(3005)))
                .thenReturn(Collections.singletonList(log));
        when(jdbcTemplate.queryForList(anyString())).thenReturn(Collections.singletonList(snapshot));

        QuantMonitorOverviewVO.CandidateObservationHealth result = service.candidateObservation();

        assertEquals("JOB_TIMEOUT", result.getStatus());
        assertTrue(result.getJobRunning());
        assertTrue(result.getRunTimedOut());
        assertTrue(result.getRunningDurationMinutes() >= 31L);
        assertEquals(null, result.getLastRunSuccess());
    }

    @Test
    void latestSnapshotMissingOneSecurityTypeMustBeReportedAsCountAnomaly() {
        Map<String, Object> job = new HashMap<>();
        job.put("enabled_flag", 1);
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("snapshot_day_count", 1L);
        snapshot.put("latest_snapshot_date", Date.valueOf("2026-10-27"));
        snapshot.put("latest_trade_date", Date.valueOf("2026-10-27"));
        snapshot.put("snapshot_lag_trading_days", 0L);
        snapshot.put("stock_snapshot_count", 12L);
        snapshot.put("etf_snapshot_count", 0L);
        snapshot.put("latest_stock_snapshot_count", 12L);
        snapshot.put("latest_etf_snapshot_count", 0L);
        snapshot.put("matured10_count", 0L);
        snapshot.put("pending5_count", 0L);
        snapshot.put("pending10_count", 0L);
        snapshot.put("pending20_count", 0L);
        when(jdbcTemplate.queryForList(anyString(), eq(QuantOpsHealthService.CLOSE_CONFIRMATION_JOB_CLASS)))
                .thenReturn(Collections.singletonList(job));
        when(jdbcTemplate.queryForList(anyString())).thenReturn(Collections.singletonList(snapshot));

        QuantMonitorOverviewVO.CandidateObservationHealth result = service.candidateObservation();

        assertEquals("CANDIDATE_COUNT_ABNORMAL", result.getStatus());
        assertEquals(12, result.getLatestStockSnapshotCount());
        assertEquals(0, result.getLatestEtfSnapshotCount());
        assertTrue(result.getMessage().contains("ETF 0 条"));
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
    void staleResearchForwardRunMustReportTradingDayLag() {
        Map<String, Object> row = new HashMap<>();
        row.put("forward_run_id", 14L);
        row.put("employee_id", 1L);
        row.put("baseline_validation_run_id", 31L);
        row.put("baseline_end_date", Date.valueOf("2026-08-28"));
        row.put("observation_end_date", Date.valueOf("2026-10-15"));
        row.put("latest_trade_date", Date.valueOf("2026-10-27"));
        row.put("lag_trading_days", 8L);
        row.put("available_date_count", 8L);
        row.put("checkpoint_status", "WAITING_20_DAYS");
        row.put("update_time", Timestamp.valueOf("2026-10-15 20:00:00"));
        when(jdbcTemplate.queryForList(anyString())).thenReturn(Collections.singletonList(row));

        QuantMonitorOverviewVO.ResearchForwardHealth result = service.researchForwardHealth();

        assertEquals("STALE", result.getStatus());
        assertEquals(8, result.getLagTradingDays());
        assertEquals(LocalDate.of(2026, 10, 27), result.getLatestTradeDate());
        assertTrue(result.getMessage().contains("落后最新日K 8 个交易日"));
    }

    @Test
    void currentResearchForwardRunMustKeepCheckpointVisible() {
        Map<String, Object> row = new HashMap<>();
        row.put("forward_run_id", 15L);
        row.put("employee_id", 1L);
        row.put("baseline_validation_run_id", 31L);
        row.put("baseline_end_date", Date.valueOf("2026-08-28"));
        row.put("observation_end_date", Date.valueOf("2026-10-27"));
        row.put("latest_trade_date", Date.valueOf("2026-10-27"));
        row.put("lag_trading_days", 0L);
        row.put("available_date_count", 20L);
        row.put("checkpoint_status", "CHECKPOINT_20_POSITIVE");
        row.put("update_time", Timestamp.valueOf("2026-10-27 20:00:00"));
        when(jdbcTemplate.queryForList(anyString())).thenReturn(Collections.singletonList(row));

        QuantMonitorOverviewVO.ResearchForwardHealth result = service.researchForwardHealth();

        assertEquals("CURRENT", result.getStatus());
        assertEquals("CHECKPOINT_20_POSITIVE", result.getCheckpointStatus());
        assertTrue(result.getMessage().contains("CHECKPOINT_20_POSITIVE"));
    }

    @Test
    void missingResearchForwardRunMustExplainHowToStartObservation() {
        when(jdbcTemplate.queryForList(anyString())).thenReturn(Collections.emptyList());

        QuantMonitorOverviewVO.ResearchForwardHealth result = service.researchForwardHealth();

        assertEquals("NOT_STARTED", result.getStatus());
        assertTrue(result.getMessage().contains("尚未运行"));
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
