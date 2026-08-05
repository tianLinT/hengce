package net.lab1024.sa.admin.module.business.quant.notification.job;

import net.lab1024.sa.admin.module.business.quant.notification.domain.vo.QuantNotificationScanSummaryVO;
import net.lab1024.sa.admin.module.business.quant.notification.service.QuantPositionNotificationService;
import net.lab1024.sa.base.module.support.job.core.SmartJob;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.concurrent.atomic.AtomicBoolean;

/** 工作日定时扫描现有持仓并发送PushPlus信号提醒。 */
@Service
public class QuantPositionNotificationJob implements SmartJob {

    @Resource private QuantPositionNotificationService notificationService;
    private final AtomicBoolean running = new AtomicBoolean(false);

    @Override
    public String run(String param) {
        if (!running.compareAndSet(false, true)) return "PushPlus持仓提醒扫描正在执行中";
        try {
            QuantNotificationScanSummaryVO result = notificationService.scanConfiguredUsers();
            return result.getMessage();
        } finally {
            running.set(false);
        }
    }
}
