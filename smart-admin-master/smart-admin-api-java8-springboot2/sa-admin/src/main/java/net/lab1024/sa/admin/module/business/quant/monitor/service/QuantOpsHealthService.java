package net.lab1024.sa.admin.module.business.quant.monitor.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantDataSourceHealthVO;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantMonitorOverviewVO;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 线上运维健康摘要。
 *
 * <p>这里刻意只做应用容器内能安全完成的探测：JVM、MySQL、Redis、AKShare 最近健康状态、最近同步记录。
 * Docker 容器、Nginx 静态入口和宿主机磁盘等需要在服务器执行 deploy/scripts/health-check.sh。</p>
 */
@Service
public class QuantOpsHealthService {

    @Resource
    private JdbcTemplate jdbcTemplate;

    @Resource
    private RedisConnectionFactory redisConnectionFactory;

    public QuantMonitorOverviewVO.OpsHealth build(List<QuantDataSourceHealthVO> dataSources) {
        QuantMonitorOverviewVO.OpsHealth ops = new QuantMonitorOverviewVO.OpsHealth();
        ops.setCheckedTime(LocalDateTime.now());
        ops.setRuntime(runtime());
        ops.getServices().add(backend());
        ops.getServices().add(mysql());
        ops.getServices().add(redis());
        ops.getServices().add(akshare(dataSources));
        ops.setLatestSync(latestSync());
        applyOverallStatus(ops);
        return ops;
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
        return service;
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
        vo.setUsedMemoryPct(max <= 0 ? BigDecimal.ZERO : BigDecimal.valueOf(used * 100.0 / max).setScale(2, RoundingMode.HALF_UP));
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
        if (suggestions.isEmpty()) {
            suggestions.add("应用内健康正常；若 PC/移动端打不开，请到服务器执行 bash scripts/health-check.sh 查看 Nginx 和 Docker 状态");
        }
        ops.setOverallStatus(status);
        ops.setSuggestions(suggestions);
    }

    private long toMb(long bytes) {
        return bytes / 1024 / 1024;
    }
}
