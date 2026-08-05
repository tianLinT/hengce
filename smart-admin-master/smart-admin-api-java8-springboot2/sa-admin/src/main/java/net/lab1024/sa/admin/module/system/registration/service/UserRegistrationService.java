package net.lab1024.sa.admin.module.system.registration.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import net.lab1024.sa.admin.module.system.employee.domain.entity.EmployeeEntity;
import net.lab1024.sa.admin.module.system.employee.manager.EmployeeManager;
import net.lab1024.sa.admin.module.system.employee.service.EmployeeService;
import net.lab1024.sa.admin.module.system.registration.dao.UserRegistrationAuditDao;
import net.lab1024.sa.admin.module.system.registration.dao.UserRegistrationDao;
import net.lab1024.sa.admin.module.system.registration.domain.entity.UserRegistrationAuditEntity;
import net.lab1024.sa.admin.module.system.registration.domain.entity.UserRegistrationEntity;
import net.lab1024.sa.admin.module.system.registration.domain.form.*;
import net.lab1024.sa.admin.module.system.registration.domain.vo.RegistrationDetailVO;
import net.lab1024.sa.admin.module.system.registration.domain.vo.RegistrationVO;
import net.lab1024.sa.admin.module.system.weixin.config.WeixinMiniProgramConfig;
import net.lab1024.sa.admin.module.system.weixin.dao.EmployeeWeixinBindingDao;
import net.lab1024.sa.admin.module.system.weixin.domain.vo.WeixinIdentity;
import net.lab1024.sa.admin.module.system.weixin.service.WeixinAuthService;
import net.lab1024.sa.base.common.domain.PageResult;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import net.lab1024.sa.base.common.util.SmartPageUtil;
import net.lab1024.sa.base.module.support.apiencrypt.service.ApiEncryptService;
import net.lab1024.sa.base.module.support.redis.RedisService;
import net.lab1024.sa.base.module.support.securityprotect.service.SecurityPasswordService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/** 注册申请、状态查询和管理员审核。 */
@Service
public class UserRegistrationService {
    private static final String PENDING = "PENDING";
    private static final String APPROVED = "APPROVED";
    private static final String REJECTED = "REJECTED";
    @Resource private UserRegistrationDao registrationDao;
    @Resource private UserRegistrationAuditDao auditDao;
    @Resource private EmployeeService employeeService;
    @Resource private EmployeeManager employeeManager;
    @Resource private EmployeeWeixinBindingDao bindingDao;
    @Resource private WeixinAuthService weixinAuthService;
    @Resource private WeixinMiniProgramConfig weixinConfig;
    @Resource private ApiEncryptService apiEncryptService;
    @Resource private SecurityPasswordService securityPasswordService;
    @Resource private RedisService redisService;

