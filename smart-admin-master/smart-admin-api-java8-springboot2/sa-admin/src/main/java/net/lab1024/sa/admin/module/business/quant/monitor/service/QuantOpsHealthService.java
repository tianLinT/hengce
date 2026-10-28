package net.lab1024.sa.admin.module.business.quant.monitor.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantDataSourceHealthVO;
import net.lab1024.sa.admin.module.business.quant.market.config.AkshareMarketDataConfig;
import net.lab1024.sa.admin.module.business.quant.notification.config.PushPlusNotificationConfig;
import net.lab1024.sa.admin.module.business.quant.notification.dao.QuantPushNotificationDao;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushNotificationEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantMonitorOverviewVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Paths;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Map;
import java.util.HashMap;
import java.util.List;

/**
 * 线上运维健康摘要。
 *
 * <p>这里刻意只做应用容器内能安全完成的探测：JVM、MySQL、Redis、AKShare 最近健康状态、最近同步记录。
 * Docker 容器、Nginx 静态入口和宿主机磁盘等需要在服务器执行 deploy/scripts/health-check.sh。</p>
 */
@Service
public class QuantOpsHealthService {

    static final long DEFAULT_AKSHARE_STALE_MINUTES = 30L;
    static final long DEFAULT_FUTURE_TOLERANCE_MINUTES = 5L;
    static final int MAX_CANDIDATE_SNAPSHOT_LAG_TRADING_DAYS = 1;
    static final long CANDIDATE_JOB_TIMEOUT_MINUTES = 30L;
    static final String CLOSE_CONFIRMATION_JOB_CLASS =
            "net.lab1024.sa.admin.module.business.quant.decision.job.QuantDailyCloseConfirmationJob";

    @Resource
    private JdbcTemplate jdbcTemplate;

    @Resource
    private RedisConnectionFactory redisConnectionFactory;

    @Resource
    private AkshareMarketDataConfig akshareMarketDataConfig;

    @Resource
    private PushPlusNotificationConfig pushPlusNotificationConfig;

    @Resource
    private QuantPushNotificationDao pushNotificationDao;

    public QuantMonitorOverviewVO.OpsHealth build(List<QuantDataSourceHealthVO> dataSources) {
        QuantMonitorOverviewVO.OpsHealth ops = new QuantMonitorOverviewVO.OpsHealth();
        ops.setCheckedTime(LocalDateTime.now());
        ops.setRuntime(runtime());
        ops.getServices().add(backend());
        ops.getServices().add(mysql());
        ops.getServices().add(redis());
        ops.getServices().add(akshare(dataSources));
        ops.getServices().add(pushPlus());
        ops.setLatestSync(latestSync());
        ops.setCandidateObservation(candidateObservation());
        ops.setResearchForward(researchForwardHealth());
        applyOverallStatus(ops);
        return ops;
    }

