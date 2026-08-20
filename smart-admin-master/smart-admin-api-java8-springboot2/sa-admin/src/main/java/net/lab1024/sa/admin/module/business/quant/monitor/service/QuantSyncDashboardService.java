package net.lab1024.sa.admin.module.business.quant.monitor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantKlineSyncTaskDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantKlineSyncTaskEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantMonitorOverviewVO;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 数据同步任务看板：把通用同步记录与日K同步任务合并成运行监控可读摘要。
 */
@Service
public class QuantSyncDashboardService {

    private static final int RECENT_LIMIT = 20;
    private static final int FAILED_LIMIT = 10;

    @Resource
    private JdbcTemplate jdbcTemplate;

    @Resource
    private QuantKlineSyncTaskDao klineSyncTaskDao;

    public QuantMonitorOverviewVO.SyncDashboard build() {
        QuantMonitorOverviewVO.SyncDashboard dashboard = new QuantMonitorOverviewVO.SyncDashboard();
        List<QuantMonitorOverviewVO.SyncTaskItem> allTasks = new ArrayList<>();
        allTasks.addAll(querySyncRecords());
        allTasks.addAll(queryKlineTasks());
        allTasks.sort(taskComparator());

        for (QuantMonitorOverviewVO.SyncTaskItem item : allTasks) {
            accumulate(dashboard, item);
        }
        applyDurationStats(dashboard, allTasks);
        applyLatest(dashboard, allTasks);
        applyRecentAndFailed(dashboard, allTasks);
        return dashboard;
    }

    private List<QuantMonitorOverviewVO.SyncTaskItem> querySyncRecords() {
        try {
            return jdbcTemplate.query("SELECT sync_record_id, sync_type, sync_status, request_count, success_count, fail_count, message, start_time, finish_time " +
                            "FROM t_quant_sync_record ORDER BY sync_record_id DESC LIMIT " + RECENT_LIMIT,
                    (rs, rowNum) -> mapSyncRecord(rs));
        } catch (DataAccessException exception) {
            List<QuantMonitorOverviewVO.SyncTaskItem> fallback = new ArrayList<>();
            QuantMonitorOverviewVO.SyncTaskItem item = new QuantMonitorOverviewVO.SyncTaskItem();
            item.setSourceTable("SYNC_RECORD");
            item.setTaskType("通用同步记录");
            item.setStatus("UNKNOWN");
            item.setMessage("读取 t_quant_sync_record 失败：" + exception.getClass().getSimpleName());
            item.setStartTime(LocalDateTime.now());
            fallback.add(item);
            return fallback;
        }
    }

    private List<QuantMonitorOverviewVO.SyncTaskItem> queryKlineTasks() {
        List<QuantMonitorOverviewVO.SyncTaskItem> result = new ArrayList<>();
        try {
            List<QuantKlineSyncTaskEntity> tasks = klineSyncTaskDao.selectList(new LambdaQueryWrapper<QuantKlineSyncTaskEntity>()
                    .orderByDesc(QuantKlineSyncTaskEntity::getTaskId)
                    .last("LIMIT " + RECENT_LIMIT));
            for (QuantKlineSyncTaskEntity task : tasks) {
                result.add(mapKlineTask(task));
            }
        } catch (RuntimeException exception) {
            QuantMonitorOverviewVO.SyncTaskItem item = new QuantMonitorOverviewVO.SyncTaskItem();
            item.setSourceTable("KLINE_TASK");
            item.setTaskType("日K同步任务");
            item.setStatus("UNKNOWN");
            item.setMessage("读取 t_quant_kline_sync_task 失败：" + exception.getClass().getSimpleName());
            item.setStartTime(LocalDateTime.now());
            result.add(item);
        }
        return result;
    }

    private QuantMonitorOverviewVO.SyncTaskItem mapSyncRecord(ResultSet rs) throws SQLException {
        QuantMonitorOverviewVO.SyncTaskItem item = new QuantMonitorOverviewVO.SyncTaskItem();
        item.setId(rs.getLong("sync_record_id"));
        item.setSourceTable("SYNC_RECORD");
        item.setTaskType(rs.getString("sync_type"));
        item.setStatus(rs.getString("sync_status"));
        item.setRequestCount(rs.getInt("request_count"));
        item.setTotalCount(rs.getInt("request_count"));
        item.setCompletedCount(rs.getInt("success_count") + rs.getInt("fail_count"));
        item.setSuccessCount(rs.getInt("success_count"));
        item.setFailCount(rs.getInt("fail_count"));
        item.setMessage(rs.getString("message"));
        item.setStartTime(toLocalDateTime(rs.getTimestamp("start_time")));
        item.setFinishTime(toLocalDateTime(rs.getTimestamp("finish_time")));
        item.setDurationMillis(durationMillis(item.getStartTime(), item.getFinishTime()));
        return item;
    }