    public ResponseDTO<RegistrationVO> apply(RegisterApplyForm form, String ip) {
        String source = StringUtils.upperCase(StringUtils.trimToEmpty(form.getSourceType()));
        if (!"H5".equals(source) && !"WEIXIN_MP".equals(source)) return ResponseDTO.userErrorParam("注册来源不正确");
        String rateKey = redisService.generateRedisKey("register:apply:", StringUtils.defaultString(ip, "unknown"));
        if (!redisService.getLock(rateKey, 5000)) return ResponseDTO.userErrorParam("提交过于频繁，请稍后重试");
        if (employeeService.getByLoginName(form.getLoginName()) != null) return ResponseDTO.userErrorParam("登录账号已存在");
        if (employeeService.getByPhone(form.getPhone()) != null) return ResponseDTO.userErrorParam("手机号已存在");
        Long duplicate = registrationDao.selectCount(new LambdaQueryWrapper<UserRegistrationEntity>()
                .eq(UserRegistrationEntity::getStatus, PENDING)
                .and(w -> w.eq(UserRegistrationEntity::getLoginName, form.getLoginName()).or()
                        .eq(UserRegistrationEntity::getPhone, form.getPhone())));
        if (duplicate != null && duplicate > 0) return ResponseDTO.userErrorParam("该账号或手机号已有待审核申请");

        String plainPassword = apiEncryptService.decrypt(form.getPassword());
        ResponseDTO<String> complexity = securityPasswordService.validatePasswordComplexity(plainPassword);
        if (!complexity.getOk()) return ResponseDTO.error(complexity);
        WeixinIdentity identity = null;
        if ("WEIXIN_MP".equals(source)) {
            try {
                identity = weixinAuthService.consumeTicket(form.getBindTicket());
            } catch (IllegalArgumentException exception) {
                return ResponseDTO.userErrorParam(exception.getMessage());
            }
        }

        UserRegistrationEntity entity = new UserRegistrationEntity();
        entity.setApplicationNo(buildApplicationNo());
        entity.setSourceType(source);
        entity.setLoginName(StringUtils.trim(form.getLoginName()));
        entity.setLoginPwd(SecurityPasswordService.getEncryptPwd(plainPassword));
        entity.setActualName(StringUtils.trim(form.getActualName()));
        entity.setPhone(StringUtils.trim(form.getPhone()));
        entity.setEmail(StringUtils.trimToNull(form.getEmail()));
        entity.setStatus(PENDING);
        entity.setCreateIp(ip);
        if (identity != null) {
            entity.setWeixinAppId(identity.getAppId());
            entity.setWeixinOpenId(identity.getOpenId());
            entity.setWeixinUnionId(identity.getUnionId());
        }
        try {
            registrationDao.insert(entity);
        } catch (DuplicateKeyException exception) {
            return ResponseDTO.userErrorParam("申请已提交，请勿重复操作");
        }
        saveAudit(entity.getRegistrationId(), "SUBMIT", null, null, PENDING, "提交注册申请", ip);
        return ResponseDTO.ok(toVO(entity));
    }

    public ResponseDTO<RegistrationVO> status(RegisterStatusForm form) {
        UserRegistrationEntity entity = registrationDao.selectOne(new LambdaQueryWrapper<UserRegistrationEntity>()
                .eq(UserRegistrationEntity::getApplicationNo, form.getApplicationNo())
                .eq(UserRegistrationEntity::getPhone, form.getPhone()).last("LIMIT 1"));
        return entity == null ? ResponseDTO.userErrorParam("未找到对应申请") : ResponseDTO.ok(toVO(entity));
    }

