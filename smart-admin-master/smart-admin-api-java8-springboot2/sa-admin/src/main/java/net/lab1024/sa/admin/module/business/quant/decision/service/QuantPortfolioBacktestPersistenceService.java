package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPortfolioBacktestRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioBacktestHoldingEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioBacktestOrderEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioBacktestRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioBacktestSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PortfolioBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestHoldingVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestOrderVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestPointVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.manager.QuantPortfolioBacktestHoldingManager;
import net.lab1024.sa.admin.module.business.quant.decision.manager.QuantPortfolioBacktestOrderManager;
import net.lab1024.sa.admin.module.business.quant.decision.manager.QuantPortfolioBacktestSnapshotManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 保存组合回测结果。
 *
 * <p>回测数据读取、外部请求和计算均在事务外完成，仅最终写库进入一个短事务，
 * 避免长时间占用 JDBC 连接。主记录与全部明细仍保持原子性。</p>
 */
@Service
public class QuantPortfolioBacktestPersistenceService {

    private static final int BATCH_SIZE = 500;

    @Resource private QuantPortfolioBacktestRunDao runDao;
    @Resource private QuantPortfolioBacktestOrderManager orderManager;
    @Resource private QuantPortfolioBacktestSnapshotManager snapshotManager;
    @Resource private QuantPortfolioBacktestHoldingManager holdingManager;

