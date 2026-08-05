package net.lab1024.sa.admin.module.system.registration.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.hutool.extra.servlet.ServletUtil;
import net.lab1024.sa.admin.module.system.registration.domain.form.*;
import net.lab1024.sa.admin.module.system.registration.domain.vo.RegistrationDetailVO;
import net.lab1024.sa.admin.module.system.registration.domain.vo.RegistrationVO;
import net.lab1024.sa.admin.module.system.registration.service.UserRegistrationService;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.annoation.NoNeedLogin;
import net.lab1024.sa.base.common.domain.PageResult;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;
import javax.servlet.http.HttpServletRequest;
import javax.validation.Valid;
import java.util.Map;

/** 移动端注册与 PC 管理端注册审核接口。 */
@RestController
public class UserRegistrationController {
    @Resource private UserRegistrationService registrationService;

    @NoNeedLogin
    @PostMapping("/auth/register/apply")
    public ResponseDTO<RegistrationVO> apply(@Valid @RequestBody RegisterApplyForm form, HttpServletRequest request) {
        return registrationService.apply(form, ServletUtil.getClientIP(request));
    }

    @NoNeedLogin
    @PostMapping("/auth/register/status")
    public ResponseDTO<RegistrationVO> status(@Valid @RequestBody RegisterStatusForm form) {
        return registrationService.status(form);
    }

    @NoNeedLogin
    @PostMapping("/auth/register/resubmit")
    public ResponseDTO<RegistrationVO> resubmit(@Valid @RequestBody RegisterResubmitForm form, HttpServletRequest request) {
        return registrationService.resubmit(form, ServletUtil.getClientIP(request));
    }
    @PostMapping("/system/registration/query")
    @SaCheckPermission("system:registration:query")
    public ResponseDTO<PageResult<RegistrationVO>> query(@Valid @RequestBody RegistrationQueryForm form) {
        return registrationService.query(form);
    }

    @GetMapping("/system/registration/statistics")
    @SaCheckPermission("system:registration:query")
    public ResponseDTO<Map<String, Long>> statistics() { return registrationService.statistics(); }

    @GetMapping("/system/registration/detail/{registrationId}")
    @SaCheckPermission("system:registration:query")
    public ResponseDTO<RegistrationDetailVO> detail(@PathVariable Long registrationId) {
        return registrationService.detail(registrationId);
    }

    @PostMapping("/system/registration/approve")
    @SaCheckPermission("system:registration:review")
    public ResponseDTO<String> approve(@Valid @RequestBody RegistrationReviewForm form, HttpServletRequest request) {
        return registrationService.approve(form, AdminRequestUtil.getRequestUserId(), ServletUtil.getClientIP(request));
    }

    @PostMapping("/system/registration/reject")
    @SaCheckPermission("system:registration:review")
    public ResponseDTO<String> reject(@Valid @RequestBody RegistrationReviewForm form, HttpServletRequest request) {
        return registrationService.reject(form, AdminRequestUtil.getRequestUserId(), ServletUtil.getClientIP(request));
    }
}

