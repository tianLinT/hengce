package net.lab1024.sa.admin.module.system.weixin.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.system.employee.domain.entity.EmployeeEntity;
import net.lab1024.sa.admin.module.system.employee.service.EmployeeService;
import net.lab1024.sa.admin.module.system.login.domain.LoginResultVO;
import net.lab1024.sa.admin.module.system.login.service.LoginService;
import net.lab1024.sa.admin.module.system.weixin.client.WeixinSessionClient;
import net.lab1024.sa.admin.module.system.weixin.config.WeixinMiniProgramConfig;
import net.lab1024.sa.admin.module.system.weixin.dao.EmployeeWeixinBindingDao;
import net.lab1024.sa.admin.module.system.weixin.domain.entity.EmployeeWeixinBindingEntity;
import net.lab1024.sa.admin.module.system.weixin.domain.form.WeixinBindPasswordForm;
import net.lab1024.sa.admin.module.system.weixin.domain.vo.WeixinIdentity;
import net.lab1024.sa.admin.module.system.weixin.domain.vo.WeixinSessionVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.constant.LoginDeviceEnum;
import net.lab1024.sa.base.module.support.apiencrypt.service.ApiEncryptService;
import net.lab1024.sa.base.module.support.redis.RedisService;
import net.lab1024.sa.base.module.support.securityprotect.service.SecurityPasswordService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.UUID;

/** 微信小程序会话、首次账号绑定和免密码登录。 */
@Service
public class WeixinAuthService {
    private static final String ACTIVE = "ACTIVE";
    private static final String TICKET_PREFIX = "weixin:bind:";
    @Resource private WeixinSessionClient sessionClient;
    @Resource private WeixinMiniProgramConfig config;
    @Resource private EmployeeWeixinBindingDao bindingDao;
    @Resource private EmployeeService employeeService;
    @Resource private LoginService loginService;
    @Resource private RedisService redisService;
    @Resource private ApiEncryptService apiEncryptService;

    public ResponseDTO<WeixinSessionVO> session(String code, String ip, String userAgent) {
        WeixinIdentity identity = sessionClient.exchange(code);
        EmployeeWeixinBindingEntity binding = findActive(identity.getAppId(), identity.getOpenId());
        WeixinSessionVO result = new WeixinSessionVO();
        if (binding == null) {
            result.setLoginFlag(false);
            result.setBindRequiredFlag(true);
            result.setBindTicket(createTicket(identity));
            return ResponseDTO.ok(result);
        }
        EmployeeEntity employee = employeeService.getById(binding.getEmployeeId());
        if (employee == null || Boolean.TRUE.equals(employee.getDeletedFlag()) || Boolean.TRUE.equals(employee.getDisabledFlag())) {
            return ResponseDTO.userErrorParam("绑定账号已被禁用或不存在，请联系管理员");
        }
        LoginResultVO loginResult = loginService.loginEmployee(employee, LoginDeviceEnum.WEIXIN_MP, ip, userAgent, "微信小程序快捷登录");
        binding.setLastLoginTime(LocalDateTime.now());
        binding.setLastLoginIp(ip);
        bindingDao.updateById(binding);
        result.setLoginFlag(true);
        result.setBindRequiredFlag(false);
        result.setLoginResult(loginResult);
        return ResponseDTO.ok(result);
    }

    @Transactional(rollbackFor = Throwable.class)
    public ResponseDTO<LoginResultVO> bindPassword(WeixinBindPasswordForm form, String ip, String userAgent) {
        WeixinIdentity identity;
        try {
            identity = consumeTicket(form.getBindTicket());
        } catch (IllegalArgumentException exception) {
            return ResponseDTO.userErrorParam(exception.getMessage());
        }
        EmployeeEntity employee = employeeService.getByLoginName(form.getLoginName());
        if (employee == null || Boolean.TRUE.equals(employee.getDeletedFlag()) || Boolean.TRUE.equals(employee.getDisabledFlag())) {
            return ResponseDTO.userErrorParam("登录账号不存在或已禁用");
        }
        String plainPassword = apiEncryptService.decrypt(form.getPassword());
        if (!StringUtils.equals(employee.getLoginPwd(), SecurityPasswordService.getEncryptPwd(plainPassword))) {
            return ResponseDTO.userErrorParam("登录账号或密码错误");
        }
        EmployeeWeixinBindingEntity existingOpenId = findAny(identity.getAppId(), identity.getOpenId());
        if (existingOpenId != null && !employee.getEmployeeId().equals(existingOpenId.getEmployeeId())) {
            return ResponseDTO.userErrorParam("该微信已绑定其他账号");
        }
        EmployeeWeixinBindingEntity existingEmployee = bindingDao.selectOne(new LambdaQueryWrapper<EmployeeWeixinBindingEntity>()
                .eq(EmployeeWeixinBindingEntity::getEmployeeId, employee.getEmployeeId())
                .eq(EmployeeWeixinBindingEntity::getAppId, identity.getAppId()).last("LIMIT 1"));
        if (existingEmployee != null && !StringUtils.equals(existingEmployee.getOpenId(), identity.getOpenId())) {
            return ResponseDTO.userErrorParam("该账号已绑定其他微信，请联系管理员处理");
        }
        if (existingOpenId == null) {
            try {
                bindingDao.insert(newBinding(employee.getEmployeeId(), identity, ip));
            } catch (DuplicateKeyException exception) {
                return ResponseDTO.userErrorParam("微信或账号已被绑定，请刷新后重试");
            }
        } else {
            existingOpenId.setBindingStatus(ACTIVE);
            existingOpenId.setLastLoginTime(LocalDateTime.now());
            existingOpenId.setLastLoginIp(ip);
            bindingDao.updateById(existingOpenId);
        }
        return ResponseDTO.ok(loginService.loginEmployee(employee, LoginDeviceEnum.WEIXIN_MP, ip, userAgent, "微信绑定后登录"));
    }

