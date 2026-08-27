package net.lab1024.sa.admin.module.business.quant.monitor.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.form.AlertAcknowledgeForm;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.form.MonitorPolicySaveForm;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.form.QuantResourceAlertNotifyForm;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.form.MonitorReportGenerateForm;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.form.StrategyStateChangeForm;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantMonitorOverviewVO;
import net.lab1024.sa.admin.module.business.quant.monitor.service.QuantMonitorService;
import net.lab1024.sa.admin.module.business.quant.monitor.service.QuantDataHealthSnapshotService;
import net.lab1024.sa.admin.module.business.quant.monitor.service.QuantResourceAlertNotifyService;
import net.lab1024.sa.base.common.annoation.NoNeedLogin;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;

@RestController
@RequestMapping("/quant/monitor")
@Tag(name = "量化系统-运行监控")
public class QuantMonitorController {

    @Resource private QuantMonitorService monitorService;
    @Resource private QuantResourceAlertNotifyService resourceAlertNotifyService;
    @Resource private QuantDataHealthSnapshotService dataHealthSnapshotService;

    @GetMapping("/overview")
    @Operation(summary = "评估统一买入门禁并查询运行监控全景")
    @SaCheckPermission("quant:monitor:query")
    public ResponseDTO<QuantMonitorOverviewVO> overview() {
        return monitorService.overview();
    }


    @PostMapping("/data-health/check")
    @Operation(summary = "执行数据健康巡检并保存今日快照", description = "按股票、ETF、可转债、指数统计数据质量，保存今日快照供最近7天趋势展示。")
    @SaCheckPermission("quant:monitor:update")
    public ResponseDTO<String> checkDataHealth() {
        return ResponseDTO.okMsg(dataHealthSnapshotService.snapshotToday());
    }
    @PostMapping("/policy/save")
    @Operation(summary = "保存监控阈值并记录审计")
    @SaCheckPermission("quant:monitor:update")
    public ResponseDTO<QuantMonitorOverviewVO> savePolicy(@RequestBody @Valid MonitorPolicySaveForm form) {
        return monitorService.savePolicy(form);
    }

    @PostMapping("/alert/acknowledge")
    @Operation(summary = "确认告警并记录审计")
    @SaCheckPermission("quant:monitor:update")
    public ResponseDTO<QuantMonitorOverviewVO> acknowledgeAlert(@RequestBody @Valid AlertAcknowledgeForm form) {
        return monitorService.acknowledgeAlert(form);
    }

    @PostMapping("/strategy/state")
    @Operation(summary = "变更策略生命周期状态并立即重评门禁")
    @SaCheckPermission("quant:monitor:strategy")
    public ResponseDTO<QuantMonitorOverviewVO> changeStrategyState(@RequestBody @Valid StrategyStateChangeForm form) {
        return monitorService.changeStrategyState(form);
    }

    @PostMapping("/report/generate")
    @Operation(summary = "生成监控周报或月报快照")
    @SaCheckPermission("quant:monitor:update")
    public ResponseDTO<QuantMonitorOverviewVO> generateReport(@RequestBody @Valid MonitorReportGenerateForm form) {
        return monitorService.generateReport(form);
    }

    @NoNeedLogin
    @PostMapping("/internal/resource-alert/pushplus")
    @Operation(summary = "服务器资源告警上报PushPlus管理员通知", description = "仅供服务器 deploy/scripts/ops-alert-check.sh 使用，必须携带内部密钥。")
    public ResponseDTO<String> resourceAlertPushPlus(@RequestBody QuantResourceAlertNotifyForm form) {
        return resourceAlertNotifyService.notifyAdmin(form);
    }
}

