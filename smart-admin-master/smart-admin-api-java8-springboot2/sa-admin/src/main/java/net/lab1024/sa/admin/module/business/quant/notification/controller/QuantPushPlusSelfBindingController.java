package net.lab1024.sa.admin.module.business.quant.notification.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.notification.client.PushPlusClient;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushPlusRecipientBindingEntity;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushNotificationEntity;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushNotificationSilenceEntity;
import net.lab1024.sa.admin.module.business.quant.notification.domain.form.QuantPushPlusSelfManualForm;
import net.lab1024.sa.admin.module.business.quant.notification.domain.form.QuantPushNotificationPreferenceToggleForm;
import net.lab1024.sa.admin.module.business.quant.notification.domain.vo.QuantPushPlusSelfBindingVO;
import net.lab1024.sa.admin.module.business.quant.notification.domain.vo.QuantPushNotificationPreferenceVO;
import net.lab1024.sa.admin.module.business.quant.notification.service.QuantPushPlusFriendInviteService;
import net.lab1024.sa.admin.module.business.quant.notification.service.QuantPushPlusRecipientBindingService;
import net.lab1024.sa.admin.module.business.quant.notification.service.QuantPositionNotificationService;
import net.lab1024.sa.admin.module.business.quant.notification.service.QuantPushNotificationSilenceService;
import net.lab1024.sa.admin.module.business.quant.notification.service.QuantPushNotificationPreferenceService;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;
import javax.validation.Valid;
import java.util.List;

/** 当前登录用户自助开通、测试和管理自己的PushPlus提醒。 */
@RestController
@RequestMapping("/quant/notification/pushplus/self")
@Tag(name = "量化系统-PushPlus我的提醒")
public class QuantPushPlusSelfBindingController {

    @Resource private QuantPushPlusFriendInviteService inviteService;
    @Resource private QuantPushPlusRecipientBindingService bindingService;
    @Resource private QuantPositionNotificationService notificationService;
    @Resource private QuantPushNotificationSilenceService silenceService;
    @Resource private QuantPushNotificationPreferenceService preferenceService;

    @GetMapping
    @Operation(summary = "查询我的PushPlus绑定状态")
    public ResponseDTO<QuantPushPlusSelfBindingVO> status() {
        return ResponseDTO.ok(inviteService.selfStatus(currentEmployeeId()));
    }

    @PostMapping("/invite")
    @Operation(summary = "生成我的一次性PushPlus好友二维码")
    public ResponseDTO<QuantPushPlusSelfBindingVO> invite() {
        return ResponseDTO.ok(inviteService.createInvite(currentEmployeeId()));
    }

    @PostMapping("/invite/cancel")
    @Operation(summary = "取消我的待扫码二维码")
    public ResponseDTO<QuantPushPlusSelfBindingVO> cancelInvite() {
        return ResponseDTO.ok(inviteService.cancelCurrent(currentEmployeeId()));
    }

    @PostMapping("/manual")
    @Operation(summary = "手工绑定我的PushPlus好友令牌")
    public ResponseDTO<QuantPushPlusSelfBindingVO> manual(@Valid @RequestBody QuantPushPlusSelfManualForm form) {
        Long employeeId = currentEmployeeId(); bindingService.saveSelf(form, employeeId);
        return ResponseDTO.ok(inviteService.selfStatus(employeeId));
    }

    @PostMapping("/test")
    @Operation(summary = "测试我的PushPlus绑定，成功后自动启用")
    public ResponseDTO<PushPlusClient.SendResult> test() {
        Long employeeId = currentEmployeeId();
        PushPlusClient.SendResult result = bindingService.testForEmployee(employeeId);
        if (result.isSuccess()) bindingService.updateEnabledForEmployee(employeeId, true);
        return ResponseDTO.ok(result);
    }

    @PostMapping("/toggle")
    @Operation(summary = "启用或停用我的PushPlus提醒")
    public ResponseDTO<String> toggle(@RequestParam boolean enabled) {
        bindingService.updateEnabledForEmployee(currentEmployeeId(), enabled); return ResponseDTO.ok();
    }

    @PostMapping("/unbind")
    @Operation(summary = "解除我的PushPlus好友绑定")
    public ResponseDTO<String> unbind() {
        Long employeeId = currentEmployeeId();
        QuantPushPlusRecipientBindingEntity binding = bindingService.getByEmployee(employeeId);
        if (binding == null) return ResponseDTO.ok();
        bindingService.deleteForEmployee(employeeId); inviteService.cancelCurrent(employeeId); return ResponseDTO.ok();
    }

    @GetMapping("/preference")
    @Operation(summary = "查询我的PushPlus提醒类型偏好")
    public ResponseDTO<List<QuantPushNotificationPreferenceVO>> preferences() {
        return ResponseDTO.ok(preferenceService.list(currentEmployeeId()));
    }

    @PostMapping("/preference/toggle")
    @Operation(summary = "启用或暂停我的某类PushPlus提醒")
    public ResponseDTO<QuantPushNotificationPreferenceVO> togglePreference(@Valid @RequestBody QuantPushNotificationPreferenceToggleForm form) {
        return ResponseDTO.ok(preferenceService.toggle(currentEmployeeId(), form));
    }
    @GetMapping("/history")
    @Operation(summary = "查询我的最近持仓提醒")
    public ResponseDTO<List<QuantPushNotificationEntity>> history(
            @RequestParam(defaultValue = "20") int limit) {
        return ResponseDTO.ok(notificationService.history(currentEmployeeId(), limit));
    }

    @GetMapping("/silence/today")
    @Operation(summary = "查询我今天已静默的标的")
    public ResponseDTO<List<QuantPushNotificationSilenceEntity>> todaySilences() {
        return ResponseDTO.ok(silenceService.listToday(currentEmployeeId()));
    }

    @PostMapping("/silence/today")
    @Operation(summary = "根据一条持仓通知，将该标的静默到今天结束")
    public ResponseDTO<QuantPushNotificationSilenceEntity> silenceToday(@RequestParam Long notificationId) {
        return ResponseDTO.ok(silenceService.silenceToday(currentEmployeeId(), notificationId));
    }

    @PostMapping("/silence/today/cancel")
    @Operation(summary = "恢复某标的今天的持仓提醒")
    public ResponseDTO<String> cancelTodaySilence(@RequestParam Long securityId) {
        silenceService.cancelToday(currentEmployeeId(), securityId);
        return ResponseDTO.ok();
    }

    private Long currentEmployeeId() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) throw new BusinessException("无法获取当前登录用户");
        return employeeId;
    }
}