    /** 使用独立短事务批量保存一次完整的组合回测结果。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void persist(Long employeeId, PortfolioBacktestForm form, QuantFactorConfigEntity config,
                        PortfolioBacktestResultVO result) {
        QuantPortfolioBacktestRunEntity run = buildRun(employeeId, form, config, result);
        runDao.insert(run);
        result.setRunId(run.getRunId());
        saveOrders(run.getRunId(), result.getOrders());
        saveSnapshots(run.getRunId(), result.getEquityCurve());
        saveHoldings(run.getRunId(), result.getHoldings());
    }

    private QuantPortfolioBacktestRunEntity buildRun(Long employeeId, PortfolioBacktestForm form,
                                                      QuantFactorConfigEntity config,
                                                      PortfolioBacktestResultVO result) {
        QuantPortfolioBacktestRunEntity run = new QuantPortfolioBacktestRunEntity();
        run.setEmployeeId(employeeId); run.setStrategyVersionId(form.getStrategyVersionId());
        run.setStrategyVersionName(result.getStrategyVersionName()); run.setPoolType(form.getPoolType());
        run.setSecurityType(form.getSecurityType()); run.setWatchlistGroupId(form.getWatchlistGroupId());
        run.setPoolDescription(result.getPoolDescription()); run.setSecurityCount(result.getSecurityCount());
        run.setAdjustType(result.getAdjustType()); run.setCorporateActionCount(result.getCorporateActionCount());
        run.setCorporateActionCashAmount(result.getCorporateActionCashAmount()); run.setCorporateActionShareDelta(result.getCorporateActionShareDelta());
        run.setCorporateActionNote(result.getCorporateActionNote());
        run.setBenchmarkCode(result.getBenchmarkCode()); run.setBenchmarkStatus(result.getBenchmarkStatus());
        run.setStartDate(result.getStartDate()); run.setEndDate(result.getEndDate()); run.setInitialCapital(result.getInitialCapital());
        run.setFinalEquity(result.getFinalEquity()); run.setTotalReturnPct(result.getTotalReturnPct());
        run.setFinalCash(result.getFinalCash()); run.setAnnualizedReturnPct(result.getAnnualizedReturnPct());
        run.setMaxDrawdownPct(result.getMaxDrawdownPct()); run.setSharpeRatio(result.getSharpeRatio()); run.setSortinoRatio(result.getSortinoRatio());
        run.setCalmarRatio(result.getCalmarRatio()); run.setTurnoverRatePct(result.getTurnoverRatePct()); run.setTotalFee(result.getTotalFee());
        run.setFeeRatioPct(result.getFeeRatioPct()); run.setProfitFactor(result.getProfitFactor()); run.setTradeCount(result.getTradeCount());
        run.setFailedOrderCount(result.getFailedOrderCount()); run.setMaxObservedPositionCount(result.getMaxObservedPositionCount());
        run.setBenchmarkReturnPct(result.getBenchmarkReturnPct()); run.setExcessReturnPct(result.getExcessReturnPct());
        run.setBenchmarkNote(result.getBenchmarkNote()); run.setIndustryConcentrationStatus(result.getIndustryConcentrationStatus());
        run.setExecutionAuditNote(result.getExecutionAuditNote());
        JSONObject parameters = (JSONObject) JSON.toJSON(form);
        parameters.put("strategyConfig", config);
        parameters.put("factorConfigFingerprint", result.getFactorConfigFingerprint());
        parameters.put("dataCutoffDate", result.getDataCutoffDate());
        run.setParametersJson(parameters.toJSONString()); run.setCreateTime(LocalDateTime.now());
        return run;
    }

    private void saveOrders(Long runId, List<PortfolioBacktestOrderVO> orders) {
        if (orders == null || orders.isEmpty()) return;
        List<QuantPortfolioBacktestOrderEntity> entities = new ArrayList<>(orders.size());
        for (PortfolioBacktestOrderVO item : orders) {
            QuantPortfolioBacktestOrderEntity entity = new QuantPortfolioBacktestOrderEntity();
            entity.setRunId(runId); entity.setSignalDate(item.getSignalDate()); entity.setTradeDate(item.getTradeDate());
            entity.setSecurityId(item.getSecurityId()); entity.setSymbol(item.getSymbol()); entity.setSecurityName(item.getSecurityName());
            entity.setSide(item.getSide()); entity.setOrderStatus(item.getStatus()); entity.setRequestedQuantity(item.getRequestedQuantity());
            entity.setFilledQuantity(item.getFilledQuantity()); entity.setFillPrice(item.getFillPrice()); entity.setAmount(item.getAmount());
            entity.setFee(item.getFee()); entity.setScore(item.getScore()); entity.setReason(item.getReason()); entities.add(entity);
        }
        orderManager.saveBatch(entities, BATCH_SIZE);
    }

    private void saveSnapshots(Long runId, List<PortfolioBacktestPointVO> snapshots) {
        if (snapshots == null || snapshots.isEmpty()) return;
        List<QuantPortfolioBacktestSnapshotEntity> entities = new ArrayList<>(snapshots.size());
        for (PortfolioBacktestPointVO item : snapshots) {
            QuantPortfolioBacktestSnapshotEntity entity = new QuantPortfolioBacktestSnapshotEntity();
            entity.setRunId(runId); entity.setTradeDate(item.getTradeDate()); entity.setCash(item.getCash());
            entity.setMarketValue(item.getMarketValue()); entity.setTotalEquity(item.getTotalEquity()); entity.setPositionPct(item.getPositionPct());
            entity.setPositionCount(item.getPositionCount()); entity.setBenchmarkEquity(item.getBenchmarkEquity()); entities.add(entity);
        }
        snapshotManager.saveBatch(entities, BATCH_SIZE);
    }

    private void saveHoldings(Long runId, List<PortfolioBacktestHoldingVO> holdings) {
        if (holdings == null || holdings.isEmpty()) return;
        List<QuantPortfolioBacktestHoldingEntity> entities = new ArrayList<>(holdings.size());
        for (PortfolioBacktestHoldingVO item : holdings) {
            QuantPortfolioBacktestHoldingEntity entity = new QuantPortfolioBacktestHoldingEntity();
            entity.setRunId(runId); entity.setTradeDate(item.getTradeDate()); entity.setSecurityId(item.getSecurityId());
            entity.setSymbol(item.getSymbol()); entity.setSecurityName(item.getSecurityName()); entity.setQuantity(item.getQuantity());
            entity.setAverageCost(item.getAverageCost()); entity.setClosePrice(item.getClosePrice()); entity.setMarketValue(item.getMarketValue());
            entity.setUnrealizedProfit(item.getUnrealizedProfit()); entity.setPositionPct(item.getPositionPct()); entities.add(entity);
        }
        holdingManager.saveBatch(entities, BATCH_SIZE);
    }
}