    @Transactional(rollbackFor = Throwable.class)
    public ResponseDTO<RegistrationVO> resubmit(RegisterResubmitForm form, String ip) {
        UserRegistrationEntity found = registrationDao.selectOne(new LambdaQueryWrapper<UserRegistrationEntity>()
                .eq(UserRegistrationEntity::getApplicationNo, form.getApplicationNo())
                .eq(UserRegistrationEntity::getPhone, form.getPhone()).last("LIMIT 1"));
        if (found == null) return ResponseDTO.userErrorParam("未找到对应申请");
        UserRegistrationEntity entity = registrationDao.selectForUpdate(found.getRegistrationId());
        if (!REJECTED.equals(entity.getStatus())) return ResponseDTO.userErrorParam("只有已驳回申请可以重新提交");
        if (employeeService.getByLoginName(form.getLoginName()) != null) return ResponseDTO.userErrorParam("登录账号已存在");
        if (employeeService.getByPhone(form.getPhone()) != null) return ResponseDTO.userErrorParam("手机号已存在");
        Long pendingDuplicate = registrationDao.selectCount(new LambdaQueryWrapper<UserRegistrationEntity>()
                .eq(UserRegistrationEntity::getStatus, PENDING)
                .and(w -> w.eq(UserRegistrationEntity::getLoginName, form.getLoginName()).or()
                        .eq(UserRegistrationEntity::getPhone, form.getPhone())));
        if (pendingDuplicate != null && pendingDuplicate > 0) return ResponseDTO.userErrorParam("该账号或手机号已有其他待审核申请");
        String plainPassword = apiEncryptService.decrypt(form.getPassword());
        ResponseDTO<String> complexity = securityPasswordService.validatePasswordComplexity(plainPassword);
        if (!complexity.getOk()) return ResponseDTO.error(complexity);
        if ("WEIXIN_MP".equals(entity.getSourceType()) && StringUtils.isNotBlank(form.getBindTicket())) {
            try {
                WeixinIdentity identity = weixinAuthService.consumeTicket(form.getBindTicket());
                entity.setWeixinAppId(identity.getAppId());
                entity.setWeixinOpenId(identity.getOpenId());
                entity.setWeixinUnionId(identity.getUnionId());
            } catch (IllegalArgumentException exception) { return ResponseDTO.userErrorParam(exception.getMessage()); }
        }
        entity.setLoginName(StringUtils.trim(form.getLoginName()));
        entity.setLoginPwd(SecurityPasswordService.getEncryptPwd(plainPassword));
        entity.setActualName(StringUtils.trim(form.getActualName()));
        entity.setEmail(StringUtils.trimToNull(form.getEmail()));
        entity.setStatus(PENDING);
        entity.setReviewUserId(null);
        entity.setReviewTime(null);
        entity.setReviewReason(null);
        registrationDao.updateById(entity);
        saveAudit(entity.getRegistrationId(), "RESUBMIT", null, REJECTED, PENDING, "修改资料后重新提交", ip);
        return ResponseDTO.ok(toVO(entity));
    }
    public ResponseDTO<PageResult<RegistrationVO>> query(RegistrationQueryForm form) {
        Page<UserRegistrationEntity> page = new Page<>(form.getPageNum(), form.getPageSize());
        LambdaQueryWrapper<UserRegistrationEntity> wrapper = new LambdaQueryWrapper<UserRegistrationEntity>()
                .eq(StringUtils.isNotBlank(form.getStatus()), UserRegistrationEntity::getStatus, form.getStatus())
                .eq(StringUtils.isNotBlank(form.getSourceType()), UserRegistrationEntity::getSourceType, form.getSourceType())
                .and(StringUtils.isNotBlank(form.getKeywords()), w -> w.like(UserRegistrationEntity::getApplicationNo, form.getKeywords())
                        .or().like(UserRegistrationEntity::getLoginName, form.getKeywords())
                        .or().like(UserRegistrationEntity::getActualName, form.getKeywords())
                        .or().like(UserRegistrationEntity::getPhone, form.getKeywords()))
                .orderByDesc(UserRegistrationEntity::getCreateTime);
        registrationDao.selectPage(page, wrapper);
        List<RegistrationVO> list = page.getRecords().stream().map(this::toVO).collect(Collectors.toList());
        return ResponseDTO.ok(SmartPageUtil.convert2PageResult(page, list));
    }

    public ResponseDTO<Map<String, Long>> statistics() {
        Map<String, Long> result = new LinkedHashMap<>();
        result.put("pending", countStatus(PENDING));
        result.put("approved", countStatus(APPROVED));
        result.put("rejected", countStatus(REJECTED));
        result.put("today", registrationDao.selectCount(new LambdaQueryWrapper<UserRegistrationEntity>()
                .ge(UserRegistrationEntity::getCreateTime, LocalDate.now().atStartOfDay())));
        return ResponseDTO.ok(result);
    }

    public ResponseDTO<RegistrationDetailVO> detail(Long registrationId) {
        UserRegistrationEntity entity = registrationDao.selectById(registrationId);
        if (entity == null) return ResponseDTO.userErrorParam("注册申请不存在");
        RegistrationDetailVO detail = SmartBeanUtil.copy(toVO(entity), RegistrationDetailVO.class);
        detail.setAuditList(auditDao.selectList(new LambdaQueryWrapper<UserRegistrationAuditEntity>()
                .eq(UserRegistrationAuditEntity::getRegistrationId, registrationId)
                .orderByAsc(UserRegistrationAuditEntity::getCreateTime)));
        return ResponseDTO.ok(detail);
    }

