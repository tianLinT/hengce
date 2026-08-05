package net.lab1024.sa.admin.module.business.quant.notification.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.notification.client.PushPlusClient;
import net.lab1024.sa.admin.module.business.quant.notification.config.PushPlusNotificationConfig;
import net.lab1024.sa.admin.module.business.quant.notification.dao.QuantPushPlusRecipientBindingDao;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushPlusRecipientBindingEntity;
import net.lab1024.sa.admin.module.business.quant.notification.domain.form.QuantPushPlusBindingSaveForm;
import net.lab1024.sa.admin.module.business.quant.notification.domain.form.QuantPushPlusSelfManualForm;
import net.lab1024.sa.admin.module.business.quant.notification.domain.vo.QuantPushPlusBindingVO;
import net.lab1024.sa.admin.module.business.quant.notification.domain.vo.QuantPushPlusEmployeeOptionVO;
import net.lab1024.sa.admin.module.system.employee.dao.EmployeeDao;
import net.lab1024.sa.admin.module.system.employee.domain.entity.EmployeeEntity;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 管理系统用户与PushPlus管理员本人、好友令牌之间的一对一接收关系。 */
@Service
public class QuantPushPlusRecipientBindingService {

    public static final String TYPE_OWNER = "OWNER";
    public static final String TYPE_FRIEND = "FRIEND";
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Resource private QuantPushPlusRecipientBindingDao bindingDao;
    @Resource private EmployeeDao employeeDao;
    @Resource private PushPlusNotificationConfig config;
    @Resource private PushPlusClient pushPlusClient;

    /** 返回所有可进入定时扫描的接收人；好友必须启用且测试成功。 */
    public List<QuantPushPlusRecipientBindingEntity> listScannableBindings() {
        ensureOwnerBinding();
        return bindingDao.selectList(new LambdaQueryWrapper<QuantPushPlusRecipientBindingEntity>()
                .eq(QuantPushPlusRecipientBindingEntity::getDeletedFlag, false)
                .eq(QuantPushPlusRecipientBindingEntity::getEnabledFlag, true)
                .eq(QuantPushPlusRecipientBindingEntity::getVerifiedFlag, true)
                .orderByAsc(QuantPushPlusRecipientBindingEntity::getBindingId));
    }

    /** 查询某用户当前可用的接收关系。 */
    public QuantPushPlusRecipientBindingEntity getScannableByEmployee(Long employeeId) {
        if (config.isOwnerEmployee(employeeId)) ensureOwnerBinding();
        QuantPushPlusRecipientBindingEntity binding = findByEmployee(employeeId);
        if (binding == null || Boolean.TRUE.equals(binding.getDeletedFlag())
                || !Boolean.TRUE.equals(binding.getEnabledFlag()) || !Boolean.TRUE.equals(binding.getVerifiedFlag())) {
            return null;
        }
        return binding;
    }

    /** 查询用户绑定，供当前用户主动测试使用，不要求已经启用或验证。 */
    public QuantPushPlusRecipientBindingEntity getByEmployee(Long employeeId) {
        if (config.isOwnerEmployee(employeeId)) ensureOwnerBinding();
        QuantPushPlusRecipientBindingEntity binding = findByEmployee(employeeId);
        return binding == null || Boolean.TRUE.equals(binding.getDeletedFlag()) ? null : binding;
    }

    /** 重试发送前重新校验接收关系，避免停用或换绑后继续投递旧任务。 */
    public QuantPushPlusRecipientBindingEntity getScannableById(Long bindingId, Long employeeId) {
        if (bindingId == null) return null;
        QuantPushPlusRecipientBindingEntity binding = bindingDao.selectById(bindingId);
        if (binding == null || !binding.getEmployeeId().equals(employeeId)
                || Boolean.TRUE.equals(binding.getDeletedFlag())
                || !Boolean.TRUE.equals(binding.getEnabledFlag()) || !Boolean.TRUE.equals(binding.getVerifiedFlag())) {
            return null;
        }
        return binding;
    }