    /**
     * 读取 SQL 升级脚本的执行台账。该查询必须是只读的，且不能因为旧环境尚未执行建表 SQL
     * 而阻断运行监控总览。
     */
    QuantMonitorOverviewVO.SqlUpgradeLedger sqlUpgradeLedger() {
        QuantMonitorOverviewVO.SqlUpgradeLedger ledger = new QuantMonitorOverviewVO.SqlUpgradeLedger();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT record_id, script_name, script_checksum, upgrade_version, execute_status, "
                            + "operator_name, host_name, start_time, finish_time, duration_millis, message "
                            + "FROM t_quant_sql_upgrade_record "
                            + "ORDER BY COALESCE(finish_time, start_time) DESC, record_id DESC LIMIT 50");
            for (Map<String, Object> row : rows) {
                QuantMonitorOverviewVO.SqlUpgradeRecord record = new QuantMonitorOverviewVO.SqlUpgradeRecord();
                record.setRecordId(longValue(row.get("record_id")));
                record.setScriptName(text(row.get("script_name")));
                record.setScriptChecksum(text(row.get("script_checksum")));
                record.setUpgradeVersion(text(row.get("upgrade_version")));
                record.setExecuteStatus(text(row.get("execute_status")));
                record.setOperatorName(text(row.get("operator_name")));
                record.setHostName(text(row.get("host_name")));
                record.setStartTime(localDateTime(row.get("start_time")));
                record.setFinishTime(localDateTime(row.get("finish_time")));
                record.setDurationMillis(longValue(row.get("duration_millis")));
                record.setMessage(text(row.get("message")));
                ledger.getRecords().add(record);
            }
            ledger.setStorageAvailable(true);
            ledger.setMessage(rows.isEmpty() ? "尚未记录 SQL 升级执行" : "最近 50 条 SQL 升级记录");
        } catch (DataAccessException exception) {
            ledger.setStorageAvailable(false);
            ledger.setMessage("SQL 升级台账不可用：请先执行升级记录建表 SQL（" + exception.getClass().getSimpleName() + "）");
        }
        return ledger;
    }

    QuantMonitorOverviewVO.CandidateObservationHealth candidateObservation() {
        QuantMonitorOverviewVO.CandidateObservationHealth health =
                new QuantMonitorOverviewVO.CandidateObservationHealth();
        try {
            List<Map<String, Object>> jobs = jdbcTemplate.queryForList(
                    "SELECT job_id, enabled_flag, trigger_value, last_execute_time FROM t_smart_job "
                            + "WHERE BINARY job_class = BINARY ? ORDER BY enabled_flag DESC, job_id LIMIT 1",
                    CLOSE_CONFIRMATION_JOB_CLASS);
            if (!jobs.isEmpty()) {
                Map<String, Object> job = jobs.get(0);
                health.setJobRegistered(true);
                health.setJobEnabled(number(job.get("enabled_flag")) > 0);
                health.setTriggerValue(text(job.get("trigger_value")));
                health.setLastExecuteTime(localDateTime(job.get("last_execute_time")));
                int jobId = number(job.get("job_id"));
                if (jobId > 0) {
                    List<Map<String, Object>> logs = jdbcTemplate.queryForList(
                            "SELECT success_flag, execute_start_time, execute_end_time, execute_time_millis, execute_result "
                                    + "FROM t_smart_job_log WHERE job_id=? "
                                    + "ORDER BY execute_start_time DESC, log_id DESC LIMIT 10",
                            jobId);
                    if (!logs.isEmpty()) {
                        Map<String, Object> log = logs.get(0);
                        String result = text(log.get("execute_result"));
                        LocalDateTime startTime = localDateTime(log.get("execute_start_time"));
                        boolean running = isRunningLog(log, result);
                        health.setJobRunning(running);
                        if (running && startTime != null) {
                            long runningMinutes = Math.max(0L, Duration.between(startTime, LocalDateTime.now()).toMinutes());
                            health.setRunningDurationMinutes(runningMinutes);
                            health.setRunTimedOut(runningMinutes > CANDIDATE_JOB_TIMEOUT_MINUTES);
                        }
                        if (!running) {
                            health.setLastRunSuccess(isSuccessfulRun(log, result));
                        }
                        LocalDateTime endTime = localDateTime(log.get("execute_end_time"));
                        health.setLastRunTime(endTime == null
                                ? startTime : endTime);
                        health.setLastRunResult(running ? "执行中" : result);
                        health.setConsecutiveFailureCount(consecutiveFailures(logs));
                    }
                }
            }

            List<Map<String, Object>> snapshots = jdbcTemplate.queryForList(
                    "SELECT snapshot_stats.*, calendar_stats.latest_trade_date, "
                            + "COALESCE((SELECT COUNT(*) FROM t_quant_candidate_rank_snapshot latest_stock "
                            + "WHERE latest_stock.owner_id=0 AND latest_stock.selected_flag=1 "
                            + "AND latest_stock.security_type='STOCK' "
                            + "AND latest_stock.quote_date=snapshot_stats.latest_snapshot_date),0) latest_stock_snapshot_count, "
                            + "COALESCE((SELECT COUNT(*) FROM t_quant_candidate_rank_snapshot latest_etf "
                            + "WHERE latest_etf.owner_id=0 AND latest_etf.selected_flag=1 "
                            + "AND latest_etf.security_type='ETF' "
                            + "AND latest_etf.quote_date=snapshot_stats.latest_snapshot_date),0) latest_etf_snapshot_count, "
                            + "COALESCE((SELECT COUNT(*) FROM t_quant_trade_calendar lag_calendar "
                            + "WHERE lag_calendar.market='CN' AND lag_calendar.trading_day_flag=1 "
                            + "AND lag_calendar.trade_date > snapshot_stats.latest_snapshot_date "
                            + "AND lag_calendar.trade_date <= calendar_stats.latest_trade_date),0) snapshot_lag_trading_days, "
                            + "COALESCE((SELECT COUNT(*) FROM t_quant_candidate_rank_snapshot pending "
                            + "WHERE pending.owner_id=0 AND pending.selected_flag=1 "
                            + "AND pending.forward_5_return_pct IS NULL "
                            + "AND pending.quote_date <= calendar_stats.due_5_date),0) pending5_count, "
                            + "COALESCE((SELECT COUNT(*) FROM t_quant_candidate_rank_snapshot pending "
                            + "WHERE pending.owner_id=0 AND pending.selected_flag=1 "
                            + "AND pending.forward_10_return_pct IS NULL "
                            + "AND pending.quote_date <= calendar_stats.due_10_date),0) pending10_count, "
                            + "COALESCE((SELECT COUNT(*) FROM t_quant_candidate_rank_snapshot pending "
                            + "WHERE pending.owner_id=0 AND pending.selected_flag=1 "
                            + "AND pending.forward_20_return_pct IS NULL "
                            + "AND pending.quote_date <= calendar_stats.due_20_date),0) pending20_count "
                            + "FROM (SELECT COUNT(DISTINCT quote_date) snapshot_day_count, "
                            + "MAX(quote_date) latest_snapshot_date, "
                            + "COALESCE(SUM(CASE WHEN security_type='STOCK' THEN 1 ELSE 0 END),0) stock_snapshot_count, "
                            + "COALESCE(SUM(CASE WHEN security_type='ETF' THEN 1 ELSE 0 END),0) etf_snapshot_count, "
                            + "COALESCE(SUM(CASE WHEN forward_10_return_pct IS NOT NULL "
                            + "AND forward_10_benchmark_pct IS NOT NULL AND forward_10_excess_pct IS NOT NULL "
                            + "THEN 1 ELSE 0 END),0) matured10_count "
                            + "FROM t_quant_candidate_rank_snapshot WHERE owner_id=0 AND selected_flag=1) snapshot_stats "
                            + "CROSS JOIN (SELECT latest.latest_trade_date, "
                            + "(SELECT trade_date FROM t_quant_trade_calendar WHERE market='CN' AND trading_day_flag=1 "
                            + "AND trade_date <= latest.latest_trade_date ORDER BY trade_date DESC LIMIT 5,1) due_5_date, "
                            + "(SELECT trade_date FROM t_quant_trade_calendar WHERE market='CN' AND trading_day_flag=1 "
                            + "AND trade_date <= latest.latest_trade_date ORDER BY trade_date DESC LIMIT 10,1) due_10_date, "
                            + "(SELECT trade_date FROM t_quant_trade_calendar WHERE market='CN' AND trading_day_flag=1 "
                            + "AND trade_date <= latest.latest_trade_date ORDER BY trade_date DESC LIMIT 20,1) due_20_date "
                            + "FROM (SELECT MAX(trade_date) latest_trade_date FROM t_quant_daily_quote "
                            + "WHERE adjust_type='forward') latest) calendar_stats");
            if (!snapshots.isEmpty()) {
                Map<String, Object> snapshot = snapshots.get(0);
                health.setSnapshotDayCount(number(snapshot.get("snapshot_day_count")));
                health.setLatestSnapshotDate(localDate(snapshot.get("latest_snapshot_date")));
                health.setLatestTradeDate(localDate(snapshot.get("latest_trade_date")));
                health.setSnapshotLagTradingDays(number(snapshot.get("snapshot_lag_trading_days")));
                health.setStockSnapshotCount(number(snapshot.get("stock_snapshot_count")));
                health.setEtfSnapshotCount(number(snapshot.get("etf_snapshot_count")));
                health.setLatestStockSnapshotCount(number(snapshot.get("latest_stock_snapshot_count")));
                health.setLatestEtfSnapshotCount(number(snapshot.get("latest_etf_snapshot_count")));
                health.setMatured10Count(number(snapshot.get("matured10_count")));
                health.setPending5Count(number(snapshot.get("pending5_count")));
                health.setPending10Count(number(snapshot.get("pending10_count")));
                health.setPending20Count(number(snapshot.get("pending20_count")));
            }
            int total = health.getStockSnapshotCount() + health.getEtfSnapshotCount();
            health.setObservationStarted(total > 0);
            if (!Boolean.TRUE.equals(health.getJobRegistered())) {
                health.setStatus("JOB_MISSING");
                health.setMessage("收盘确认任务尚未注册，请执行20260908任务升级SQL。");
            } else if (!Boolean.TRUE.equals(health.getJobEnabled())) {
                health.setStatus("JOB_DISABLED");
                health.setMessage("收盘确认任务已注册但未启用，真实候选不会自动积累。");
            } else if (Boolean.TRUE.equals(health.getRunTimedOut())) {
                health.setStatus("JOB_TIMEOUT");
                health.setMessage("收盘确认任务已运行 " + health.getRunningDurationMinutes()
                        + " 分钟，超过 " + CANDIDATE_JOB_TIMEOUT_MINUTES + " 分钟阈值，请检查任务线程和外部数据源。");
            } else if (Boolean.TRUE.equals(health.getJobRunning())) {
                health.setStatus("JOB_RUNNING");
                health.setMessage("收盘确认任务正在执行，已运行 " + health.getRunningDurationMinutes() + " 分钟。");
            } else if (Boolean.FALSE.equals(health.getLastRunSuccess())) {
                health.setStatus("JOB_FAILED");
                health.setMessage("收盘确认任务已连续失败 " + health.getConsecutiveFailureCount() + " 次：" + fallbackText(
                        health.getLastRunResult(), "未返回失败原因"));
            } else if (total == 0) {
                health.setStatus("WAITING_SNAPSHOT");
                health.setMessage("任务已启用，等待完整日K后生成首个正式候选快照。");
            } else if (health.getSnapshotLagTradingDays() > MAX_CANDIDATE_SNAPSHOT_LAG_TRADING_DAYS) {
                health.setStatus("SNAPSHOT_STALE");
                health.setMessage("正式候选快照已落后最新日K " + health.getSnapshotLagTradingDays()
                        + " 个交易日，请检查收盘确认任务。");
            } else if (health.getLatestStockSnapshotCount() == 0 || health.getLatestEtfSnapshotCount() == 0) {
                health.setStatus("CANDIDATE_COUNT_ABNORMAL");
                health.setMessage("最近快照候选数量异常：股票 " + health.getLatestStockSnapshotCount()
                        + " 条、ETF " + health.getLatestEtfSnapshotCount() + " 条，请检查扫描门槛和分类型写入结果。");
            } else if (health.getPending5Count() + health.getPending10Count() + health.getPending20Count() > 0) {
                health.setStatus("OUTCOME_BACKLOG");
                health.setMessage("已有到期结果尚未回填：T+5 " + health.getPending5Count()
                        + " 条、T+10 " + health.getPending10Count()
                        + " 条、T+20 " + health.getPending20Count() + " 条。");
            } else {
                health.setStatus("READY");
                health.setMessage("真实候选观察已启动，继续等待5/10/20交易日结果成熟。");
            }
        } catch (DataAccessException exception) {
            health.setStatus("STORAGE_UNAVAILABLE");
            health.setMessage("候选观察状态读取失败：" + exception.getClass().getSimpleName());
        }
        return health;
    }

    QuantMonitorOverviewVO.ResearchForwardHealth researchForwardHealth() {
        QuantMonitorOverviewVO.ResearchForwardHealth health = new QuantMonitorOverviewVO.ResearchForwardHealth();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT latest_run.*, latest_quote.latest_trade_date, "
                            + "COALESCE((SELECT COUNT(*) FROM t_quant_trade_calendar lag_calendar "
                            + "WHERE lag_calendar.market='CN' AND lag_calendar.trading_day_flag=1 "
                            + "AND lag_calendar.trade_date > latest_run.observation_end_date "
                            + "AND lag_calendar.trade_date <= latest_quote.latest_trade_date),0) lag_trading_days "
                            + "FROM (SELECT forward_run_id, employee_id, baseline_validation_run_id, "
                            + "baseline_end_date, observation_end_date, available_date_count, checkpoint_status, update_time "
                            + "FROM t_quant_research_forward_run "
                            + "ORDER BY update_time DESC, forward_run_id DESC LIMIT 1) latest_run "
                            + "CROSS JOIN (SELECT MAX(trade_date) latest_trade_date FROM t_quant_daily_quote "
                            + "WHERE adjust_type='forward') latest_quote");
            if (rows.isEmpty()) {
                health.setStatus("NOT_STARTED");
                health.setMessage("尚未运行冻结研究冠军前向检查。");
                return health;
            }
            Map<String, Object> row = rows.get(0);
            health.setForwardRunId(longValue(row.get("forward_run_id")));
            health.setEmployeeId(longValue(row.get("employee_id")));
            health.setBaselineValidationRunId(longValue(row.get("baseline_validation_run_id")));
            health.setBaselineEndDate(localDate(row.get("baseline_end_date")));
            health.setObservationEndDate(localDate(row.get("observation_end_date")));
            health.setLatestTradeDate(localDate(row.get("latest_trade_date")));
            health.setLagTradingDays(number(row.get("lag_trading_days")));
            health.setAvailableDateCount(number(row.get("available_date_count")));
            health.setCheckpointStatus(text(row.get("checkpoint_status")));
            health.setUpdateTime(localDateTime(row.get("update_time")));
            if (health.getLagTradingDays() > MAX_CANDIDATE_SNAPSHOT_LAG_TRADING_DAYS) {
                health.setStatus("STALE");
                health.setMessage("冻结冠军前向检查已落后最新日K " + health.getLagTradingDays()
                        + " 个交易日，请重新运行检查后再判断20/40/60日门禁。");
            } else {
                health.setStatus("CURRENT");
                health.setMessage("冻结冠军前向检查与最新日K同步，当前检查点："
                        + fallbackText(health.getCheckpointStatus(), "未返回状态") + "。");
            }
        } catch (DataAccessException exception) {
            health.setStatus("STORAGE_UNAVAILABLE");
            health.setMessage("冻结冠军前向检查状态读取失败：" + exception.getClass().getSimpleName());
        }
        return health;
    }

    private boolean isCandidateGenerationFailure(String result) {
        if (result == null) {
            return false;
        }
        return result.contains("未生成候选")
                || result.contains("连续2次未成功")
                || result.contains("无法获取当前登录用户");
    }

    private boolean isRunningLog(Map<String, Object> log, String result) {
        return (result == null || result.trim().isEmpty())
                && longValue(log.get("execute_time_millis")) != null
                && longValue(log.get("execute_time_millis")) == 0L;
    }

    private boolean isSuccessfulRun(Map<String, Object> log, String result) {
        return number(log.get("success_flag")) > 0 && !isCandidateGenerationFailure(result);
    }

    private int consecutiveFailures(List<Map<String, Object>> logs) {
        int failures = 0;
        for (Map<String, Object> log : logs) {
            String result = text(log.get("execute_result"));
            if (isRunningLog(log, result)) {
                continue;
            }
            if (isSuccessfulRun(log, result)) {
                break;
            }
            failures++;
        }
        return failures;
    }

    private String fallbackText(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value;
    }

    private QuantMonitorOverviewVO.ServiceHealth backend() {
        QuantMonitorOverviewVO.ServiceHealth service = new QuantMonitorOverviewVO.ServiceHealth();
        service.setServiceCode("BACKEND");
        service.setServiceName("Java后端");
        service.setStatus("UP");
        service.setLatencyMillis(0L);
        service.setLastCheckTime(LocalDateTime.now());
        service.setMessage("当前接口可响应，后端进程运行中");
        return service;
    }

    private QuantMonitorOverviewVO.ServiceHealth mysql() {
        QuantMonitorOverviewVO.ServiceHealth service = new QuantMonitorOverviewVO.ServiceHealth();
        service.setServiceCode("MYSQL");
        service.setServiceName("MySQL数据库");
        long start = System.currentTimeMillis();
        service.setLastCheckTime(LocalDateTime.now());
        try {
            Integer value = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            service.setStatus(Integer.valueOf(1).equals(value) ? "UP" : "DOWN");
            service.setMessage("数据库连接正常");
        } catch (DataAccessException exception) {
            service.setStatus("DOWN");
            service.setMessage("数据库连接失败：" + exception.getClass().getSimpleName());
        }
        service.setLatencyMillis(System.currentTimeMillis() - start);
        return service;
    }

    private QuantMonitorOverviewVO.ServiceHealth redis() {
        QuantMonitorOverviewVO.ServiceHealth service = new QuantMonitorOverviewVO.ServiceHealth();
        service.setServiceCode("REDIS");
        service.setServiceName("Redis缓存");
        long start = System.currentTimeMillis();
        service.setLastCheckTime(LocalDateTime.now());
        RedisConnection connection = null;
        try {
            connection = redisConnectionFactory.getConnection();
            String pong = connection.ping();
            service.setStatus("PONG".equalsIgnoreCase(pong) ? "UP" : "UNKNOWN");
            service.setMessage("Redis响应：" + pong);
        } catch (RedisConnectionFailureException exception) {
            service.setStatus("DOWN");
            service.setMessage("Redis连接失败：" + exception.getClass().getSimpleName());
        } catch (RuntimeException exception) {
            service.setStatus("DOWN");
            service.setMessage("Redis探测异常：" + exception.getClass().getSimpleName());
        } finally {
            if (connection != null) {
                try { connection.close(); } catch (RuntimeException ignored) {}
            }
        }
        service.setLatencyMillis(System.currentTimeMillis() - start);
        return service;
    }

    private QuantMonitorOverviewVO.ServiceHealth akshare(List<QuantDataSourceHealthVO> dataSources) {
        QuantMonitorOverviewVO.ServiceHealth service = new QuantMonitorOverviewVO.ServiceHealth();
        service.setServiceCode("AKSHARE");
        service.setServiceName("AKShare行情服务");
        service.setLastCheckTime(LocalDateTime.now());
        QuantDataSourceHealthVO source = null;
        if (dataSources != null) {
            for (QuantDataSourceHealthVO item : dataSources) {
                if ("AKSHARE".equalsIgnoreCase(item.getSourceCode())) {
                    source = item;
                    break;
                }
            }
        }
        if (source == null) {
            service.setStatus("UNKNOWN");
            service.setMessage("尚未产生 AKShare 健康快照");
            return service;
        }
        service.setStatus(source.getStatus());
        service.setLatencyMillis(source.getLastLatencyMillis());
        service.setLastCheckTime(source.getLastCheckTime());
        if (source.getLastError() != null && !source.getLastError().isEmpty()) {
            service.setMessage(source.getLastOperation() + "失败：" + source.getLastError());
        } else {
            service.setMessage(source.getNote());
        }
        LocalDateTime now = LocalDateTime.now();
        if (isTooFarInFuture(source, now)) {
            service.setStatus("UNKNOWN");
            service.setMessage("AKShare 健康快照时间晚于Java服务器超过" + futureToleranceMinutes()
                    + "分钟，请先校准服务时钟");
        } else if (isStale(source, now)) {
            service.setStatus("UNKNOWN");
            service.setMessage("AKShare 健康快照已超过" + staleMinutes()
                    + "分钟未更新，禁止把旧状态当作可用行情");
        }
        return service;
    }

    /**
     * PushPlus 探针只检查后端配置和最近通知审计，不主动发送测试消息。
     * 这样刷新运行监控不会产生外部副作用，也能区分“未配置”和“最近发送失败”。
     */
    private QuantMonitorOverviewVO.ServiceHealth pushPlus() {
        QuantMonitorOverviewVO.ServiceHealth service = new QuantMonitorOverviewVO.ServiceHealth();
        service.setServiceCode("PUSHPLUS");
        service.setServiceName("PushPlus通知");
        service.setLastCheckTime(LocalDateTime.now());
        if (pushPlusNotificationConfig == null || !pushPlusNotificationConfig.isEnabled()) {
            service.setStatus("DISABLED");
            service.setMessage("PushPlus提醒未启用");
            return service;
        }
        String profile = pushPlusNotificationConfig.primaryProfile();
        if (!pushPlusNotificationConfig.isProfileConfigured(profile)) {
            service.setStatus("DOWN");
            service.setMessage("PushPlus已启用但未配置" + profile + "发送Token");
            return service;
        }
        long start = System.currentTimeMillis();
        try {
            QuantPushNotificationEntity latest = pushNotificationDao.selectOne(new LambdaQueryWrapper<QuantPushNotificationEntity>()
                    .orderByDesc(QuantPushNotificationEntity::getCreateTime)
                    .last("LIMIT 1"));
            service.setLatencyMillis(System.currentTimeMillis() - start);
            if (latest == null) {
                service.setStatus("UNKNOWN");
                service.setMessage("PushPlus配置完成，尚无通知审计记录");
            } else if ("SENT".equalsIgnoreCase(latest.getStatus())) {
                service.setStatus("UP");
                service.setLastCheckTime(latest.getSentTime() == null ? latest.getCreateTime() : latest.getSentTime());
                service.setMessage("最近通知已发送成功");
            } else if ("PENDING".equalsIgnoreCase(latest.getStatus())) {
                service.setStatus("DEGRADED");
                service.setMessage("最近通知仍在等待发送或重试");
            } else {
                service.setStatus("DEGRADED");
                service.setMessage("最近通知状态：" + latest.getStatus());
            }
        } catch (DataAccessException exception) {
            service.setStatus("UNKNOWN");
            service.setMessage("PushPlus通知审计表不可用：" + exception.getClass().getSimpleName());
        }
        return service;
    }

    boolean isStale(QuantDataSourceHealthVO source, LocalDateTime now) {
        if (source == null || source.getLastCheckTime() == null || now == null) return true;
        if (isTooFarInFuture(source, now)) return true;
        if (source.getLastCheckTime().isAfter(now)) return false;
        return Duration.between(source.getLastCheckTime(), now)
                .compareTo(Duration.ofMinutes(staleMinutes())) > 0;
    }

    boolean isTooFarInFuture(QuantDataSourceHealthVO source, LocalDateTime now) {
        if (source == null || source.getLastCheckTime() == null || now == null) return false;
        return source.getLastCheckTime().isAfter(now.plusMinutes(futureToleranceMinutes()));
    }

    long staleMinutes() {
        return akshareMarketDataConfig == null ? DEFAULT_AKSHARE_STALE_MINUTES
                : Math.max(1L, akshareMarketDataConfig.getHealthSnapshotStaleMinutes());
    }

    long futureToleranceMinutes() {
        return akshareMarketDataConfig == null ? DEFAULT_FUTURE_TOLERANCE_MINUTES
                : Math.max(0L, akshareMarketDataConfig.getHealthSnapshotFutureToleranceMinutes());
    }

    private QuantMonitorOverviewVO.RuntimeHealth runtime() {
        Runtime runtime = Runtime.getRuntime();
        long max = runtime.maxMemory();
        long total = runtime.totalMemory();
        long free = runtime.freeMemory();
        long used = total - free;
        QuantMonitorOverviewVO.RuntimeHealth vo = new QuantMonitorOverviewVO.RuntimeHealth();
        vo.setAvailableProcessors(runtime.availableProcessors());
        vo.setMaxMemoryMb(toMb(max));
        vo.setTotalMemoryMb(toMb(total));
        vo.setFreeMemoryMb(toMb(free));
        vo.setUsedMemoryMb(toMb(used));
        vo.setUsedMemoryPct(percent(used, max));

        populateFromOperatingSystemBean(vo);
        populateFromProc(vo);
        if (vo.getSystemTotalMemoryMb() == null || vo.getSystemTotalMemoryMb() <= 0) {
            vo.setSystemUsedMemoryMb(toMb(used));
            vo.setSystemTotalMemoryMb(toMb(max));
            vo.setSystemFreeMemoryMb(toMb(Math.max(0L, max - used)));
            vo.setSystemUsedMemoryPct(vo.getUsedMemoryPct());
            vo.setSystemMetricSource("JVM_FALLBACK");
        }
        return vo;
    }

    private QuantMonitorOverviewVO.SyncSummary latestSync() {
        try {
            return jdbcTemplate.query("SELECT sync_record_id, sync_type, sync_status, request_count, success_count, fail_count, message, start_time, finish_time " +
                            "FROM t_quant_sync_record ORDER BY sync_record_id DESC LIMIT 1",
                    rs -> rs.next() ? mapSync(rs) : new QuantMonitorOverviewVO.SyncSummary());
        } catch (DataAccessException exception) {
            QuantMonitorOverviewVO.SyncSummary summary = new QuantMonitorOverviewVO.SyncSummary();
            summary.setSyncStatus("UNKNOWN");
            summary.setMessage("同步记录读取失败：" + exception.getClass().getSimpleName());
            return summary;
        }
    }

    private QuantMonitorOverviewVO.SyncSummary mapSync(ResultSet rs) throws SQLException {
        QuantMonitorOverviewVO.SyncSummary summary = new QuantMonitorOverviewVO.SyncSummary();
        summary.setSyncRecordId(rs.getLong("sync_record_id"));
        summary.setSyncType(rs.getString("sync_type"));
        summary.setSyncStatus(rs.getString("sync_status"));
        summary.setRequestCount(rs.getInt("request_count"));
        summary.setSuccessCount(rs.getInt("success_count"));
        summary.setFailCount(rs.getInt("fail_count"));
        summary.setMessage(rs.getString("message"));
        if (rs.getTimestamp("start_time") != null) {
            summary.setStartTime(rs.getTimestamp("start_time").toLocalDateTime());
        }
        if (rs.getTimestamp("finish_time") != null) {
            summary.setFinishTime(rs.getTimestamp("finish_time").toLocalDateTime());
        }
        if (summary.getStartTime() != null && summary.getFinishTime() != null) {
            summary.setDurationMillis(Duration.between(summary.getStartTime(), summary.getFinishTime()).toMillis());
        }
        return summary;
    }

    private void applyOverallStatus(QuantMonitorOverviewVO.OpsHealth ops) {
        List<String> suggestions = new ArrayList<>();
        String status = "UP";
        for (QuantMonitorOverviewVO.ServiceHealth service : ops.getServices()) {
            if ("DOWN".equalsIgnoreCase(service.getStatus()) || "CIRCUIT_OPEN".equalsIgnoreCase(service.getStatus())) {
                status = "DOWN";
                suggestions.add(service.getServiceName() + "异常：" + service.getMessage());
            } else if (("UNKNOWN".equalsIgnoreCase(service.getStatus()) || "HALF_OPEN".equalsIgnoreCase(service.getStatus())) && !"DOWN".equals(status)) {
                status = "DEGRADED";
            }
        }
        if (ops.getRuntime().getUsedMemoryPct().compareTo(BigDecimal.valueOf(85)) >= 0) {
            status = "DEGRADED";
            suggestions.add("JVM内存使用率较高，建议观察 backend 日志或重启后端");
        }
        QuantMonitorOverviewVO.SyncSummary sync = ops.getLatestSync();
        if ("FAILED".equalsIgnoreCase(sync.getSyncStatus())) {
            status = "DEGRADED";
            suggestions.add("最近同步任务失败：" + sync.getMessage());
        }
        QuantMonitorOverviewVO.CandidateObservationHealth observation = ops.getCandidateObservation();
        if (observation != null && !"READY".equals(observation.getStatus())) {
            if (!"DOWN".equals(status)) status = "DEGRADED";
            suggestions.add(observation.getMessage());
        }
        QuantMonitorOverviewVO.ResearchForwardHealth researchForward = ops.getResearchForward();
        if (researchForward != null && !"CURRENT".equals(researchForward.getStatus())) {
            if (!"DOWN".equals(status)) status = "DEGRADED";
            suggestions.add(researchForward.getMessage());
        }
        if (suggestions.isEmpty()) {
            suggestions.add("应用内健康正常；若 PC/移动端打不开，请到服务器执行 bash scripts/health-check.sh 查看 Nginx 和 Docker 状态");
        }
        ops.setOverallStatus(status);
        ops.setSuggestions(suggestions);
    }

    private void populateFromOperatingSystemBean(QuantMonitorOverviewVO.RuntimeHealth vo) {
        java.lang.management.OperatingSystemMXBean osBean = java.lang.management.ManagementFactory.getOperatingSystemMXBean();
        if (!(osBean instanceof com.sun.management.OperatingSystemMXBean)) {
            return;
        }
        com.sun.management.OperatingSystemMXBean systemBean = (com.sun.management.OperatingSystemMXBean) osBean;
        vo.setSystemCpuLoadPct(loadPercent(systemBean.getSystemCpuLoad()));
        vo.setProcessCpuLoadPct(loadPercent(systemBean.getProcessCpuLoad()));
        long systemTotal = systemBean.getTotalPhysicalMemorySize();
        long systemFree = systemBean.getFreePhysicalMemorySize();
        if (systemTotal > 0) {
            long systemUsed = Math.max(0L, systemTotal - systemFree);
            vo.setSystemTotalMemoryMb(toMb(systemTotal));
            vo.setSystemFreeMemoryMb(toMb(systemFree));
            vo.setSystemUsedMemoryMb(toMb(systemUsed));
            vo.setSystemUsedMemoryPct(percent(systemUsed, systemTotal));
            vo.setSystemMetricSource("JVM_OS_MXBEAN");
        }
    }

    /**
     * Java 8 在 Docker/云主机里经常拿不到宿主机 CPU/内存，Linux 环境下优先用 /proc 读取真实线上服务器指标。
     * /proc/stat 通过两次快照计算真实 CPU 使用率；/proc/meminfo 用 MemAvailable 更接近系统实际可用内存。
     */
    private void populateFromProc(QuantMonitorOverviewVO.RuntimeHealth vo) {
        boolean collected = false;
        BigDecimal cpuLoad = readProcCpuLoadPct();
        if (cpuLoad != null) {
            vo.setSystemCpuLoadPct(cpuLoad);
            collected = true;
        }
        ProcMemory memory = readProcMemory();
        if (memory != null && memory.totalBytes > 0) {
            vo.setSystemTotalMemoryMb(toMb(memory.totalBytes));
            vo.setSystemFreeMemoryMb(toMb(memory.availableBytes));
            long usedBytes = Math.max(0L, memory.totalBytes - memory.availableBytes);
            vo.setSystemUsedMemoryMb(toMb(usedBytes));
            vo.setSystemUsedMemoryPct(percent(usedBytes, memory.totalBytes));
            collected = true;
        }
        if (collected) {
            vo.setSystemMetricSource("LINUX_PROC");
        }
    }

    private BigDecimal readProcCpuLoadPct() {
        CpuSnapshot first = readProcCpuSnapshot();
        if (first == null) {
            return null;
        }
        try {
            Thread.sleep(120L);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return null;
        }
        CpuSnapshot second = readProcCpuSnapshot();
        if (second == null) {
            return null;
        }
        long totalDiff = second.total - first.total;
        long idleDiff = second.idle - first.idle;
        if (totalDiff <= 0) {
            return null;
        }
        double usage = Math.max(0D, Math.min(100D, (totalDiff - idleDiff) * 100.0 / totalDiff));
        return BigDecimal.valueOf(usage).setScale(2, RoundingMode.HALF_UP);
    }

    private CpuSnapshot readProcCpuSnapshot() {
        try {
            List<String> lines = Files.readAllLines(Paths.get("/proc/stat"), StandardCharsets.UTF_8);
            if (lines.isEmpty() || !lines.get(0).startsWith("cpu ")) {
                return null;
            }
            String[] parts = lines.get(0).trim().split("\\s+");
            if (parts.length < 5) {
                return null;
            }
            long user = parseLong(parts[1]);
            long nice = parseLong(parts[2]);
            long system = parseLong(parts[3]);
            long idle = parseLong(parts[4]);
            long iowait = parts.length > 5 ? parseLong(parts[5]) : 0L;
            long irq = parts.length > 6 ? parseLong(parts[6]) : 0L;
            long softirq = parts.length > 7 ? parseLong(parts[7]) : 0L;
            long steal = parts.length > 8 ? parseLong(parts[8]) : 0L;
            long idleAll = idle + iowait;
            long total = user + nice + system + idle + iowait + irq + softirq + steal;
            return new CpuSnapshot(total, idleAll);
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    private ProcMemory readProcMemory() {
        try {
            List<String> lines = Files.readAllLines(Paths.get("/proc/meminfo"), StandardCharsets.UTF_8);
            Map<String, Long> values = new HashMap<>();
            for (String line : lines) {
                int colonIndex = line.indexOf(':');
                if (colonIndex <= 0) {
                    continue;
                }
                String key = line.substring(0, colonIndex);
                String[] parts = line.substring(colonIndex + 1).trim().split("\\s+");
                if (parts.length > 0) {
                    values.put(key, parseLong(parts[0]) * 1024L);
                }
            }
            long total = values.getOrDefault("MemTotal", 0L);
            long available = values.getOrDefault("MemAvailable", 0L);
            if (available <= 0) {
                available = values.getOrDefault("MemFree", 0L) + values.getOrDefault("Buffers", 0L) + values.getOrDefault("Cached", 0L);
            }
            return total > 0 ? new ProcMemory(total, Math.max(0L, Math.min(total, available))) : null;
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    private long parseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            return 0L;
        }
    }

    private BigDecimal percent(long used, long total) {
        return total <= 0 ? BigDecimal.ZERO : BigDecimal.valueOf(used * 100.0 / total).setScale(2, RoundingMode.HALF_UP);
    }

    private int number(Object value) {
        if (value instanceof Boolean) return Boolean.TRUE.equals(value) ? 1 : 0;
        return value instanceof Number ? ((Number) value).intValue() : 0;
    }

    private Long longValue(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : null;
    }

    private String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private LocalDate localDate(Object value) {
        if (value instanceof LocalDate) return (LocalDate) value;
        if (value instanceof java.sql.Date) return ((java.sql.Date) value).toLocalDate();
        return null;
    }

    private LocalDateTime localDateTime(Object value) {
        if (value instanceof LocalDateTime) return (LocalDateTime) value;
        if (value instanceof java.sql.Timestamp) return ((java.sql.Timestamp) value).toLocalDateTime();
        return null;
    }

    private BigDecimal loadPercent(double load) {
        return load < 0 ? null : BigDecimal.valueOf(load * 100.0).setScale(2, RoundingMode.HALF_UP);
    }

    private long toMb(long bytes) {
        return bytes <= 0 ? 0 : bytes / 1024 / 1024;
    }

    private static class CpuSnapshot {
        private final long total;
        private final long idle;

        private CpuSnapshot(long total, long idle) {
            this.total = total;
            this.idle = idle;
        }
    }

    private static class ProcMemory {
        private final long totalBytes;
        private final long availableBytes;

        private ProcMemory(long totalBytes, long availableBytes) {
            this.totalBytes = totalBytes;
            this.availableBytes = availableBytes;
        }
    }
}
