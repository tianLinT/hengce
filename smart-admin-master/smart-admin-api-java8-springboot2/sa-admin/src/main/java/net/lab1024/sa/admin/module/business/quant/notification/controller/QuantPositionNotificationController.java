package net.lab1024.sa.admin.module.business.quant.notification.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.notification.client.PushPlusClient;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushNotificationEntity;
import net.lab1024.sa.admin.module.business.quant.notification.domain.vo.PushPlusNotificationStatusVO;
import net.lab1024.sa.admin.module.business.quant.notification.domain.vo.QuantNotificationScanSummaryVO;
import net.lab1024.sa.admin.module.business.quant.notification.domain.vo.QuantPushPlusOpsOverviewVO;
import net.lab1024.sa.admin.module.business.quant.notification.service.QuantPositionNotificationService;
import net.lab1024.sa.admin.module.business.quant.notification.service.QuantPushPlusOpsOverviewService;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import java.util.List;

/** PushPlus持仓提醒的状态、测试、手动扫描和审计查询接口。 */
@RestController
@RequestMapping("/quant/notification/pushplus")
@Tag(name = "量化系统-PushPlus持仓提醒")
public class QuantPositionNotificationController {

    @Resource private QuantPositionNotificationService notificationService;
    @Resource private QuantPushPlusOpsOverviewService opsOverviewService;

    @GetMapping("/status")
    @Operation(summary = "查询PushPlus提醒状态", description = "仅返回是否配置，不返回Token明文。")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<PushPlusNotificationStatusVO> status() {
        return ResponseDTO.ok(notificationService.status(currentEmployeeId()));
    }

    @GetMapping("/history")
    @Operation(summary = "查询当前用户的持仓提醒历史")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<List<QuantPushNotificationEntity>> history(@RequestParam(defaultValue = "50") int limit) {
        return ResponseDTO.ok(notificationService.history(currentEmployeeId(), limit));
    }

    @GetMapping("/ops/overview")
    @Operation(summary = "查询PushPlus管理员运营概览")
    @SaCheckPermission("quant:notification:query")
    public ResponseDTO<QuantPushPlusOpsOverviewVO> opsOverview(@RequestParam(defaultValue = "24") int hours) {
        return ResponseDTO.ok(opsOverviewService.overview(currentEmployeeId(), hours));
    }

    @PostMapping("/scan")
    @Operation(summary = "手动扫描当前用户持仓", description = "仍会严格校验交易日、连续竞价时段、去重和限频。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<QuantNotificationScanSummaryVO> scan() {
        return ResponseDTO.ok(notificationService.scanCurrentUser(currentEmployeeId()));
    }

    @PostMapping("/test")
    @Operation(summary = "发送PushPlus通道测试", description = "profile可传AUTO、MEMBER或FREE。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<PushPlusClient.SendResult> test(@RequestParam(defaultValue = "AUTO") String profile) {
        return ResponseDTO.ok(notificationService.sendTest(currentEmployeeId(), profile));
    }

    private Long currentEmployeeId() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) throw new BusinessException("无法获取当前登录用户");
        return employeeId;
    }
}