    @Transactional(rollbackFor = Throwable.class)
    public ResponseDTO<String> approve(RegistrationReviewForm form, Long reviewerId, String ip) {
        UserRegistrationEntity registration = registrationDao.selectForUpdate(form.getRegistrationId());
        if (registration == null) return ResponseDTO.userErrorParam("注册申请不存在");
        if (!PENDING.equals(registration.getStatus())) return ResponseDTO.userErrorParam("该申请已处理，请勿重复审核");
        if (employeeService.getByLoginName(registration.getLoginName()) != null) return ResponseDTO.userErrorParam("登录账号已存在，无法通过");
        if (employeeService.getByPhone(registration.getPhone()) != null) return ResponseDTO.userErrorParam("手机号已存在，无法通过");

        EmployeeEntity employee = new EmployeeEntity();
        employee.setLoginName(registration.getLoginName());
        employee.setLoginPwd(registration.getLoginPwd());
        employee.setActualName(registration.getActualName());
        employee.setGender(0);
        employee.setPhone(registration.getPhone());
        employee.setEmail(registration.getEmail());
        employee.setDepartmentId(form.getDepartmentId() == null ? weixinConfig.getDefaultDepartmentId() : form.getDepartmentId());
        employee.setAdministratorFlag(false);
        employee.setDisabledFlag(false);
        employee.setDeletedFlag(false);
        employee.setRemark("注册审核通过：" + registration.getApplicationNo());
        Long roleId = form.getRoleId() == null ? weixinConfig.getDefaultRoleId() : form.getRoleId();
        employeeManager.saveEmployee(employee, Collections.singletonList(roleId));

        if (StringUtils.isNotBlank(registration.getWeixinOpenId())) {
            WeixinIdentity identity = new WeixinIdentity();
            identity.setAppId(registration.getWeixinAppId());
            identity.setOpenId(registration.getWeixinOpenId());
            identity.setUnionId(registration.getWeixinUnionId());
            bindingDao.insert(weixinAuthService.newBinding(employee.getEmployeeId(), identity, ip));
        }
        registration.setStatus(APPROVED);
        registration.setEmployeeId(employee.getEmployeeId());
        registration.setReviewUserId(reviewerId);
        registration.setReviewTime(LocalDateTime.now());
        registration.setReviewReason(StringUtils.defaultIfBlank(form.getReason(), "审核通过"));
        registrationDao.updateById(registration);
        saveAudit(registration.getRegistrationId(), "APPROVE", reviewerId, PENDING, APPROVED, registration.getReviewReason(), ip);
        return ResponseDTO.okMsg("审核通过，正式账号已创建");
    }

    @Transactional(rollbackFor = Throwable.class)
    public ResponseDTO<String> reject(RegistrationReviewForm form, Long reviewerId, String ip) {
        if (StringUtils.isBlank(form.getReason())) return ResponseDTO.userErrorParam("驳回原因不能为空");
        UserRegistrationEntity registration = registrationDao.selectForUpdate(form.getRegistrationId());
        if (registration == null) return ResponseDTO.userErrorParam("注册申请不存在");
        if (!PENDING.equals(registration.getStatus())) return ResponseDTO.userErrorParam("该申请已处理，请勿重复审核");
        registration.setStatus(REJECTED);
        registration.setReviewUserId(reviewerId);
        registration.setReviewTime(LocalDateTime.now());
        registration.setReviewReason(form.getReason());
        registrationDao.updateById(registration);
        saveAudit(registration.getRegistrationId(), "REJECT", reviewerId, PENDING, REJECTED, form.getReason(), ip);
        return ResponseDTO.okMsg("已驳回注册申请");
    }

    private long countStatus(String status) {
        Long count = registrationDao.selectCount(new LambdaQueryWrapper<UserRegistrationEntity>()
                .eq(UserRegistrationEntity::getStatus, status));
        return count == null ? 0L : count;
    }

    private RegistrationVO toVO(UserRegistrationEntity entity) {
        RegistrationVO vo = SmartBeanUtil.copy(entity, RegistrationVO.class);
        vo.setWeixinBoundFlag(StringUtils.isNotBlank(entity.getWeixinOpenId()));
        return vo;
    }

    private void saveAudit(Long registrationId, String operation, Long operator, String before,
                           String after, String reason, String ip) {
        UserRegistrationAuditEntity audit = new UserRegistrationAuditEntity();
        audit.setRegistrationId(registrationId);
        audit.setOperationType(operation);
        audit.setOperatorUserId(operator);
        audit.setBeforeStatus(before);
        audit.setAfterStatus(after);
        audit.setOperationReason(reason);
        audit.setOperationIp(ip);
        auditDao.insert(audit);
    }

    private String buildApplicationNo() {
        return "REG" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%04d", new Random().nextInt(10000));
    }
}

