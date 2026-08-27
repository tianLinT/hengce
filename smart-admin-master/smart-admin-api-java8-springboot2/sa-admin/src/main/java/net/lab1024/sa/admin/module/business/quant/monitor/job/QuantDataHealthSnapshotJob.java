package net.lab1024.sa.admin.module.business.quant.monitor.job;

import net.lab1024.sa.admin.module.business.quant.monitor.service.QuantDataHealthSnapshotService;
import net.lab1024.sa.base.module.support.job.core.SmartJob;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;

/** 每日数据健康巡检任务：建议收盘后、日K同步完成后执行。 */
@Service
public class QuantDataHealthSnapshotJob implements SmartJob {

    @Resource
    private QuantDataHealthSnapshotService snapshotService;

    @Override
    public String run(String param) {
        return snapshotService.snapshotToday();
    }
}
