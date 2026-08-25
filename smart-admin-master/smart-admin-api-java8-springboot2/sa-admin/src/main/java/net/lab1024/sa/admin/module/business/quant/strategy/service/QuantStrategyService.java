package net.lab1024.sa.admin.module.business.quant.strategy.service;

import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeQuoteVO;
import net.lab1024.sa.admin.module.business.quant.monitor.service.QuantRiskGateService;
import net.lab1024.sa.admin.module.business.quant.signal.dao.QuantSignalDao;
import net.lab1024.sa.admin.module.business.quant.signal.domain.entity.QuantSignalEntity;
import net.lab1024.sa.admin.module.business.quant.strategy.dao.QuantStrategyBindingDao;
import net.lab1024.sa.admin.module.business.quant.strategy.dao.QuantStrategyDao;
import net.lab1024.sa.admin.module.business.quant.strategy.domain.entity.QuantStrategyBindingEntity;
import net.lab1024.sa.admin.module.business.quant.strategy.domain.entity.QuantStrategyEntity;
import net.lab1024.sa.admin.module.business.quant.strategy.domain.form.StrategyExecuteForm;
import net.lab1024.sa.admin.module.business.quant.strategy.domain.form.StrategyQueryForm;
import net.lab1024.sa.admin.module.business.quant.strategy.domain.form.StrategySaveForm;
import net.lab1024.sa.admin.module.business.quant.strategy.domain.vo.StrategyVO;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.vo.WatchlistGroupVO;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.vo.WatchlistQuoteVO;
import net.lab1024.sa.admin.module.business.quant.watchlist.service.QuantWatchlistService;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.PageResult;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import net.lab1024.sa.base.common.util.SmartPageUtil;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 自定义策略业务实现。
 *
 * <p>负责规则JSON持久化、应用范围绑定、策略执行及研究信号生成，不包含自动下单。</p>
 */
@Service
public class QuantStrategyService {

    @Resource private QuantStrategyDao strategyDao;
    @Resource private QuantStrategyBindingDao bindingDao;
    @Resource private QuantSignalDao signalDao;
    @Resource private QuantDailyQuoteDao dailyQuoteDao;
    @Resource private QuantWatchlistService watchlistService;
    @Resource private QuantRiskGateService riskGateService;