    public List<QuantPushPlusBindingVO> listBindings() {
        ensureOwnerBinding();
        List<QuantPushPlusRecipientBindingEntity> bindings = bindingDao.selectList(
                new LambdaQueryWrapper<QuantPushPlusRecipientBindingEntity>()
                        .eq(QuantPushPlusRecipientBindingEntity::getDeletedFlag, false)
                        .orderByAsc(QuantPushPlusRecipientBindingEntity::getBindingId));
        Set<Long> employeeIds = new HashSet<>();
        for (QuantPushPlusRecipientBindingEntity binding : bindings) employeeIds.add(binding.getEmployeeId());
        Map<Long, EmployeeEntity> employeeMap = new HashMap<>();
        if (!employeeIds.isEmpty()) {
            for (EmployeeEntity employee : employeeDao.selectBatchIds(employeeIds)) {
                employeeMap.put(employee.getEmployeeId(), employee);
            }
        }
        List<QuantPushPlusBindingVO> result = new ArrayList<>();
        for (QuantPushPlusRecipientBindingEntity binding : bindings) {
            result.add(toVO(binding, employeeMap.get(binding.getEmployeeId())));
        }
        return result;
    }

    public List<QuantPushPlusEmployeeOptionVO> listEmployeeOptions() {
        ensureOwnerBinding();
        List<QuantPushPlusRecipientBindingEntity> bindings = bindingDao.selectList(
                new LambdaQueryWrapper<QuantPushPlusRecipientBindingEntity>()
                        .eq(QuantPushPlusRecipientBindingEntity::getDeletedFlag, false));
        Set<Long> boundIds = new HashSet<>();
        for (QuantPushPlusRecipientBindingEntity binding : bindings) boundIds.add(binding.getEmployeeId());
        List<EmployeeEntity> employees = employeeDao.selectList(new LambdaQueryWrapper<EmployeeEntity>()
                .eq(EmployeeEntity::getDeletedFlag, false)
                .orderByDesc(EmployeeEntity::getAdministratorFlag)
                .orderByAsc(EmployeeEntity::getEmployeeId));
        List<QuantPushPlusEmployeeOptionVO> result = new ArrayList<>();
        for (EmployeeEntity employee : employees) {
            result.add(new QuantPushPlusEmployeeOptionVO(employee.getEmployeeId(), employee.getLoginName(),
                    employee.getActualName(), employee.getAdministratorFlag(), boundIds.contains(employee.getEmployeeId())));
        }
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long save(QuantPushPlusBindingSaveForm form, Long operatorId) {
        EmployeeEntity employee = employeeDao.selectById(form.getEmployeeId());
        if (employee == null || Boolean.TRUE.equals(employee.getDeletedFlag())) throw new BusinessException("系统用户不存在");
        boolean owner = config.isOwnerEmployee(form.getEmployeeId());
        QuantPushPlusRecipientBindingEntity binding = form.getBindingId() == null
                ? findByEmployee(form.getEmployeeId()) : bindingDao.selectById(form.getBindingId());
        if (binding != null && !binding.getEmployeeId().equals(form.getEmployeeId())) {
            throw new BusinessException("绑定ID与系统用户不一致");
        }
        boolean insert = binding == null;
        LocalDateTime now = LocalDateTime.now();
        if (insert) {
            binding = new QuantPushPlusRecipientBindingEntity();
            binding.setEmployeeId(form.getEmployeeId());
            binding.setCreatedBy(operatorId);
            binding.setCreateTime(now);
        }
        binding.setRecipientType(owner ? TYPE_OWNER : TYPE_FRIEND);
        binding.setFriendName(owner ? StringUtils.defaultIfBlank(employee.getActualName(), "管理员本人")
                : StringUtils.defaultIfBlank(form.getFriendName(), employee.getActualName()));
        binding.setEnabledFlag(form.getEnabledFlag() == null || form.getEnabledFlag());
        binding.setRemark(StringUtils.trimToNull(form.getRemark()));
        binding.setDeletedFlag(false);
        binding.setUpdateTime(now);
        if (owner) {
            binding.setFriendToken(null);
            binding.setVerifiedFlag(config.isProfileConfigured(config.primaryProfile()));
        } else {
            String token = normalizeToken(form.getFriendToken());
            if (insert && token == null) throw new BusinessException("普通用户必须填写PushPlus好友令牌");
            if (token != null) {
                QuantPushPlusRecipientBindingEntity duplicate = bindingDao.selectOne(
                        new LambdaQueryWrapper<QuantPushPlusRecipientBindingEntity>()
                                .eq(QuantPushPlusRecipientBindingEntity::getFriendToken, token)
                                .ne(QuantPushPlusRecipientBindingEntity::getEmployeeId, form.getEmployeeId())
                                .eq(QuantPushPlusRecipientBindingEntity::getDeletedFlag, false).last("LIMIT 1"));
                if (duplicate != null) throw new BusinessException("该PushPlus好友令牌已经绑定其他系统用户");
            }
            if (token != null && !token.equals(binding.getFriendToken())) {
                binding.setFriendToken(token);
                binding.setVerifiedFlag(false);
                binding.setLastTestStatus(null);
                binding.setLastTestMessage(null);
                binding.setLastTestTime(null);
            }
            if (StringUtils.isBlank(binding.getFriendToken())) throw new BusinessException("普通用户必须填写PushPlus好友令牌");
            if (binding.getVerifiedFlag() == null) binding.setVerifiedFlag(false);
        }
        if (insert) bindingDao.insert(binding); else bindingDao.updateById(binding);
        return binding.getBindingId();
    }

    public void updateEnabled(Long bindingId, boolean enabled) {
        QuantPushPlusRecipientBindingEntity binding = required(bindingId);
        if (enabled && TYPE_FRIEND.equals(binding.getRecipientType()) && !Boolean.TRUE.equals(binding.getVerifiedFlag())) {
            throw new BusinessException("请先测试好友令牌，测试成功后才能启用");
        }
        binding.setEnabledFlag(enabled);
        binding.setUpdateTime(LocalDateTime.now());
        bindingDao.updateById(binding);
    }

    public void delete(Long bindingId) {
        QuantPushPlusRecipientBindingEntity binding = required(bindingId);
        if (TYPE_OWNER.equals(binding.getRecipientType()) || config.isOwnerEmployee(binding.getEmployeeId())) {
            throw new BusinessException("管理员本人接收关系不能删除");
        }
        binding.setEnabledFlag(false);
        binding.setDeletedFlag(true);
        binding.setUpdateTime(LocalDateTime.now());
        bindingDao.updateById(binding);
    }

    /** 测试成功即标记好友令牌已验证；好友推送始终使用管理员会员Token。 */
    public PushPlusClient.SendResult test(Long bindingId, String requestedProfile) {
        QuantPushPlusRecipientBindingEntity binding = required(bindingId);
        boolean owner = TYPE_OWNER.equals(binding.getRecipientType());
        String profile = owner ? normalizeProfile(requestedProfile) : "MEMBER";
        if (!config.isProfileConfigured(profile)) throw new BusinessException("所需PushPlus发送Token尚未配置");
        if (!owner && StringUtils.isBlank(binding.getFriendToken())) throw new BusinessException("好友令牌为空");
        String content = "<h3>恒策量化 多用户提醒测试</h3><p>接收人：" + escape(binding.getFriendName())
                + "</p><p>接收方式：" + (owner ? "管理员本人" : "PushPlus好友")
                + "</p><p>时间：" + TIME_FORMAT.format(LocalDateTime.now())
                + "</p><p>测试成功后，系统只会推送该用户自己的现有持仓信号。</p>"
                + "<p><b>仅供研究和人工决策参考，不构成投资建议。</b></p>";
        PushPlusClient.SendResult result = pushPlusClient.send(profile,
                owner ? null : binding.getFriendToken(), "[恒策量化] 多用户提醒绑定测试", content);
        binding.setLastTestStatus(result.isSuccess() ? "SUCCESS" : "FAILED");
        binding.setLastTestMessage(truncate(result.getProviderMessage(), 500));
        binding.setLastTestTime(LocalDateTime.now());
        if (result.isSuccess()) binding.setVerifiedFlag(true);
        binding.setUpdateTime(LocalDateTime.now());
        bindingDao.updateById(binding);
        return result;
    }

    /** 当前用户手工绑定好友令牌，不允许指定其他系统用户。 */
    public Long saveSelf(QuantPushPlusSelfManualForm selfForm, Long employeeId) {
        QuantPushPlusBindingSaveForm form = new QuantPushPlusBindingSaveForm();
        form.setEmployeeId(employeeId); form.setFriendName(selfForm.getFriendName());
        form.setFriendToken(selfForm.getFriendToken()); form.setEnabledFlag(false);
        form.setRemark("用户手工绑定"); return save(form, employeeId);
    }

    /** 扫码回调写入好友令牌，初始保持停用，自动测试成功后才启用。 */
    @Transactional(rollbackFor = Exception.class)
    public Long bindFromInvite(Long employeeId, String friendToken, String friendName) {
        if (config.isOwnerEmployee(employeeId)) throw new BusinessException("管理员本人不能绑定为PushPlus好友");
        EmployeeEntity employee = employeeDao.selectById(employeeId);
        if (employee == null || Boolean.TRUE.equals(employee.getDeletedFlag())) throw new BusinessException("系统用户不存在");
        String token = normalizeToken(friendToken);
        if (token == null) throw new BusinessException("好友令牌格式不正确");
        QuantPushPlusRecipientBindingEntity duplicate = bindingDao.selectOne(
                new LambdaQueryWrapper<QuantPushPlusRecipientBindingEntity>()
                        .eq(QuantPushPlusRecipientBindingEntity::getFriendToken, token)
                        .ne(QuantPushPlusRecipientBindingEntity::getEmployeeId, employeeId)
                        .eq(QuantPushPlusRecipientBindingEntity::getDeletedFlag, false).last("LIMIT 1"));
        if (duplicate != null) throw new BusinessException("该PushPlus好友已经绑定其他系统用户");
        QuantPushPlusRecipientBindingEntity binding = findByEmployee(employeeId);
        LocalDateTime now = LocalDateTime.now();
        boolean insert = binding == null;
        if (insert) {
            binding = new QuantPushPlusRecipientBindingEntity(); binding.setEmployeeId(employeeId);
            binding.setCreatedBy(employeeId); binding.setCreateTime(now);
        }
        binding.setRecipientType(TYPE_FRIEND); binding.setFriendToken(token);
        binding.setFriendName(StringUtils.defaultIfBlank(StringUtils.trimToNull(friendName), employee.getActualName()));
        binding.setEnabledFlag(false); binding.setVerifiedFlag(false); binding.setDeletedFlag(false);
        binding.setLastTestStatus(null); binding.setLastTestMessage(null); binding.setLastTestTime(null);
        binding.setRemark("PushPlus二维码自动绑定"); binding.setUpdateTime(now);
        if (insert) bindingDao.insert(binding); else bindingDao.updateById(binding);
        return binding.getBindingId();
    }

    public PushPlusClient.SendResult testForEmployee(Long employeeId) {
        QuantPushPlusRecipientBindingEntity binding = getByEmployee(employeeId);
        if (binding == null) throw new BusinessException("尚未绑定PushPlus提醒");
        return test(binding.getBindingId(), "AUTO");
    }

    public void updateEnabledForEmployee(Long employeeId, boolean enabled) {
        QuantPushPlusRecipientBindingEntity binding = getByEmployee(employeeId);
        if (binding == null) throw new BusinessException("尚未绑定PushPlus提醒");
        updateEnabled(binding.getBindingId(), enabled);
    }

    public void deleteForEmployee(Long employeeId) {
        QuantPushPlusRecipientBindingEntity binding = getByEmployee(employeeId);
        if (binding == null) return;
        if (!binding.getEmployeeId().equals(employeeId)) throw new BusinessException("无权操作该绑定");
        delete(binding.getBindingId());
    }

    public String recipientMask(QuantPushPlusRecipientBindingEntity binding) {
        if (binding == null) return "未知接收人";
        if (TYPE_OWNER.equals(binding.getRecipientType())) return "管理员本人";
        return StringUtils.defaultIfBlank(binding.getFriendName(), "PushPlus好友") + " · " + maskToken(binding.getFriendToken());
    }

    private void ensureOwnerBinding() {
        Long employeeId = config.getOwnerEmployeeId();
        if (employeeId == null || employeeDao.selectById(employeeId) == null) return;
        QuantPushPlusRecipientBindingEntity existing = findByEmployee(employeeId);
        boolean configured = config.isProfileConfigured(config.primaryProfile());
        if (existing != null) {
            boolean changed = !TYPE_OWNER.equals(existing.getRecipientType()) || StringUtils.isNotBlank(existing.getFriendToken())
                    || Boolean.TRUE.equals(existing.getDeletedFlag()) || !Boolean.TRUE.equals(existing.getEnabledFlag())
                    || configured != Boolean.TRUE.equals(existing.getVerifiedFlag());
            if (!changed) return;
            existing.setRecipientType(TYPE_OWNER);
            existing.setFriendToken(null);
            existing.setEnabledFlag(true);
            existing.setVerifiedFlag(configured);
            existing.setDeletedFlag(false);
            existing.setUpdateTime(LocalDateTime.now());
            bindingDao.updateById(existing);
            return;
        }
        QuantPushPlusRecipientBindingEntity owner = new QuantPushPlusRecipientBindingEntity();
        owner.setEmployeeId(employeeId);
        owner.setRecipientType(TYPE_OWNER);
        owner.setFriendName("管理员本人");
        owner.setEnabledFlag(true);
        owner.setVerifiedFlag(configured);
        owner.setDeletedFlag(false);
        owner.setCreatedBy(employeeId);
        owner.setCreateTime(LocalDateTime.now());
        owner.setUpdateTime(LocalDateTime.now());
        try { bindingDao.insert(owner); } catch (DuplicateKeyException ignored) { /* 并发初始化时由另一请求完成。 */ }
    }

    private QuantPushPlusRecipientBindingEntity findByEmployee(Long employeeId) {
        if (employeeId == null) return null;
        return bindingDao.selectOne(new LambdaQueryWrapper<QuantPushPlusRecipientBindingEntity>()
                .eq(QuantPushPlusRecipientBindingEntity::getEmployeeId, employeeId).last("LIMIT 1"));
    }

    private QuantPushPlusRecipientBindingEntity required(Long bindingId) {
        QuantPushPlusRecipientBindingEntity binding = bindingDao.selectById(bindingId);
        if (binding == null || Boolean.TRUE.equals(binding.getDeletedFlag())) throw new BusinessException("接收人绑定不存在");
        return binding;
    }

    private QuantPushPlusBindingVO toVO(QuantPushPlusRecipientBindingEntity binding, EmployeeEntity employee) {
        QuantPushPlusBindingVO vo = new QuantPushPlusBindingVO();
        vo.setBindingId(binding.getBindingId()); vo.setEmployeeId(binding.getEmployeeId());
        if (employee != null) {
            vo.setLoginName(employee.getLoginName()); vo.setActualName(employee.getActualName());
            vo.setAdministratorFlag(employee.getAdministratorFlag());
        }
        vo.setRecipientType(binding.getRecipientType()); vo.setFriendName(binding.getFriendName());
        vo.setFriendTokenConfigured(StringUtils.isNotBlank(binding.getFriendToken()));
        vo.setFriendTokenMasked(maskToken(binding.getFriendToken()));
        vo.setEnabledFlag(binding.getEnabledFlag()); vo.setVerifiedFlag(binding.getVerifiedFlag());
        vo.setLastTestStatus(binding.getLastTestStatus()); vo.setLastTestMessage(binding.getLastTestMessage());
        vo.setLastTestTime(binding.getLastTestTime()); vo.setRemark(binding.getRemark());
        vo.setCreateTime(binding.getCreateTime()); vo.setUpdateTime(binding.getUpdateTime());
        return vo;
    }

    private String normalizeProfile(String requested) {
        if ("FREE".equalsIgnoreCase(requested)) return "FREE";
        if ("MEMBER".equalsIgnoreCase(requested)) return "MEMBER";
        return config.primaryProfile();
    }

    private String normalizeToken(String value) {
        String token = StringUtils.trimToNull(value);
        if (token == null) return null;
        if (token.length() > 128 || token.matches(".*\\s+.*")) throw new BusinessException("好友令牌格式不正确");
        return token;
    }

    private String maskToken(String token) {
        if (StringUtils.isBlank(token)) return "--";
        String value = token.trim();
        if (value.length() <= 8) return "********";
        return value.substring(0, 4) + "********" + value.substring(value.length() - 4);
    }

    private String escape(String value) {
        return StringUtils.defaultString(value).replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    private String truncate(String value, int length) {
        if (value == null) return null;
        return value.length() <= length ? value : value.substring(0, length);
    }
}
