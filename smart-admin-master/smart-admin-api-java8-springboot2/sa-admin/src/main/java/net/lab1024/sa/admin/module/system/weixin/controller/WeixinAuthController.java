package net.lab1024.sa.admin.module.system.weixin.controller;

import cn.hutool.extra.servlet.ServletUtil;
import net.lab1024.sa.admin.module.system.login.domain.LoginResultVO;
import net.lab1024.sa.admin.module.system.weixin.domain.form.WeixinBindPasswordForm;
import net.lab1024.sa.admin.module.system.weixin.domain.form.WeixinSessionForm;
import net.lab1024.sa.admin.module.system.weixin.domain.form.WeixinUnbindForm;
import net.lab1024.sa.base.common.util.SmartRequestUtil;
import org.springframework.web.bind.annotation.GetMapping;
import net.lab1024.sa.admin.module.system.weixin.domain.vo.WeixinSessionVO;
import net.lab1024.sa.admin.module.system.weixin.service.WeixinAuthService;
import net.lab1024.sa.base.common.annoation.NoNeedLogin;
import net.lab1024.sa.base.common.constant.RequestHeaderConst;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.servlet.http.HttpServletRequest;
import javax.validation.Valid;

/** 微信小程序快捷登录与首次绑定接口。 */
@RestController
public class WeixinAuthController {
    @Resource private WeixinAuthService weixinAuthService;

    @NoNeedLogin
    @PostMapping("/auth/weixin/session")
    public ResponseDTO<WeixinSessionVO> session(@Valid @RequestBody WeixinSessionForm form, HttpServletRequest request) {
        return weixinAuthService.session(form.getCode(), ServletUtil.getClientIP(request),
                ServletUtil.getHeaderIgnoreCase(request, RequestHeaderConst.USER_AGENT));
    }

    @NoNeedLogin
    @PostMapping("/auth/weixin/bind/password")
    public ResponseDTO<LoginResultVO> bindPassword(@Valid @RequestBody WeixinBindPasswordForm form, HttpServletRequest request) {
        return weixinAuthService.bindPassword(form, ServletUtil.getClientIP(request),
                ServletUtil.getHeaderIgnoreCase(request, RequestHeaderConst.USER_AGENT));
    }
    @GetMapping("/auth/weixin/bind/status")
    public ResponseDTO<Boolean> bindStatus() {
        return weixinAuthService.bindStatus(SmartRequestUtil.getRequestUserId());
    }

    @PostMapping("/auth/weixin/unbind")
    public ResponseDTO<String> unbind(@Valid @RequestBody WeixinUnbindForm form) {
        return weixinAuthService.unbind(SmartRequestUtil.getRequestUserId(), form.getPassword());
    }
}