    public ResponseDTO<PageResult<StrategyVO>> query(StrategyQueryForm form) {
        Long employeeId = currentEmployeeId();
        Page<QuantStrategyEntity> page = new Page<>(form.getPageNum(), form.getPageSize());
        LambdaQueryWrapper<QuantStrategyEntity> wrapper = new LambdaQueryWrapper<QuantStrategyEntity>()
                .eq(QuantStrategyEntity::getEmployeeId, employeeId)
                .eq(QuantStrategyEntity::getDeletedFlag, false)
                .like(StringUtils.isNotBlank(form.getSearchWord()), QuantStrategyEntity::getStrategyName, form.getSearchWord())
                .eq(form.getEnabledFlag() != null, QuantStrategyEntity::getEnabledFlag, form.getEnabledFlag())
                .orderByDesc(QuantStrategyEntity::getStrategyId);
        Page<QuantStrategyEntity> entityPage = strategyDao.selectPage(page, wrapper);
        List<StrategyVO> vos = SmartBeanUtil.copyList(entityPage.getRecords(), StrategyVO.class);
        Map<Long, Long> bindingMap = bindingDao.selectList(new LambdaQueryWrapper<QuantStrategyBindingEntity>()
                        .in(!vos.isEmpty(), QuantStrategyBindingEntity::getStrategyId,
                                vos.stream().map(StrategyVO::getStrategyId).collect(Collectors.toList())))
                .stream().filter(e -> "WATCHLIST_GROUP".equals(e.getBindingType()))
                .collect(Collectors.toMap(QuantStrategyBindingEntity::getStrategyId, QuantStrategyBindingEntity::getTargetId, (a, b) -> a));
        Map<Long, String> groupNameMap = watchlistService.listGroups().getData().stream()
                .collect(Collectors.toMap(WatchlistGroupVO::getGroupId, WatchlistGroupVO::getGroupName));
        for (StrategyVO vo : vos) {
            fillRuleFields(vo);
            vo.setGroupId(bindingMap.get(vo.getStrategyId()));
            vo.setGroupName(groupNameMap.get(vo.getGroupId()));
        }
        return ResponseDTO.ok(SmartPageUtil.convert2PageResult(entityPage, vos));
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> save(StrategySaveForm form) {
        if (form.getShortPeriod() >= form.getLongPeriod()) {
            return ResponseDTO.userErrorParam("短均线周期必须小于长均线周期");
        }
        validateAction(form.getBelowShortAction());
        validateAction(form.getBelowLongAction());
        validateAction(form.getAboveBothAction());
        watchlistService.getOwnedGroup(form.getGroupId());
        QuantStrategyEntity entity;
        if (form.getStrategyId() == null) {
            entity = new QuantStrategyEntity();
            entity.setEmployeeId(currentEmployeeId());
            entity.setStrategyCode("MA_" + System.currentTimeMillis());
            entity.setStrategyType("CUSTOM");
            entity.setVersion(1);
            entity.setDeletedFlag(false);
        } else {
            entity = getOwnedStrategy(form.getStrategyId());
            entity.setVersion(entity.getVersion() + 1);
        }
        entity.setStrategyName(form.getStrategyName());
        entity.setRuleJson(buildRuleJson(form));
        entity.setEnabledFlag(form.getEnabledFlag());
        entity.setRemark(form.getRemark());
        if (entity.getStrategyId() == null) {
            strategyDao.insert(entity);
        } else {
            strategyDao.updateById(entity);
            bindingDao.delete(new LambdaQueryWrapper<QuantStrategyBindingEntity>()
                    .eq(QuantStrategyBindingEntity::getStrategyId, entity.getStrategyId()));
        }
        QuantStrategyBindingEntity binding = new QuantStrategyBindingEntity();
        binding.setStrategyId(entity.getStrategyId());
        binding.setBindingType("WATCHLIST_GROUP");
        binding.setTargetId(form.getGroupId());
        bindingDao.insert(binding);
        return ResponseDTO.ok();
    }

    public ResponseDTO<String> delete(Long strategyId) {
        QuantStrategyEntity entity = getOwnedStrategy(strategyId);
        entity.setDeletedFlag(true);
        entity.setEnabledFlag(false);
        strategyDao.updateById(entity);
        return ResponseDTO.ok();
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> execute(StrategyExecuteForm form) {
        QuantStrategyEntity strategy = getOwnedStrategy(form.getStrategyId());
        if (!Boolean.TRUE.equals(strategy.getEnabledFlag())) {
            return ResponseDTO.userErrorParam("策略未启用");
        }
        QuantStrategyBindingEntity binding = bindingDao.selectOne(new LambdaQueryWrapper<QuantStrategyBindingEntity>()
                .eq(QuantStrategyBindingEntity::getStrategyId, strategy.getStrategyId())
                .eq(QuantStrategyBindingEntity::getBindingType, "WATCHLIST_GROUP")
                .last("LIMIT 1"));
        if (binding == null) {
            return ResponseDTO.userErrorParam("策略尚未绑定自选分组");
        }
        List<WatchlistQuoteVO> quotes = watchlistService.getQuotes(binding.getTargetId(), true).getData();
        JSONObject rule = JSONObject.parseObject(strategy.getRuleJson());
        int shortPeriod = rule.getIntValue("shortPeriod");
        int longPeriod = rule.getIntValue("longPeriod");
        int signalCount = 0;
        int blockedCount = 0;
        QuantRiskGateService.EvaluationSnapshot gateSnapshot = riskGateService == null ? null
                : riskGateService.evaluateCurrent("CUSTOM", strategy.getStrategyId());
        for (WatchlistQuoteVO quote : quotes) {
            if (quote.getLastPrice() == null || Boolean.TRUE.equals(quote.getDelayedFlag())) {
                continue;
            }
            BigDecimal shortMa = calculateMa(quote.getSecurityId(), quote.getLastPrice(), shortPeriod, quote.getQuoteTime() == null ? LocalDate.now() : quote.getQuoteTime().toLocalDate());
            BigDecimal longMa = calculateMa(quote.getSecurityId(), quote.getLastPrice(), longPeriod, quote.getQuoteTime() == null ? LocalDate.now() : quote.getQuoteTime().toLocalDate());
            if (shortMa == null || longMa == null) {
                continue;
            }
            String signalType;
            String message;
            if (quote.getLastPrice().compareTo(longMa) < 0) {
                signalType = rule.getString("belowLongAction");
                message = "价格跌破MA" + longPeriod + "，中长期趋势风险上升";
            } else if (quote.getLastPrice().compareTo(shortMa) < 0) {
                signalType = rule.getString("belowShortAction");
                message = "价格跌破MA" + shortPeriod + "，进入减仓观察";
            } else if (quote.getLastPrice().compareTo(shortMa) >= 0 && quote.getLastPrice().compareTo(longMa) >= 0) {
                signalType = rule.getString("aboveBothAction");
                message = "价格位于MA" + shortPeriod + "和MA" + longPeriod + "之上";
            } else {
                continue;
            }
            if (gateSnapshot != null && !gateSnapshot.getResult().isBuyAllowed()
                    && ("BUY_WATCH".equals(signalType) || "TREND_UP".equals(signalType))) {
                blockedCount++;
                continue;
            }
            upsertSignal(strategy, quote, form.getSignalStage(), signalType, message, shortMa, longMa);
            signalCount++;
        }
        String blockedNote = blockedCount == 0 ? "" : "；统一买入门禁拦截" + blockedCount + "条买入类信号（"
                + gateSnapshot.getResult().reasonText() + "），减仓和风险信号仍正常生成";
        return ResponseDTO.okMsg("策略执行完成，生成或更新" + signalCount + "条信号" + blockedNote);
    }

    private BigDecimal calculateMa(Long securityId, BigDecimal currentPrice, int period, LocalDate quoteDate) {
        List<QuantDailyQuoteEntity> history = dailyQuoteDao.selectList(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getSecurityId, securityId)
                .eq(QuantDailyQuoteEntity::getAdjustType, "forward")
                .lt(QuantDailyQuoteEntity::getTradeDate, quoteDate)
                .orderByDesc(QuantDailyQuoteEntity::getTradeDate)
                .last("LIMIT " + (period - 1)));
        if (history.size() < period - 1) {
            return null;
        }
        BigDecimal sum = currentPrice;
        for (QuantDailyQuoteEntity item : history) {
            if (item.getClosePrice() == null) {
                return null;
            }
            sum = sum.add(item.getClosePrice());
        }
        return sum.divide(BigDecimal.valueOf(period), 4, RoundingMode.HALF_UP);
    }

    private void upsertSignal(QuantStrategyEntity strategy, RealtimeQuoteVO quote, String stage,
                              String type, String message, BigDecimal shortMa, BigDecimal longMa) {
        LocalDate tradeDate = quote.getQuoteTime() == null ? LocalDate.now() : quote.getQuoteTime().toLocalDate();
        QuantSignalEntity entity = signalDao.selectOne(new LambdaQueryWrapper<QuantSignalEntity>()
                .eq(QuantSignalEntity::getStrategyId, strategy.getStrategyId())
                .eq(QuantSignalEntity::getSecurityId, quote.getSecurityId())
                .eq(QuantSignalEntity::getTradeDate, tradeDate)
                .eq(QuantSignalEntity::getSignalStage, stage)
                .eq(QuantSignalEntity::getSignalType, type));
        if (entity == null) {
            entity = new QuantSignalEntity();
            entity.setStrategyId(strategy.getStrategyId());
            entity.setSecurityId(quote.getSecurityId());
            entity.setTradeDate(tradeDate);
            entity.setSignalStage(stage);
            entity.setSignalType(type);
        }
        entity.setTriggerPrice(quote.getLastPrice());
        entity.setMa26(shortMa);
        entity.setMa60(longMa);
        entity.setSignalMessage(message);
        entity.setSourceTimestamp(quote.getSourceTimestamp());
        if (entity.getSignalId() == null) {
            signalDao.insert(entity);
        } else {
            signalDao.updateById(entity);
        }
    }

    private String buildRuleJson(StrategySaveForm form) {
        JSONObject json = new JSONObject();
        json.put("shortPeriod", form.getShortPeriod());
        json.put("longPeriod", form.getLongPeriod());
        json.put("belowShortAction", form.getBelowShortAction());
        json.put("belowLongAction", form.getBelowLongAction());
        json.put("aboveBothAction", form.getAboveBothAction());
        return json.toJSONString();
    }

    private void fillRuleFields(StrategyVO vo) {
        JSONObject json = JSONObject.parseObject(vo.getRuleJson());
        vo.setShortPeriod(json.getInteger("shortPeriod"));
        vo.setLongPeriod(json.getInteger("longPeriod"));
        vo.setBelowShortAction(json.getString("belowShortAction"));
        vo.setBelowLongAction(json.getString("belowLongAction"));
        vo.setAboveBothAction(json.getString("aboveBothAction"));
    }

    private void validateAction(String action) {
        if (!java.util.Arrays.asList("WATCH", "TREND_UP", "BUY_WATCH", "REDUCE", "CLEAR", "RISK").contains(action)) {
            throw new BusinessException("不支持的策略动作: " + action);
        }
    }

    private QuantStrategyEntity getOwnedStrategy(Long strategyId) {
        QuantStrategyEntity entity = strategyDao.selectOne(new LambdaQueryWrapper<QuantStrategyEntity>()
                .eq(QuantStrategyEntity::getStrategyId, strategyId)
                .eq(QuantStrategyEntity::getEmployeeId, currentEmployeeId())
                .eq(QuantStrategyEntity::getDeletedFlag, false));
        if (entity == null) {
            throw new BusinessException("策略不存在或无权访问");
        }
        return entity;
    }

    private Long currentEmployeeId() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) {
            throw new BusinessException("无法获取当前登录用户");
        }
        return employeeId;
    }
}

