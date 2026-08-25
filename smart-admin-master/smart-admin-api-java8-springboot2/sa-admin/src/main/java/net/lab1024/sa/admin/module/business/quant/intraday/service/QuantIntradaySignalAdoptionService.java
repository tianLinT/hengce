package net.lab1024.sa.admin.module.business.quant.intraday.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantIntradayDecisionDao;
import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantIntradaySignalAdoptionDao;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayDecisionEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradaySignalAdoptionEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.form.QuantIntradaySignalAdoptionSaveForm;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradaySignalAdoptionVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** 盘中信号人工采纳记录服务。 */
@Service
public class QuantIntradaySignalAdoptionService {

    private static final Set<String> STATUSES = new HashSet<>(Arrays.asList("EXECUTED", "WATCHED", "IGNORED", "CANCELLED"));

    @Resource private QuantIntradayDecisionDao decisionDao;
    @Resource private QuantIntradaySignalAdoptionDao adoptionDao;
    @Resource private QuantSecurityDao securityDao;

    public QuantIntradaySignalAdoptionVO save(QuantIntradaySignalAdoptionSaveForm form) {
        Long employeeId = currentEmployeeId();
        String status = normalizeStatus(form.getAdoptionStatus());
        QuantIntradayDecisionEntity decision = ownedDecision(employeeId, form.getDecisionId());
        QuantIntradaySignalAdoptionEntity entity = adoptionDao.selectOne(new LambdaQueryWrapper<QuantIntradaySignalAdoptionEntity>()
                .eq(QuantIntradaySignalAdoptionEntity::getEmployeeId, employeeId)
                .eq(QuantIntradaySignalAdoptionEntity::getDecisionId, decision.getDecisionId())
                .last("LIMIT 1"));
        LocalDateTime now = LocalDateTime.now();
        if (entity == null) {
            entity = new QuantIntradaySignalAdoptionEntity();
            entity.setEmployeeId(employeeId);
            entity.setDecisionId(decision.getDecisionId());
            entity.setSecurityId(decision.getSecurityId());
            entity.setTraceId(decision.getTraceId());
            entity.setAction(decision.getAction());
            entity.setCreateTime(now);
        }
        entity.setAdoptionStatus(status);
        entity.setExecutionSide(resolveSide(decision.getAction(), status));
        entity.setExecutionPrice(scalePrice(resolvePrice(form, decision, status)));
        entity.setExecutionQuantity(scaleQuantity(resolveQuantity(form, decision, status)));
        entity.setExecutionAmount(scaleMoney(resolveAmount(form, entity)));
        entity.setExecutionTime("EXECUTED".equals(status) ? (form.getExecutionTime() == null ? now : form.getExecutionTime()) : form.getExecutionTime());
        entity.setRemark(trimToNull(form.getRemark(), 500));
        entity.setUpdateTime(now);
        if (entity.getAdoptionId() == null) adoptionDao.insert(entity);
        else adoptionDao.updateById(entity);
        return toVO(entity, decision, securityDao.selectById(decision.getSecurityId()));
    }

    public QuantIntradaySignalAdoptionVO getByDecision(Long decisionId) {
        Long employeeId = currentEmployeeId();
        ownedDecision(employeeId, decisionId);
        QuantIntradaySignalAdoptionEntity entity = adoptionDao.selectOne(new LambdaQueryWrapper<QuantIntradaySignalAdoptionEntity>()
                .eq(QuantIntradaySignalAdoptionEntity::getEmployeeId, employeeId)
                .eq(QuantIntradaySignalAdoptionEntity::getDecisionId, decisionId)
                .last("LIMIT 1"));
        if (entity == null) return null;
        return toVO(entity, decisionDao.selectById(decisionId), securityDao.selectById(entity.getSecurityId()));
    }

    public List<QuantIntradaySignalAdoptionVO> recent(Long securityId, int limit) {
        Long employeeId = currentEmployeeId();
        int capped = Math.max(1, Math.min(100, limit));
        return adoptionDao.selectList(new LambdaQueryWrapper<QuantIntradaySignalAdoptionEntity>()
                .eq(QuantIntradaySignalAdoptionEntity::getEmployeeId, employeeId)
                .eq(QuantIntradaySignalAdoptionEntity::getSecurityId, securityId)
                .orderByDesc(QuantIntradaySignalAdoptionEntity::getUpdateTime)
                .orderByDesc(QuantIntradaySignalAdoptionEntity::getAdoptionId)
                .last("LIMIT " + capped))
                .stream().map(entity -> toVO(entity, decisionDao.selectById(entity.getDecisionId()), securityDao.selectById(entity.getSecurityId())))
                .collect(Collectors.toList());
    }

