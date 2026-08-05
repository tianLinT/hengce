package net.lab1024.sa.admin.module.business.quant.notification.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.notification.dao.QuantPushNotificationDao;
import net.lab1024.sa.admin.module.business.quant.notification.dao.QuantPushNotificationSilenceDao;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushNotificationEntity;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushNotificationSilenceEntity;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 管理“今天不再提醒此标的”的用户级临时静默规则。 */
@Service
public class QuantPushNotificationSilenceService {

    @Resource private QuantPushNotificationSilenceDao silenceDao;
    @Resource private QuantPushNotificationDao notificationDao;
    @Resource private QuantSecurityDao securityDao;

    public boolean isSilenced(Long employeeId, Long securityId, LocalDate day) {
        if (employeeId == null || securityId == null || day == null) return false;
        Long count = silenceDao.selectCount(new LambdaQueryWrapper<QuantPushNotificationSilenceEntity>()
                .eq(QuantPushNotificationSilenceEntity::getEmployeeId, employeeId)
                .eq(QuantPushNotificationSilenceEntity::getSecurityId, securityId)
                .eq(QuantPushNotificationSilenceEntity::getSilenceDate, day));
        return count != null && count > 0;
    }

    public List<QuantPushNotificationSilenceEntity> listToday(Long employeeId) {
        return silenceDao.selectList(new LambdaQueryWrapper<QuantPushNotificationSilenceEntity>()
                .eq(QuantPushNotificationSilenceEntity::getEmployeeId, employeeId)
                .eq(QuantPushNotificationSilenceEntity::getSilenceDate, LocalDate.now())
                .orderByDesc(QuantPushNotificationSilenceEntity::getSilenceId));
    }

    public QuantPushNotificationSilenceEntity silenceToday(Long employeeId, Long notificationId) {
        QuantPushNotificationEntity notification = notificationDao.selectOne(
                new LambdaQueryWrapper<QuantPushNotificationEntity>()
                        .eq(QuantPushNotificationEntity::getNotificationId, notificationId)
                        .eq(QuantPushNotificationEntity::getEmployeeId, employeeId)
                        .last("LIMIT 1"));
        if (notification == null) throw new BusinessException("通知不存在或不属于当前用户");
        if (notification.getSecurityId() == null) throw new BusinessException("该通知没有可静默的标的信息");

        LocalDate today = LocalDate.now();
        QuantPushNotificationSilenceEntity existing = find(employeeId, notification.getSecurityId(), today);
        if (existing != null) return existing;
        QuantSecurityEntity security = securityDao.selectById(notification.getSecurityId());
        LocalDateTime now = LocalDateTime.now();
        QuantPushNotificationSilenceEntity entity = new QuantPushNotificationSilenceEntity();
        entity.setEmployeeId(employeeId);
        entity.setSecurityId(notification.getSecurityId());
        entity.setSilenceDate(today);
        entity.setSourceNotificationId(notificationId);
        entity.setSecurityName(security == null ? "未知标的" : StringUtils.defaultIfBlank(security.getSecurityName(), "未知标的"));
        entity.setSymbol(security == null ? "--" : StringUtils.defaultIfBlank(security.getSymbol(), security.getCode()));
        entity.setReason("用户选择今天不再提醒此标的");
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        try {
            silenceDao.insert(entity);
            return entity;
        } catch (DuplicateKeyException duplicate) {
            return find(employeeId, notification.getSecurityId(), today);
        }
    }

    public void cancelToday(Long employeeId, Long securityId) {
        silenceDao.delete(new LambdaQueryWrapper<QuantPushNotificationSilenceEntity>()
                .eq(QuantPushNotificationSilenceEntity::getEmployeeId, employeeId)
                .eq(QuantPushNotificationSilenceEntity::getSecurityId, securityId)
                .eq(QuantPushNotificationSilenceEntity::getSilenceDate, LocalDate.now()));
    }

    private QuantPushNotificationSilenceEntity find(Long employeeId, Long securityId, LocalDate day) {
        return silenceDao.selectOne(new LambdaQueryWrapper<QuantPushNotificationSilenceEntity>()
                .eq(QuantPushNotificationSilenceEntity::getEmployeeId, employeeId)
                .eq(QuantPushNotificationSilenceEntity::getSecurityId, securityId)
                .eq(QuantPushNotificationSilenceEntity::getSilenceDate, day)
                .last("LIMIT 1"));
    }
}