    private QuantMonitorOverviewVO.SyncTaskItem mapKlineTask(QuantKlineSyncTaskEntity task) {
        QuantMonitorOverviewVO.SyncTaskItem item = new QuantMonitorOverviewVO.SyncTaskItem();
        item.setId(task.getTaskId());
        item.setSourceTable("KLINE_TASK");
        item.setTaskType(task.getTaskType());
        item.setStatus(task.getTaskStatus());
        item.setRequestCount(nvl(task.getTotalCount()));
        item.setTotalCount(nvl(task.getTotalCount()));
        item.setCompletedCount(nvl(task.getCompletedCount()));
        item.setSuccessCount(nvl(task.getSuccessCount()));
        item.setFailCount(nvl(task.getFailedCount()));
        item.setSkippedCount(nvl(task.getSkippedCount()));
        item.setCurrentSecurity(task.getCurrentSecurity());
        item.setMessage(task.getMessage());
        item.setStartTime(task.getStartTime());
        item.setFinishTime(task.getFinishTime());
        item.setDurationMillis(durationMillis(task.getStartTime(), task.getFinishTime()));
        return item;
    }

    private void accumulate(QuantMonitorOverviewVO.SyncDashboard dashboard, QuantMonitorOverviewVO.SyncTaskItem item) {
        dashboard.setTotalCount(dashboard.getTotalCount() + 1);
        String status = item.getStatus();
        if ("RUNNING".equalsIgnoreCase(status)) {
            dashboard.setRunningCount(dashboard.getRunningCount() + 1);
        } else if ("SUCCESS".equalsIgnoreCase(status)) {
            dashboard.setSuccessCount(dashboard.getSuccessCount() + 1);
        } else if ("FAILED".equalsIgnoreCase(status)) {
            dashboard.setFailedCount(dashboard.getFailedCount() + 1);
        } else if ("PARTIAL_SUCCESS".equalsIgnoreCase(status)) {
            dashboard.setPartialCount(dashboard.getPartialCount() + 1);
        }
        dashboard.setTotalRequestCount(dashboard.getTotalRequestCount() + nvl(item.getRequestCount()));
        dashboard.setTotalSuccessCount(dashboard.getTotalSuccessCount() + nvl(item.getSuccessCount()));
        dashboard.setTotalFailCount(dashboard.getTotalFailCount() + nvl(item.getFailCount()));
    }

    private void applyDurationStats(QuantMonitorOverviewVO.SyncDashboard dashboard, List<QuantMonitorOverviewVO.SyncTaskItem> allTasks) {
        long totalDuration = 0L;
        long maxDuration = 0L;
        int durationCount = 0;
        for (QuantMonitorOverviewVO.SyncTaskItem item : allTasks) {
            Long duration = item.getDurationMillis();
            if (duration == null || duration < 0) {
                continue;
            }
            totalDuration += duration;
            maxDuration = Math.max(maxDuration, duration);
            durationCount++;
        }
        if (durationCount > 0) {
            dashboard.setAvgDurationMillis(totalDuration / durationCount);
            dashboard.setMaxDurationMillis(maxDuration);
        }
    }

    private void applyLatest(QuantMonitorOverviewVO.SyncDashboard dashboard, List<QuantMonitorOverviewVO.SyncTaskItem> allTasks) {
        if (allTasks.isEmpty()) {
            dashboard.setLatestStatus("UNKNOWN");
            dashboard.setLatestMessage("暂无同步任务记录");
            return;
        }
        QuantMonitorOverviewVO.SyncTaskItem latest = allTasks.get(0);
        dashboard.setLatestStartTime(latest.getStartTime());
        dashboard.setLatestFinishTime(latest.getFinishTime());
        dashboard.setLatestStatus(latest.getStatus());
        dashboard.setLatestMessage(latest.getMessage());
    }

    private void applyRecentAndFailed(QuantMonitorOverviewVO.SyncDashboard dashboard, List<QuantMonitorOverviewVO.SyncTaskItem> allTasks) {
        for (QuantMonitorOverviewVO.SyncTaskItem item : allTasks) {
            if (dashboard.getRecentTasks().size() < RECENT_LIMIT) {
                dashboard.getRecentTasks().add(item);
            }
            if (dashboard.getFailedTasks().size() < FAILED_LIMIT && isFailedTask(item)) {
                dashboard.getFailedTasks().add(item);
            }
        }
    }

    private boolean isFailedTask(QuantMonitorOverviewVO.SyncTaskItem item) {
        return "FAILED".equalsIgnoreCase(item.getStatus())
                || "PARTIAL_SUCCESS".equalsIgnoreCase(item.getStatus())
                || nvl(item.getFailCount()) > 0;
    }

    private Comparator<QuantMonitorOverviewVO.SyncTaskItem> taskComparator() {
        return (left, right) -> {
            LocalDateTime leftTime = sortTime(left);
            LocalDateTime rightTime = sortTime(right);
            int timeCompare = rightTime.compareTo(leftTime);
            if (timeCompare != 0) {
                return timeCompare;
            }
            return Long.compare(nvl(right.getId()), nvl(left.getId()));
        };
    }

    private LocalDateTime sortTime(QuantMonitorOverviewVO.SyncTaskItem item) {
        if (item.getStartTime() != null) {
            return item.getStartTime();
        }
        if (item.getFinishTime() != null) {
            return item.getFinishTime();
        }
        return LocalDateTime.MIN;
    }

    private LocalDateTime toLocalDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }

    private Long durationMillis(LocalDateTime startTime, LocalDateTime finishTime) {
        if (startTime == null || finishTime == null) {
            return null;
        }
        return Duration.between(startTime, finishTime).toMillis();
    }

    private int nvl(Integer value) {
        return value == null ? 0 : value;
    }

    private long nvl(Long value) {
        return value == null ? 0L : value;
    }
}