    private QuantIntradayDecisionEntity ownedDecision(Long employeeId, Long decisionId) {
        QuantIntradayDecisionEntity decision = decisionDao.selectById(decisionId);
        if (decision == null || !employeeId.equals(decision.getEmployeeId())) throw new BusinessException("盘中决策不存在或无权访问");
        return decision;
    }

    private String normalizeStatus(String status) {
        String value = status == null ? "" : status.trim().toUpperCase();
        if (!STATUSES.contains(value)) throw new BusinessException("采纳状态不合法");
        return value;
    }

    private String resolveSide(String action, String status) {
        if (!"EXECUTED".equals(status)) return "NONE";
        if ("BUY_PROBE".equals(action) || "ADD_POSITION".equals(action)) return "BUY";
        if ("REDUCE_POSITION".equals(action) || "SELL_EXIT".equals(action) || "STOP_LOSS".equals(action)) return "SELL";
        return "NONE";
    }

    private BigDecimal resolvePrice(QuantIntradaySignalAdoptionSaveForm form, QuantIntradayDecisionEntity decision, String status) {
        if (!"EXECUTED".equals(status)) return null;
        return positive(form.getExecutionPrice()) ? form.getExecutionPrice() : decision.getCurrentPrice();
    }

    private BigDecimal resolveQuantity(QuantIntradaySignalAdoptionSaveForm form, QuantIntradayDecisionEntity decision, String status) {
        if (!"EXECUTED".equals(status)) return null;
        return positive(form.getExecutionQuantity()) ? form.getExecutionQuantity() : decision.getRecommendedTradeQuantity();
    }

    private BigDecimal resolveAmount(QuantIntradaySignalAdoptionSaveForm form, QuantIntradaySignalAdoptionEntity entity) {
        if (!"EXECUTED".equals(entity.getAdoptionStatus())) return null;
        if (positive(form.getExecutionAmount())) return form.getExecutionAmount();
        if (positive(entity.getExecutionPrice()) && positive(entity.getExecutionQuantity())) {
            return entity.getExecutionPrice().multiply(entity.getExecutionQuantity());
        }
        return null;
    }

    private QuantIntradaySignalAdoptionVO toVO(QuantIntradaySignalAdoptionEntity entity, QuantIntradayDecisionEntity decision, QuantSecurityEntity security) {
        QuantIntradaySignalAdoptionVO vo = new QuantIntradaySignalAdoptionVO();
        vo.setAdoptionId(entity.getAdoptionId());
        vo.setEmployeeId(entity.getEmployeeId());
        vo.setDecisionId(entity.getDecisionId());
        vo.setSecurityId(entity.getSecurityId());
        vo.setSymbol(security == null ? null : security.getSymbol());
        vo.setSecurityName(security == null ? null : security.getSecurityName());
        vo.setTraceId(entity.getTraceId());
        vo.setAction(entity.getAction());
        vo.setActionLabel(decision == null ? null : decision.getActionLabel());
        vo.setAdoptionStatus(entity.getAdoptionStatus());
        vo.setAdoptionStatusLabel(statusLabel(entity.getAdoptionStatus()));
        vo.setExecutionSide(entity.getExecutionSide());
        vo.setExecutionPrice(entity.getExecutionPrice());
        vo.setExecutionQuantity(entity.getExecutionQuantity());
        vo.setExecutionAmount(entity.getExecutionAmount());
        vo.setExecutionTime(entity.getExecutionTime());
        vo.setFollowPrice(entity.getFollowPrice());
        vo.setFollowReturnPct(entity.getFollowReturnPct());
        vo.setFollowCheckedTime(entity.getFollowCheckedTime());
        vo.setRemark(entity.getRemark());
        vo.setCreateTime(entity.getCreateTime());
        vo.setUpdateTime(entity.getUpdateTime());
        return vo;
    }

    private String statusLabel(String status) {
        if ("EXECUTED".equals(status)) return "已执行";
        if ("WATCHED".equals(status)) return "观察未执行";
        if ("IGNORED".equals(status)) return "已忽略";
        if ("CANCELLED".equals(status)) return "已取消";
        return status;
    }

    private boolean positive(BigDecimal value) { return value != null && value.signum() > 0; }
    private BigDecimal scalePrice(BigDecimal value) { return value == null ? null : value.setScale(4, RoundingMode.HALF_UP); }
    private BigDecimal scaleQuantity(BigDecimal value) { return value == null ? null : value.setScale(4, RoundingMode.HALF_UP); }
    private BigDecimal scaleMoney(BigDecimal value) { return value == null ? null : value.setScale(2, RoundingMode.HALF_UP); }

    private String trimToNull(String value, int maxLength) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.isEmpty()) return null;
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
    }

    private Long currentEmployeeId() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) throw new BusinessException("无法获取当前登录用户");
        return employeeId;
    }
}
