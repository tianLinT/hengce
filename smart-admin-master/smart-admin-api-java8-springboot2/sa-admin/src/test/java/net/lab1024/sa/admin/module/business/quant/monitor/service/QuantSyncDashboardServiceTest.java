package net.lab1024.sa.admin.module.business.quant.monitor.service;

import net.lab1024.sa.admin.module.business.quant.market.dao.QuantKlineSyncTaskDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantPatternSampleTaskDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityConceptDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecuritySyncTaskDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantKlineSyncTaskEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternSampleTaskEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityConceptSyncTaskEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecuritySyncTaskEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantMonitorOverviewVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuantSyncDashboardServiceTest {

    private QuantSyncDashboardService service;
    private JdbcTemplate jdbcTemplate;
    private QuantKlineSyncTaskDao klineDao;
    private QuantSecuritySyncTaskDao securityDao;
    private QuantSecurityConceptDao conceptDao;
    private QuantPatternSampleTaskDao patternDao;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        service = new QuantSyncDashboardService();
        jdbcTemplate = mock(JdbcTemplate.class);
        klineDao = mock(QuantKlineSyncTaskDao.class);
        securityDao = mock(QuantSecuritySyncTaskDao.class);
        conceptDao = mock(QuantSecurityConceptDao.class);
        patternDao = mock(QuantPatternSampleTaskDao.class);
        when(jdbcTemplate.query(anyString(), any(RowMapper.class))).thenReturn(Collections.emptyList());
        ReflectionTestUtils.setField(service, "jdbcTemplate", jdbcTemplate);
        ReflectionTestUtils.setField(service, "klineSyncTaskDao", klineDao);
        ReflectionTestUtils.setField(service, "securitySyncTaskDao", securityDao);
        ReflectionTestUtils.setField(service, "securityConceptDao", conceptDao);
        ReflectionTestUtils.setField(service, "patternSampleTaskDao", patternDao);
    }

    @Test
    void shouldMergeLongRunningTasksIntoUnifiedDashboard() {
        LocalDateTime now = LocalDateTime.now();
        QuantKlineSyncTaskEntity kline = new QuantKlineSyncTaskEntity();
        kline.setTaskId(1L);
        kline.setTaskType("INCREMENTAL");
        kline.setTaskStatus("PAUSED");
        kline.setStartTime(now.minusMinutes(20));

        QuantSecuritySyncTaskEntity security = new QuantSecuritySyncTaskEntity();
        security.setTaskId(2L);
        security.setTaskType("INCREMENTAL");
        security.setTaskStatus("SUCCESS");
        security.setTotalCount(10);
        security.setCompletedCount(10);
        security.setInsertedCount(2);
        security.setUpdatedCount(3);
        security.setSkippedCount(5);
        security.setStartTime(now.minusMinutes(10));
        security.setFinishTime(now.minusMinutes(9));

        QuantSecurityConceptSyncTaskEntity concept = new QuantSecurityConceptSyncTaskEntity();
        concept.setTaskId(3L);
        concept.setTaskStatus("RUNNING");
        concept.setTotalConceptCount(100);
        concept.setProcessedConceptCount(40);
        concept.setSuccessConceptCount(38);
        concept.setFailedConceptCount(2);
        concept.setCurrentConcept("存储芯片");
        concept.setStartTime(now.minusMinutes(45));
        concept.setUpdateTime(now.minusMinutes(31));

        QuantPatternSampleTaskEntity pattern = new QuantPatternSampleTaskEntity();
        pattern.setTaskId(4L);
        pattern.setTaskStatus("CREATED");
        pattern.setRuleVersion("V2");
        pattern.setTotalCount(20);
        pattern.setStartTime(now.minusMinutes(5));

        QuantPatternSampleTaskEntity activePattern = new QuantPatternSampleTaskEntity();
        activePattern.setTaskId(5L);
        activePattern.setTaskStatus("RUNNING");
        activePattern.setRuleVersion("V2");
        activePattern.setStartTime(now.minusMinutes(60));
        activePattern.setUpdateTime(now.minusMinutes(1));

        when(klineDao.selectList(any())).thenReturn(Collections.singletonList(kline));
        when(securityDao.selectList(any())).thenReturn(Collections.singletonList(security));
        when(conceptDao.selectRecentTasks(anyInt())).thenReturn(Collections.singletonList(concept));
        when(patternDao.selectRecentTasks(anyInt())).thenReturn(Arrays.asList(pattern, activePattern));

        QuantMonitorOverviewVO.SyncDashboard dashboard = service.build();

        assertEquals(5, dashboard.getTotalCount());
        assertEquals(1, dashboard.getRunningCount());
        assertEquals(1, dashboard.getPausedCount());
        assertEquals(1, dashboard.getSuccessCount());
        assertEquals(1, dashboard.getTimeoutCount());
        assertEquals(1, dashboard.getWaitingCount());
        assertTrue(dashboard.getRecentTasks().stream().anyMatch(item -> "SECURITY_TASK".equals(item.getSourceTable())
                && item.getSuccessCount() == 5 && item.getSkippedCount() == 5));
        assertTrue(dashboard.getFailedTasks().stream().anyMatch(item -> "CONCEPT_TASK".equals(item.getSourceTable())
                && "TIMEOUT".equals(item.getStatus()) && "存储芯片".equals(item.getCurrentSecurity())));
        assertTrue(dashboard.getRecentTasks().stream().anyMatch(item -> "PATTERN_SAMPLE_TASK".equals(item.getSourceTable())
                && "WAITING".equals(item.getStatus())));
        assertTrue(dashboard.getRecentTasks().stream().anyMatch(item -> "PATTERN_SAMPLE_TASK".equals(item.getSourceTable())
                && "RUNNING".equals(item.getStatus()) && item.getHeartbeatTime() != null));
    }
}
