package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantFactorScoreSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantStrategyVersionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorScoreSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantStrategyVersionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantFactorScoreSnapshotVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.StockDecisionVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 因子评分快照服务。
 */
@Service
public class QuantFactorScoreSnapshotService {

    @Resource
    private QuantFactorScoreSnapshotDao snapshotDao;
    @Resource
    private QuantStrategyVersionDao strategyVersionDao;

    public SnapshotSaveResult saveStockDecisionSnapshot(Long employeeId, QuantSecurityEntity security, LocalDate quoteDate,
                                                        QuantDecisionEngine.Metrics metrics, QuantFactorConfigEntity config,
                                                        StockDecisionVO decision) {
        SnapshotSaveResult result = new SnapshotSaveResult();
        if (employeeId == null || security == null || metrics == null || decision == null) {
            result.setSaved(false);
            result.setNote("因子快照未保存：缺少必要上下文");
            return result;
        }
        try {
            QuantStrategyVersionEntity activeVersion = activeVersion();
            QuantFactorScoreSnapshotEntity entity = new QuantFactorScoreSnapshotEntity();
            entity.setEmployeeId(employeeId);
            entity.setSecurityId(security.getSecurityId());
            entity.setSymbol(security.getSymbol());
            entity.setSecurityName(security.getSecurityName());
            entity.setSecurityType(security.getSecurityType());
            entity.setScoreDate(quoteDate);
            entity.setDataCutoffDate(quoteDate);
            entity.setAnalyzedTime(decision.getAnalyzedTime() == null ? LocalDateTime.now() : decision.getAnalyzedTime());
            entity.setStrategyVersionId(activeVersion == null ? null : activeVersion.getVersionId());
            entity.setStrategyVersionName(activeVersion == null ? "当前因子配置" : activeVersion.getVersionName());
            entity.setTotalScore(decision.getTotalScore());
            entity.setAction(decision.getAction());
            entity.setCurrentPrice(decision.getCurrentPrice());
            entity.setFinancialReportDate(metrics.getFinancialReportDate());
            entity.setFinancialDisclosureDate(metrics.getFinancialDisclosureDate());
            entity.setAdjustType("forward");
            entity.setSnapshotSource("STOCK_DECISION");
            entity.setFactorJson(JSON.toJSONString(metrics.getFactors()));
            entity.setPercentileJson(JSON.toJSONString(decision.getFactorPercentiles()));
            entity.setMetricsJson(JSON.toJSONString(metricsPayload(metrics)));
            entity.setConfigJson(JSON.toJSONString(config));
            entity.setRiskGateJson(JSON.toJSONString(riskGatePayload(decision)));
            entity.setCreateTime(LocalDateTime.now());
            snapshotDao.insert(entity);
            result.setSaved(true);
            result.setSnapshotId(entity.getSnapshotId());
            result.setStrategyVersionName(entity.getStrategyVersionName());
            result.setDataCutoffDate(entity.getDataCutoffDate());
            result.setFinancialDisclosureDate(entity.getFinancialDisclosureDate());
            result.setNote("因子评分快照已保存，可用于后续复盘和参数验证");
            return result;
        } catch (Exception e) {
            result.setSaved(false);
            result.setNote("因子快照未保存：请先执行 sql/quant_factor_score_snapshot_upgrade.sql；原始决策不受影响");
            return result;
        }
    }

    public List<QuantFactorScoreSnapshotVO> listRecent(Long employeeId, Long securityId, int limit) {
        if (employeeId == null || securityId == null) return Collections.emptyList();
        int safeLimit = Math.max(1, Math.min(limit, 50));
        try {
            return snapshotDao.selectList(new LambdaQueryWrapper<QuantFactorScoreSnapshotEntity>()
                            .eq(QuantFactorScoreSnapshotEntity::getEmployeeId, employeeId)
                            .eq(QuantFactorScoreSnapshotEntity::getSecurityId, securityId)
                            .orderByDesc(QuantFactorScoreSnapshotEntity::getSnapshotId)
                            .last("LIMIT " + safeLimit))
                    .stream()
                    .map(item -> SmartBeanUtil.copy(item, QuantFactorScoreSnapshotVO.class))
                    .collect(Collectors.toList());
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private QuantStrategyVersionEntity activeVersion() {
        return strategyVersionDao.selectOne(new LambdaQueryWrapper<QuantStrategyVersionEntity>()
                .eq(QuantStrategyVersionEntity::getActiveFlag, true)
                .orderByDesc(QuantStrategyVersionEntity::getVersionId)
                .last("LIMIT 1"));
    }

    private Map<String, Object> metricsPayload(QuantDecisionEngine.Metrics metrics) {
        Map<String, Object> map = new HashMap<>();
        map.put("score", metrics.getScore());
        map.put("close", metrics.getClose());
        map.put("ma20", metrics.getMa20());
        map.put("ma60", metrics.getMa60());
        map.put("rsi14", metrics.getRsi14());
        map.put("atr14", metrics.getAtr14());
        map.put("return20", metrics.getReturn20());
        map.put("volumeRatio", metrics.getVolumeRatio());
        map.put("drawdown20", metrics.getDrawdown20());
        map.put("fundamentalAvailable", metrics.isFundamentalAvailable());
        map.put("financialReportDate", metrics.getFinancialReportDate());
        map.put("financialDisclosureDate", metrics.getFinancialDisclosureDate());
        return map;
    }

    private Map<String, Object> riskGatePayload(StockDecisionVO decision) {
        Map<String, Object> map = new HashMap<>();
        map.put("buyAllowed", decision.getBuyAllowed());
        map.put("riskGateStatus", decision.getRiskGateStatus());
        map.put("buyBlockReason", decision.getBuyBlockReason());
        map.put("riskGateReasons", decision.getRiskGateReasons());
        map.put("tradeSide", decision.getTradeSide());
        map.put("recommendedTradeAmount", decision.getRecommendedTradeAmount());
        map.put("recommendedTradeQuantity", decision.getRecommendedTradeQuantity());
        return map;
    }

    public static class SnapshotSaveResult {
        private boolean saved;
        private Long snapshotId;
        private String note;
        private String strategyVersionName;
        private LocalDate dataCutoffDate;
        private LocalDate financialDisclosureDate;

        public boolean isSaved() { return saved; }
        public void setSaved(boolean saved) { this.saved = saved; }
        public Long getSnapshotId() { return snapshotId; }
        public void setSnapshotId(Long snapshotId) { this.snapshotId = snapshotId; }
        public String getNote() { return note; }
        public void setNote(String note) { this.note = note; }
        public String getStrategyVersionName() { return strategyVersionName; }
        public void setStrategyVersionName(String strategyVersionName) { this.strategyVersionName = strategyVersionName; }
        public LocalDate getDataCutoffDate() { return dataCutoffDate; }
        public void setDataCutoffDate(LocalDate dataCutoffDate) { this.dataCutoffDate = dataCutoffDate; }
        public LocalDate getFinancialDisclosureDate() { return financialDisclosureDate; }
        public void setFinancialDisclosureDate(LocalDate financialDisclosureDate) { this.financialDisclosureDate = financialDisclosureDate; }
    }
}