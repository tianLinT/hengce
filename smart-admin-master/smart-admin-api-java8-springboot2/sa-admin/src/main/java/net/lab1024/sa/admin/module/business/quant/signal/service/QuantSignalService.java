package net.lab1024.sa.admin.module.business.quant.signal.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.signal.dao.QuantSignalDao;
import net.lab1024.sa.admin.module.business.quant.signal.domain.entity.QuantSignalEntity;
import net.lab1024.sa.admin.module.business.quant.signal.domain.form.SignalQueryForm;
import net.lab1024.sa.admin.module.business.quant.signal.domain.vo.SignalVO;
import net.lab1024.sa.admin.module.business.quant.strategy.dao.QuantStrategyDao;
import net.lab1024.sa.admin.module.business.quant.strategy.domain.entity.QuantStrategyEntity;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.PageResult;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import net.lab1024.sa.base.common.util.SmartPageUtil;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 量化信号查询业务实现。
 *
 * <p>按用户可见范围组合标的和策略信息，返回可追溯的历史研究信号。</p>
 */
@Service
public class QuantSignalService {

    @Resource private QuantSignalDao signalDao;
    @Resource private QuantStrategyDao strategyDao;
    @Resource private QuantSecurityDao securityDao;

    public ResponseDTO<PageResult<SignalVO>> query(SignalQueryForm form) {
        List<QuantStrategyEntity> strategies = strategyDao.selectList(new LambdaQueryWrapper<QuantStrategyEntity>()
                .eq(QuantStrategyEntity::getEmployeeId, AdminRequestUtil.getRequestUserId())
                .eq(QuantStrategyEntity::getDeletedFlag, false));
        if (strategies.isEmpty()) {
            PageResult<SignalVO> empty = new PageResult<>();
            empty.setPageNum(form.getPageNum());
            empty.setPageSize(form.getPageSize());
            empty.setPages(0L);
            empty.setTotal(0L);
            empty.setEmptyFlag(true);
            empty.setList(Collections.emptyList());
            return ResponseDTO.ok(empty);
        }
        List<Long> strategyIds = strategies.stream().map(QuantStrategyEntity::getStrategyId).collect(Collectors.toList());
        Map<Long, String> strategyNameMap = strategies.stream().collect(Collectors.toMap(QuantStrategyEntity::getStrategyId, QuantStrategyEntity::getStrategyName));
        Page<QuantSignalEntity> page = new Page<>(form.getPageNum(), form.getPageSize());
        LambdaQueryWrapper<QuantSignalEntity> wrapper = new LambdaQueryWrapper<QuantSignalEntity>()
                .in(QuantSignalEntity::getStrategyId, strategyIds)
                .eq(form.getTradeDate() != null, QuantSignalEntity::getTradeDate, form.getTradeDate())
                .eq(StringUtils.isNotBlank(form.getSignalStage()), QuantSignalEntity::getSignalStage, form.getSignalStage())
                .eq(StringUtils.isNotBlank(form.getSignalType()), QuantSignalEntity::getSignalType, form.getSignalType())
                .orderByDesc(QuantSignalEntity::getTradeDate)
                .orderByDesc(QuantSignalEntity::getSignalId);
        Page<QuantSignalEntity> entityPage = signalDao.selectPage(page, wrapper);
        List<SignalVO> result = SmartBeanUtil.copyList(entityPage.getRecords(), SignalVO.class);
        List<Long> securityIds = result.stream().map(SignalVO::getSecurityId).distinct().collect(Collectors.toList());
        Map<Long, QuantSecurityEntity> securityMap = securityIds.isEmpty() ? Collections.emptyMap() : securityDao.selectBatchIds(securityIds).stream()
                .collect(Collectors.toMap(QuantSecurityEntity::getSecurityId, Function.identity()));
        for (SignalVO vo : result) {
            vo.setStrategyName(strategyNameMap.get(vo.getStrategyId()));
            QuantSecurityEntity security = securityMap.get(vo.getSecurityId());
            if (security != null) {
                vo.setSymbol(security.getSymbol());
                vo.setSecurityName(security.getSecurityName());
            }
        }
        return ResponseDTO.ok(SmartPageUtil.convert2PageResult(entityPage, result));
    }
}
