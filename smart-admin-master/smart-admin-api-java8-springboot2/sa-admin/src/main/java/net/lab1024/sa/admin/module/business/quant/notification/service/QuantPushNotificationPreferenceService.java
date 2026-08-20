package net.lab1024.sa.admin.module.business.quant.notification.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.notification.dao.QuantPushNotificationPreferenceDao;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushNotificationPreferenceEntity;
import net.lab1024.sa.admin.module.business.quant.notification.domain.form.QuantPushNotificationPreferenceToggleForm;
import net.lab1024.sa.admin.module.business.quant.notification.domain.vo.QuantPushNotificationPreferenceVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 当前用户PushPlus提醒类型偏好。默认全开，只保存用户主动关闭/修改的类型。 */
@Service
public class QuantPushNotificationPreferenceService {

    private static final List<Definition> DEFINITIONS = Arrays.asList(
            new Definition("BUY_PROBE", "试探加仓", "只推送已通过风控和冷却的试探买入/加仓观察信号", "NOTICE"),
            new Definition("ADD_POSITION", "加仓提醒", "只推送已通过日线方向、盘中确认和账户风控的加仓信号", "MEDIUM"),
            new Definition("REDUCE_POSITION", "减仓提醒", "持仓出现减仓或降低仓位参考时推送", "HIGH"),
            new Definition("SELL_EXIT", "退出提醒", "持仓出现退出/清仓参考时推送", "HIGH"),
            new Definition("STOP_LOSS", "止损预警", "持仓触发止损或高风险退出条件时推送，建议保持开启", "CRITICAL"),
            new Definition("DATA_RISK", "数据异常", "预留给行情延迟、数据源异常、数据质量不合格等系统风险提醒", "HIGH"),
            new Definition("SYSTEM_RISK", "系统异常", "预留给任务失败、推送失败、服务异常等系统运行提醒", "HIGH")
    );
    private static final Set<String> EVENT_TYPES = new HashSet<>();
    static {
        for (Definition definition : DEFINITIONS) EVENT_TYPES.add(definition.eventType);
    }

    @Resource private QuantPushNotificationPreferenceDao preferenceDao;

    public List<QuantPushNotificationPreferenceVO> list(Long employeeId) {
        Map<String, QuantPushNotificationPreferenceEntity> saved = new HashMap<>();
        List<QuantPushNotificationPreferenceEntity> rows = preferenceDao.selectList(new LambdaQueryWrapper<QuantPushNotificationPreferenceEntity>()
                .eq(QuantPushNotificationPreferenceEntity::getEmployeeId, employeeId));
        for (QuantPushNotificationPreferenceEntity row : rows) saved.put(row.getEventType(), row);
        List<QuantPushNotificationPreferenceVO> result = new ArrayList<>();
        for (Definition definition : DEFINITIONS) {
            QuantPushNotificationPreferenceEntity row = saved.get(definition.eventType);
            result.add(new QuantPushNotificationPreferenceVO(definition.eventType, definition.label,
                    definition.description, definition.severity, row == null || Boolean.TRUE.equals(row.getEnabledFlag())));
        }
        return result;
    }

    public boolean isEnabled(Long employeeId, String eventType) {
        String normalized = normalize(eventType);
        if (employeeId == null || normalized == null) return true;
        QuantPushNotificationPreferenceEntity row = preferenceDao.selectOne(new LambdaQueryWrapper<QuantPushNotificationPreferenceEntity>()
                .eq(QuantPushNotificationPreferenceEntity::getEmployeeId, employeeId)
                .eq(QuantPushNotificationPreferenceEntity::getEventType, normalized)
                .last("LIMIT 1"));
        return row == null || Boolean.TRUE.equals(row.getEnabledFlag());
    }

    @Transactional(rollbackFor = Exception.class)
    public QuantPushNotificationPreferenceVO toggle(Long employeeId, QuantPushNotificationPreferenceToggleForm form) {
        String eventType = normalize(form.getEventType());
        if (eventType == null) throw new BusinessException("不支持的提醒类型");
        LocalDateTime now = LocalDateTime.now();
        QuantPushNotificationPreferenceEntity row = preferenceDao.selectOne(new LambdaQueryWrapper<QuantPushNotificationPreferenceEntity>()
                .eq(QuantPushNotificationPreferenceEntity::getEmployeeId, employeeId)
                .eq(QuantPushNotificationPreferenceEntity::getEventType, eventType)
                .last("LIMIT 1"));
        if (row == null) {
            row = new QuantPushNotificationPreferenceEntity();
            row.setEmployeeId(employeeId);
            row.setEventType(eventType);
            row.setCreateTime(now);
        }
        row.setEnabledFlag(Boolean.TRUE.equals(form.getEnabledFlag()));
        row.setRemark(row.getEnabledFlag() ? "用户恢复该类提醒" : "用户暂停该类提醒");
        row.setUpdateTime(now);
        try {
            if (row.getPreferenceId() == null) preferenceDao.insert(row); else preferenceDao.updateById(row);
        } catch (DuplicateKeyException ignored) {
            QuantPushNotificationPreferenceEntity existing = preferenceDao.selectOne(new LambdaQueryWrapper<QuantPushNotificationPreferenceEntity>()
                    .eq(QuantPushNotificationPreferenceEntity::getEmployeeId, employeeId)
                    .eq(QuantPushNotificationPreferenceEntity::getEventType, eventType)
                    .last("LIMIT 1"));
            existing.setEnabledFlag(row.getEnabledFlag());
            existing.setRemark(row.getRemark());
            existing.setUpdateTime(now);
            preferenceDao.updateById(existing);
        }
        Definition definition = definition(eventType);
        return new QuantPushNotificationPreferenceVO(eventType, definition.label, definition.description,
                definition.severity, row.getEnabledFlag());
    }

    private String normalize(String eventType) {
        String value = StringUtils.upperCase(StringUtils.trimToNull(eventType));
        return EVENT_TYPES.contains(value) ? value : null;
    }

    private Definition definition(String eventType) {
        for (Definition definition : DEFINITIONS) if (definition.eventType.equals(eventType)) return definition;
        throw new BusinessException("不支持的提醒类型");
    }

    private static class Definition {
        private final String eventType;
        private final String label;
        private final String description;
        private final String severity;
        private Definition(String eventType, String label, String description, String severity) {
            this.eventType = eventType;
            this.label = label;
            this.description = description;
            this.severity = severity;
        }
    }
}