    public ResponseDTO<Boolean> bindStatus(Long employeeId) {
        Long count = bindingDao.selectCount(new LambdaQueryWrapper<EmployeeWeixinBindingEntity>()
                .eq(EmployeeWeixinBindingEntity::getEmployeeId, employeeId)
                .eq(EmployeeWeixinBindingEntity::getAppId, config.getAppId())
                .eq(EmployeeWeixinBindingEntity::getBindingStatus, ACTIVE));
        return ResponseDTO.ok(count != null && count > 0);
    }

    @Transactional(rollbackFor = Throwable.class)
    public ResponseDTO<String> unbind(Long employeeId, String encryptedPassword) {
        EmployeeEntity employee = employeeService.getById(employeeId);
        if (employee == null) return ResponseDTO.userErrorParam("账号不存在");
        String plainPassword = apiEncryptService.decrypt(encryptedPassword);
        if (!StringUtils.equals(employee.getLoginPwd(), SecurityPasswordService.getEncryptPwd(plainPassword))) {
            return ResponseDTO.userErrorParam("登录密码错误");
        }
        EmployeeWeixinBindingEntity binding = bindingDao.selectOne(new LambdaQueryWrapper<EmployeeWeixinBindingEntity>()
                .eq(EmployeeWeixinBindingEntity::getEmployeeId, employeeId)
                .eq(EmployeeWeixinBindingEntity::getAppId, config.getAppId()).last("LIMIT 1"));
        if (binding == null || !ACTIVE.equals(binding.getBindingStatus())) return ResponseDTO.userErrorParam("当前账号未绑定微信");
        binding.setBindingStatus("UNBOUND");
        bindingDao.updateById(binding);
        return ResponseDTO.okMsg("微信绑定已解除");
    }
    public String createTicket(WeixinIdentity identity) {
        String ticket = UUID.randomUUID().toString().replace("-", "");
        redisService.set(ticketKey(ticket), identity, Math.max(60, config.getBindTicketSeconds()));
        return ticket;
    }

    public WeixinIdentity consumeTicket(String ticket) {
        if (StringUtils.isBlank(ticket)) throw new IllegalArgumentException("微信绑定票据不能为空");
        String key = ticketKey(ticket);
        WeixinIdentity identity = redisService.getObject(key, WeixinIdentity.class);
        if (identity == null) throw new IllegalArgumentException("微信绑定票据已过期，请重新获取");
        redisService.delete(key);
        return identity;
    }

    public EmployeeWeixinBindingEntity newBinding(Long employeeId, WeixinIdentity identity, String ip) {
        EmployeeWeixinBindingEntity binding = new EmployeeWeixinBindingEntity();
        binding.setEmployeeId(employeeId);
        binding.setAppId(identity.getAppId());
        binding.setOpenId(identity.getOpenId());
        binding.setUnionId(identity.getUnionId());
        binding.setBindingStatus(ACTIVE);
        binding.setBindTime(LocalDateTime.now());
        binding.setLastLoginTime(LocalDateTime.now());
        binding.setLastLoginIp(ip);
        return binding;
    }

    private EmployeeWeixinBindingEntity findActive(String appId, String openId) {
        return bindingDao.selectOne(new LambdaQueryWrapper<EmployeeWeixinBindingEntity>()
                .eq(EmployeeWeixinBindingEntity::getAppId, appId).eq(EmployeeWeixinBindingEntity::getOpenId, openId)
                .eq(EmployeeWeixinBindingEntity::getBindingStatus, ACTIVE).last("LIMIT 1"));
    }

    private EmployeeWeixinBindingEntity findAny(String appId, String openId) {
        return bindingDao.selectOne(new LambdaQueryWrapper<EmployeeWeixinBindingEntity>()
                .eq(EmployeeWeixinBindingEntity::getAppId, appId).eq(EmployeeWeixinBindingEntity::getOpenId, openId).last("LIMIT 1"));
    }

    private String ticketKey(String ticket) {
        return redisService.generateRedisKey(TICKET_PREFIX, ticket);
    }
}
