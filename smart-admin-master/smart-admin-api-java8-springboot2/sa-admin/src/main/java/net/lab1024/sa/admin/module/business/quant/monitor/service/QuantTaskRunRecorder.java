package net.lab1024.sa.admin.module.business.quant.monitor.service;

import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.monitor.dao.QuantSyncRecordDao;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantSyncRecordEntity;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;

/** 将任务阶段写入既有同步记录表；记录失败不得阻断业务任务。 */
@Slf4j
@Service
public class QuantTaskRunRecorder {

    @Resource
    private QuantSyncRecordDao syncRecordDao;

    public Long begin(String taskType, String message) {
        QuantSyncRecordEntity entity = new QuantSyncRecordEntity();
        LocalDateTime now = LocalDateTime.now().withNano(0);
        entity.setSyncType(StringUtils.abbreviate(StringUtils.defaultString(taskType, "UNKNOWN"), 40));
        entity.setSyncStatus("RUNNING");
        entity.setRequestCount(0);
        entity.setSuccessCount(0);
        entity.setFailCount(0);
        entity.setMessage(limitMessage(message));
        entity.setStartTime(now);
        entity.setCreateTime(now);
        try {
            syncRecordDao.insert(entity);
            return entity.getSyncRecordId();
        } catch (RuntimeException exception) {
            log.warn("记录量化任务开始失败，taskType={}", taskType, exception);
            return null;
        }
    }

    public void finish(Long recordId, String status, int requestCount, int successCount,
                       int failCount, String message) {
        if (recordId == null) return;
        QuantSyncRecordEntity entity = new QuantSyncRecordEntity();
        entity.setSyncRecordId(recordId);
        entity.setSyncStatus(StringUtils.abbreviate(StringUtils.defaultString(status, "UNKNOWN"), 20));
        entity.setRequestCount(Math.max(0, requestCount));
        entity.setSuccessCount(Math.max(0, successCount));
        entity.setFailCount(Math.max(0, failCount));
        entity.setMessage(limitMessage(message));
        entity.setFinishTime(LocalDateTime.now().withNano(0));
        try {
            syncRecordDao.updateById(entity);
        } catch (RuntimeException exception) {
            log.warn("记录量化任务结果失败，recordId={}, status={}", recordId, status, exception);
        }
    }

    private String limitMessage(String message) {
        return StringUtils.abbreviate(StringUtils.defaultString(message), 1000);
    }
}
