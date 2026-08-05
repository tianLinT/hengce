package net.lab1024.sa.admin.module.business.quant.notification.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.notification.client.PushPlusClient;
import net.lab1024.sa.admin.module.business.quant.notification.domain.form.QuantPushPlusBindingSaveForm;
import net.lab1024.sa.admin.module.business.quant.notification.domain.form.QuantPushPlusBindingToggleForm;
import net.lab1024.sa.admin.module.business.quant.notification.domain.vo.QuantPushPlusBindingVO;
import net.lab1024.sa.admin.module.business.quant.notification.domain.vo.QuantPushPlusEmployeeOptionVO;
import net.lab1024.sa.admin.module.business.quant.notification.service.QuantPushPlusRecipientBindingService;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;
import java.util.List;

/** 管理员维护系统用户与PushPlus好友令牌的绑定关系。 */
@Validated
@RestController
@RequestMapping("/quant/notification/pushplus/binding")
@Tag(name = "量化系统-PushPlus多用户接收人")
public class QuantPushPlusRecipientBindingController {

    @Resource private QuantPushPlusRecipientBindingService bindingService;

    @GetMapping("/list")
    @Operation(summary = "查询PushPlus接收人绑定")
    @SaCheckPermission("quant:notification:query")
    public ResponseDTO<List<QuantPushPlusBindingVO>> list() {
        return ResponseDTO.ok(bindingService.listBindings());
    }

    @GetMapping("/employee-options")
    @Operation(summary = "查询可绑定的系统用户")
    @SaCheckPermission("quant:notification:manage")
    public ResponseDTO<List<QuantPushPlusEmployeeOptionVO>> employeeOptions() {
        return ResponseDTO.ok(bindingService.listEmployeeOptions());
    }

    @PostMapping("/save")
    @Operation(summary = "新增或修改PushPlus接收人绑定")
    @SaCheckPermission("quant:notification:manage")
    public ResponseDTO<Long> save(@Valid @RequestBody QuantPushPlusBindingSaveForm form) {
        return ResponseDTO.ok(bindingService.save(form, currentEmployeeId()));
    }

    @PostMapping("/toggle")
    @Operation(summary = "启用或停用PushPlus接收人")
    @SaCheckPermission("quant:notification:manage")
    public ResponseDTO<String> toggle(@Valid @RequestBody QuantPushPlusBindingToggleForm form) {
        bindingService.updateEnabled(form.getBindingId(), form.getEnabledFlag());
        return ResponseDTO.ok();
    }

    @PostMapping("/{bindingId}/test")
    @Operation(summary = "测试指定PushPlus接收人")
    @SaCheckPermission("quant:notification:manage")
    public ResponseDTO<PushPlusClient.SendResult> test(@PathVariable Long bindingId,
            @RequestParam(defaultValue = "AUTO") String profile) {
        return ResponseDTO.ok(bindingService.test(bindingId, profile));
    }

    @PostMapping("/{bindingId}/delete")
    @Operation(summary = "删除PushPlus好友绑定")
    @SaCheckPermission("quant:notification:manage")
    public ResponseDTO<String> delete(@PathVariable Long bindingId) {
        bindingService.delete(bindingId);
        return ResponseDTO.ok();
    }

    private Long currentEmployeeId() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) throw new BusinessException("无法获取当前登录用户");
        return employeeId;
    }
}
