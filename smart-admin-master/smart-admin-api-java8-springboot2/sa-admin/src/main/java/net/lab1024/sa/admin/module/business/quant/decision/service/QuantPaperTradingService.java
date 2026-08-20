package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPaperAccountDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPaperFillDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPaperLedgerDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPaperLotDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPaperNavDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPaperOrderDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPaperPlanDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantRollingBacktestRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperAccountEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperFillEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperLedgerEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperLotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperNavEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperOrderEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperPlanEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantRollingBacktestRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.BacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.CandidateQueryForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PaperAccountIdForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PaperAccountSaveForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PaperCashAdjustmentForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidatePoolVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PaperDeviationVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PaperOperationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PaperPositionVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PaperTradingOverviewVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantRiskGateResult;
import net.lab1024.sa.admin.module.business.quant.monitor.service.QuantRiskGateService;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class QuantPaperTradingService {

    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    @Resource private QuantPaperAccountDao accountDao;
    @Resource private QuantPaperPlanDao planDao;
    @Resource private QuantPaperOrderDao orderDao;
    @Resource private QuantPaperFillDao fillDao;
    @Resource private QuantPaperLedgerDao ledgerDao;
    @Resource private QuantPaperLotDao lotDao;
    @Resource private QuantPaperNavDao navDao;
    @Resource private QuantSecurityDao securityDao;
    @Resource private QuantDailyQuoteDao dailyQuoteDao;
    @Resource private QuantRollingBacktestRunDao rollingRunDao;
    @Resource private QuantStrategyVersionService strategyVersionService;
    @Resource private QuantCandidateService candidateService;
    @Resource private QuantDecisionEngine decisionEngine;
    @Resource private QuantTradeExecutionEngine executionEngine;
    @Resource private QuantRiskGateService riskGateService;

    private final QuantPaperTradingLedgerEngine ledgerEngine = new QuantPaperTradingLedgerEngine();

    public ResponseDTO<PaperTradingOverviewVO> overview() {
        QuantPaperAccountEntity account = ownedAccount(null, false);
        if (account == null) return ResponseDTO.ok(new PaperTradingOverviewVO());
        refreshNav(account, null);
        return ResponseDTO.ok(buildOverview(account));
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<PaperTradingOverviewVO> saveAccount(PaperAccountSaveForm form) {
        if (form.getMaxSinglePositionPct().compareTo(form.getMaxTotalPositionPct()) > 0) {
            return ResponseDTO.userErrorParam("单只仓位上限不能大于总仓位上限");
        }
        QuantPaperAccountEntity existing = ownedAccount(null, false);
        if (existing != null && (countPlans(existing.getAccountId()) > 0 || countOrders(existing.getAccountId()) > 0 || countLots(existing.getAccountId()) > 0)) {
            return ResponseDTO.userErrorParam("账户已有计划或交易记录，不能覆盖开户参数；请保留历史账户继续模拟");
        }
        QuantFactorConfigEntity config = strategyVersionService.getConfig(form.getStrategyVersionId());
        if (config == null) return ResponseDTO.userErrorParam("所选策略版本不存在");
        QuantPaperAccountEntity account = existing == null ? new QuantPaperAccountEntity() : existing;
        BigDecimal cashAdjustment = existing == null ? BigDecimal.ZERO : money(form.getInitialCash()).subtract(value(existing.getInitialCash()));
        BigDecimal availableCash = existing == null ? money(form.getInitialCash()) : money(existing.getAvailableCash().add(cashAdjustment));
        account.setEmployeeId(currentEmployeeId()); account.setAccountName(form.getAccountName().trim());
        account.setStrategyVersionId(form.getStrategyVersionId()); account.setStrategyVersionName(strategyVersionService.getVersionName(form.getStrategyVersionId()));
        account.setStrategyConfigJson(JSON.toJSONString(config)); account.setSecurityType(form.getSecurityType()); account.setCandidateLimit(form.getCandidateLimit());
        account.setInitialCash(money(form.getInitialCash())); account.setAvailableCash(availableCash); account.setFrozenCash(BigDecimal.ZERO);
        account.setTotalEquity(availableCash); account.setMaxTotalPositionPct(form.getMaxTotalPositionPct());
        account.setMaxSinglePositionPct(form.getMaxSinglePositionPct()); account.setRiskBudgetPct(form.getRiskBudgetPct()); account.setMaxPositions(form.getMaxPositions());
        account.setCommissionRate(form.getCommissionRate()); account.setMinimumCommission(form.getMinimumCommission());
        account.setStampDutyRate(form.getStampDutyRate()); account.setTransferFeeRate(form.getTransferFeeRate()); account.setSlippageRate(form.getSlippageRate());
        account.setAccountStatus("ACTIVE"); account.setUpdateTime(LocalDateTime.now());
        if (existing == null) { account.setCreateTime(LocalDateTime.now()); accountDao.insert(account); appendLedger(account, LocalDate.now(), "INITIAL", "ACCOUNT", account.getAccountId(), account.getInitialCash(), "模拟账户初始资金", null); }
        else {
            accountDao.updateById(account);
            if (cashAdjustment.signum() != 0) appendLedger(account, LocalDate.now(), "ADJUSTMENT", "ACCOUNT", account.getAccountId(), cashAdjustment, "开户初始资金调整", null);
        }
        snapshot(account, LocalDate.now(), positions(account, LocalDate.now()));
        return ResponseDTO.ok(buildOverview(account));
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<PaperOperationResultVO> generatePlans(PaperAccountIdForm form) {
        QuantPaperAccountEntity account = ownedAccount(form.getAccountId(), true);
        if (!"ACTIVE".equals(account.getAccountStatus())) return ResponseDTO.userErrorParam("模拟账户已暂停");
        QuantFactorConfigEntity config = JSON.parseObject(account.getStrategyConfigJson(), QuantFactorConfigEntity.class);
        PaperOperationResultVO result = new PaperOperationResultVO();
        CandidateQueryForm query = new CandidateQueryForm(); query.setSecurityType(account.getSecurityType());
        query.setMinScore(Math.max(50, config.getBuyScore())); query.setLimit(account.getCandidateLimit()); query.setMinAverageAmount(BigDecimal.ZERO);
        CandidatePoolVO pool = candidateService.scan(query, config).getData();
        result.setBusinessDate(pool.getQuoteDate());
        if (pool.getQuoteDate() == null) return ResponseDTO.userErrorParam("没有可用于生成计划的最新共同交易日");

        Map<Long, PaperPositionVO> held = positions(account, pool.getQuoteDate()).stream()
                .collect(Collectors.toMap(PaperPositionVO::getSecurityId, item -> item));
        for (PaperPositionVO position : held.values()) {
            QuantSecurityEntity security = securityDao.selectById(position.getSecurityId());
            List<QuantDailyQuoteEntity> quotes = recentQuotes(position.getSecurityId(), pool.getQuoteDate(), 80);
            if (security == null || quotes.size() < 60) continue;
            QuantDecisionEngine.Metrics metrics = decisionEngine.evaluate(quotes, quotes.size() - 1, config,
                    security.getSecurityType());
            if (metrics.isSufficient() && metrics.getScore() <= config.getSellScore()) {
                createPlan(account, security, pool.getQuoteDate(), "SELL", metrics.getScore(), Collections.singletonList("评分低于清仓线，生成次日退出计划"),
                        BigDecimal.ZERO, null, null, result);
            }
        }
        QuantRiskGateService.EvaluationSnapshot gateSnapshot = riskGateService == null ? null
                : riskGateService.evaluateCurrent("FACTOR_VERSION", account.getStrategyVersionId());
        if (gateSnapshot != null && !gateSnapshot.getResult().isBuyAllowed()) {
            result.getNotes().add("统一买入门禁已关闭：" + gateSnapshot.getResult().reasonText() + "；本次已保留卖出计划，不生成新买入计划");
            result.getNotes().add("计划仅使用" + pool.getQuoteDate() + "及更早数据，必须等后续交易日日K出现后才能撮合");
            return ResponseDTO.ok(result);
        }
        int availableSlots = Math.max(0, account.getMaxPositions() - held.size());
        BigDecimal currentMarketValue = held.values().stream().map(PaperPositionVO::getMarketValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal todayBuyAmount = BigDecimal.ZERO;
        for (QuantCandidateVO candidate : pool.getCandidates()) {
            if (availableSlots <= 0) break;
            if (held.containsKey(candidate.getSecurityId())) continue;
            QuantSecurityEntity security = securityDao.selectById(candidate.getSecurityId());
            if (security == null) continue;
            BigDecimal plannedBuyAmount = account.getTotalEquity().multiply(account.getMaxSinglePositionPct()).divide(ONE_HUNDRED, 2, RoundingMode.DOWN);
            BigDecimal referencePrice = firstPositive(candidate.getCurrentPrice(), candidate.getClosePrice());
            QuantRiskGateResult buyGate = evaluatePaperBuyGate(account, candidate.getSecurityId(), plannedBuyAmount,
                    candidate.getStopLoss(), referencePrice, currentMarketValue, BigDecimal.ZERO, todayBuyAmount);
            if (buyGate != null && !buyGate.isBuyAllowed()) {
                result.getNotes().add(candidate.getSecurityName() + " " + candidate.getSymbol() + " 被买入风控拦截：" + buyGate.reasonText());
                continue;
            }
            createPlan(account, security, pool.getQuoteDate(), "BUY", candidate.getTotalScore(), candidate.getReasons(),
                    account.getMaxSinglePositionPct(), candidate.getStopLoss(), candidate.getTargetPrice(), result);
            todayBuyAmount = todayBuyAmount.add(plannedBuyAmount);
            currentMarketValue = currentMarketValue.add(plannedBuyAmount);
            availableSlots--;
        }
        result.getNotes().add("计划仅使用" + pool.getQuoteDate() + "及更早数据，必须等后续交易日日K出现后才能撮合");
        return ResponseDTO.ok(result);
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<PaperOperationResultVO> match(PaperAccountIdForm form) {
        QuantPaperAccountEntity account = ownedAccount(form.getAccountId(), true);
        PaperOperationResultVO result = new PaperOperationResultVO(); result.setBusinessDate(form.getTradeDate());
        List<QuantPaperPlanEntity> plans = planDao.selectList(new LambdaQueryWrapper<QuantPaperPlanEntity>()
                .eq(QuantPaperPlanEntity::getAccountId, account.getAccountId()).eq(QuantPaperPlanEntity::getPlanStatus, "PENDING")
                .orderByDesc(QuantPaperPlanEntity::getSide).orderByAsc(QuantPaperPlanEntity::getPlanId));
        LocalDate latestMatched = null;
        for (QuantPaperPlanEntity plan : plans) {
            QuantDailyQuoteEntity quote = executionQuote(plan, form.getTradeDate());
            if (quote == null) continue;
            latestMatched = latestMatched == null || quote.getTradeDate().isAfter(latestMatched) ? quote.getTradeDate() : latestMatched;
            result.setProcessedPlanCount(result.getProcessedPlanCount() + 1);
            try {
                if ("SELL".equals(plan.getSide())) executeSell(account, plan, quote, result);
                else executeBuy(account, plan, quote, result);
            } catch (IllegalArgumentException ex) {
                failOrder(account, plan, quote.getTradeDate(), BigDecimal.ZERO, ex.getMessage());
                result.setFailedOrderCount(result.getFailedOrderCount() + 1);
            }
        }
        if (latestMatched != null) { result.setBusinessDate(latestMatched); snapshot(account, latestMatched, positions(account, latestMatched)); }
        if (result.getProcessedPlanCount() == 0) result.getNotes().add("尚未找到计划信号日之后的可用交易日行情，计划继续保持待执行");
        return ResponseDTO.ok(result);
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> cancelPlan(Long planId) {
        QuantPaperPlanEntity plan = planDao.selectById(planId);
        if (plan == null) return ResponseDTO.ok();
        ownedAccount(plan.getAccountId(), true);
        if (!"PENDING".equals(plan.getPlanStatus())) return ResponseDTO.userErrorParam("只有待执行计划可以取消");
        plan.setPlanStatus("CANCELLED"); plan.setStatusNote("用户取消，未生成成交"); plan.setUpdateTime(LocalDateTime.now()); planDao.updateById(plan);
        return ResponseDTO.ok();
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> addCashAdjustment(PaperCashAdjustmentForm form) {
        QuantPaperAccountEntity account = ownedAccount(form.getAccountId(), true);
        account.setAvailableCash(money(account.getAvailableCash().add(form.getAmount()))); account.setUpdateTime(LocalDateTime.now()); accountDao.updateById(account);
        appendLedger(account, form.getTradeDate(), form.getBusinessType(), "MANUAL", null, form.getAmount(), form.getNote(), null);
        snapshot(account, form.getTradeDate(), positions(account, form.getTradeDate()));
        return ResponseDTO.ok();
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> reverseLedger(Long ledgerId) {
        QuantPaperLedgerEntity source = ledgerDao.selectById(ledgerId);
        if (source == null) return ResponseDTO.userErrorParam("资金流水不存在");
        QuantPaperAccountEntity account = ownedAccount(source.getAccountId(), true);
        if (!("DIVIDEND".equals(source.getBusinessType()) || "ADJUSTMENT".equals(source.getBusinessType()))) {
            return ResponseDTO.userErrorParam("交易和费用流水不能直接冲正，只允许冲正手工分红或补充流水");
        }
        Long count = ledgerDao.selectCount(new LambdaQueryWrapper<QuantPaperLedgerEntity>().eq(QuantPaperLedgerEntity::getReversalOfLedgerId, ledgerId));
        if (count > 0) return ResponseDTO.userErrorParam("该流水已经冲正");
        BigDecimal change = source.getCashChange().negate();
        if (account.getAvailableCash().add(change).signum() < 0) return ResponseDTO.userErrorParam("冲正后可用资金不能为负");
        account.setAvailableCash(money(account.getAvailableCash().add(change))); account.setUpdateTime(LocalDateTime.now()); accountDao.updateById(account);
        appendLedger(account, LocalDate.now(), "REVERSAL", "LEDGER", ledgerId, change, "冲正流水#" + ledgerId, ledgerId);
        snapshot(account, LocalDate.now(), positions(account, LocalDate.now()));
        return ResponseDTO.ok();
    }

    public byte[] exportCsv() {
        QuantPaperAccountEntity account = ownedAccount(null, true);
        StringBuilder csv = new StringBuilder("类型,日期,标的,方向,数量,价格,金额,费用,状态或说明\r\n");
        for (QuantPaperFillEntity fill : fillDao.selectList(new LambdaQueryWrapper<QuantPaperFillEntity>().eq(QuantPaperFillEntity::getAccountId, account.getAccountId()).orderByAsc(QuantPaperFillEntity::getTradeDate).orderByAsc(QuantPaperFillEntity::getFillId))) {
            csv.append("成交,").append(fill.getTradeDate()).append(',').append(cell(fill.getSecurityName() + " " + fill.getSymbol())).append(',').append(fill.getSide()).append(',')
                    .append(fill.getQuantity()).append(',').append(fill.getFillPrice()).append(',').append(fill.getAmount()).append(',').append(fill.getFee()).append(',').append("已成交\r\n");
        }
        for (QuantPaperLedgerEntity ledger : ledgerDao.selectList(new LambdaQueryWrapper<QuantPaperLedgerEntity>().eq(QuantPaperLedgerEntity::getAccountId, account.getAccountId()).orderByAsc(QuantPaperLedgerEntity::getTradeDate).orderByAsc(QuantPaperLedgerEntity::getLedgerId))) {
            csv.append("资金流水,").append(ledger.getTradeDate()).append(",,,,").append(',').append(ledger.getCashChange()).append(",,").append(cell(ledger.getBusinessType() + " " + ledger.getNote())).append("\r\n");
        }
        for (QuantPaperNavEntity nav : navDao.selectList(new LambdaQueryWrapper<QuantPaperNavEntity>().eq(QuantPaperNavEntity::getAccountId, account.getAccountId()).orderByAsc(QuantPaperNavEntity::getTradeDate))) {
            csv.append("每日净值,").append(nav.getTradeDate()).append(",,,,,").append(nav.getTotalEquity()).append(",,")
                    .append(cell("现金=" + nav.getAvailableCash() + " 持仓市值=" + nav.getMarketValue() + " 持仓数=" + nav.getPositionCount())).append("\r\n");
        }
        return ("\uFEFF" + csv).getBytes(StandardCharsets.UTF_8);
    }

    private void executeBuy(QuantPaperAccountEntity account, QuantPaperPlanEntity plan, QuantDailyQuoteEntity quote, PaperOperationResultVO result) {
        QuantSecurityEntity security = securityDao.selectById(plan.getSecurityId());
        List<PaperPositionVO> positions = positions(account, quote.getTradeDate()); PaperPositionVO position = findPosition(positions, plan.getSecurityId());
        BigDecimal marketValue = positions.stream().map(PaperPositionVO::getMarketValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalCap = account.getTotalEquity().multiply(account.getMaxTotalPositionPct()).divide(ONE_HUNDRED, 2, RoundingMode.DOWN);
        BigDecimal executionCash = account.getAvailableCash().min(totalCap.subtract(marketValue).max(BigDecimal.ZERO));
        if (executionCash.signum() <= 0) throw new IllegalArgumentException("总仓位已达到上限");
        BigDecimal todayBuyAmount = filledBuyAmount(account.getAccountId(), quote.getTradeDate());
        QuantRiskGateResult buyGate = evaluatePaperBuyGate(account, plan.getSecurityId(), executionCash, plan.getStopLoss(), quote.getOpenPrice(),
                marketValue, position == null ? BigDecimal.ZERO : position.getMarketValue(), todayBuyAmount);
        if (buyGate != null && !buyGate.isBuyAllowed()) throw new IllegalArgumentException("买入风控拦截：" + buyGate.reasonText());
        BacktestForm executionForm = executionForm(account, security.getSecurityId());
        QuantTradeExecutionEngine.Execution execution = executionEngine.buy(security, quote, plan.getSignalDate(), executionCash,
                position == null ? BigDecimal.ZERO : position.getQuantity(), position == null ? BigDecimal.ZERO : position.getAverageCost(), plan.getStopLoss(), executionForm);
        if (!execution.isAccepted()) { failOrder(account, plan, quote.getTradeDate(), BigDecimal.ZERO, execution.getReason()); result.setFailedOrderCount(result.getFailedOrderCount() + 1); return; }
        QuantPaperTradingLedgerEngine.AccountState state = new QuantPaperTradingLedgerEngine.AccountState(account.getAvailableCash(), marketValue,
                account.getTotalEquity(), account.getMaxTotalPositionPct(), account.getMaxSinglePositionPct(), account.getMaxPositions(), positions.size());
        QuantPaperTradingLedgerEngine.PositionState positionState = new QuantPaperTradingLedgerEngine.PositionState(position == null ? BigDecimal.ZERO : position.getQuantity(), position == null ? BigDecimal.ZERO : position.getMarketValue());
        QuantPaperTradingLedgerEngine.BuyMutation mutation = ledgerEngine.buy(state, positionState, execution.getQuantity(), execution.getPrice(), execution.getFee());
        QuantPaperOrderEntity order = order(account, plan, quote.getTradeDate(), execution.getQuantity(), execution.getQuantity(), "FILLED", execution.getReason());
        QuantPaperFillEntity fill = fill(account, order, security, quote.getTradeDate(), "BUY", execution.getQuantity(), execution.getPrice(), mutation.getAmount(), execution.getFee(), BigDecimal.ZERO);
        QuantPaperLotEntity lot = new QuantPaperLotEntity(); lot.setAccountId(account.getAccountId()); lot.setSecurityId(security.getSecurityId()); lot.setSymbol(security.getSymbol()); lot.setSecurityName(security.getSecurityName());
        lot.setBuyFillId(fill.getFillId()); lot.setBuyDate(quote.getTradeDate()); lot.setOriginalQuantity(execution.getQuantity()); lot.setRemainingQuantity(execution.getQuantity()); lot.setUnitCost(mutation.getUnitCost()); lot.setLotStatus("OPEN"); lot.setUpdateTime(LocalDateTime.now()); lotDao.insert(lot);
        BigDecimal cashBefore = account.getAvailableCash();
        account.setAvailableCash(mutation.getCashAfter()); account.setUpdateTime(LocalDateTime.now()); accountDao.updateById(account);
        appendLedger(account, quote.getTradeDate(), "BUY", "FILL", fill.getFillId(), mutation.getAmount().negate(), "买入" + security.getSecurityName(), null,
                cashBefore.subtract(mutation.getAmount()));
        appendLedger(account, quote.getTradeDate(), "FEE", "FILL", fill.getFillId(), execution.getFee().negate(), "买入费用", null, mutation.getCashAfter());
        completePlan(plan, "EXECUTED", "已按下一交易日日K规则成交"); result.setFilledOrderCount(result.getFilledOrderCount() + 1);
    }

    private void executeSell(QuantPaperAccountEntity account, QuantPaperPlanEntity plan, QuantDailyQuoteEntity quote, PaperOperationResultVO result) {
        QuantSecurityEntity security = securityDao.selectById(plan.getSecurityId());
        List<QuantPaperLotEntity> lots = openLots(account.getAccountId(), plan.getSecurityId());
        BigDecimal requested = lots.stream().map(QuantPaperLotEntity::getRemainingQuantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (requested.signum() <= 0) throw new IllegalArgumentException("当前没有可卖持仓");
        boolean t0 = "ETF".equalsIgnoreCase(security.getSecurityType()) && Boolean.TRUE.equals(security.getT0AllowedFlag());
        BigDecimal eligible = lots.stream().filter(lot -> t0 || lot.getBuyDate().isBefore(quote.getTradeDate())).map(QuantPaperLotEntity::getRemainingQuantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (eligible.signum() <= 0) throw new IllegalArgumentException("T+1限制：当日买入数量不可卖出");
        BacktestForm executionForm = executionForm(account, security.getSecurityId());
        QuantTradeExecutionEngine.Execution execution = executionEngine.sell(security, quote, plan.getSignalDate(), null, eligible, quote.getOpenPrice(), executionForm, "评分退出");
        if (!execution.isAccepted()) { failOrder(account, plan, quote.getTradeDate(), requested, execution.getReason()); result.setFailedOrderCount(result.getFailedOrderCount() + 1); return; }
        List<QuantPaperTradingLedgerEngine.LotState> states = lots.stream().map(lot -> new QuantPaperTradingLedgerEngine.LotState(lot.getLotId(), lot.getBuyDate(), lot.getRemainingQuantity(), lot.getUnitCost())).collect(Collectors.toList());
        QuantPaperTradingLedgerEngine.SellMutation mutation = ledgerEngine.sell(states, requested, quote.getTradeDate(), t0, execution.getPrice(), execution.getFee());
        String status = mutation.isPartial() ? "PARTIAL" : "FILLED";
        QuantPaperOrderEntity order = order(account, plan, quote.getTradeDate(), requested, mutation.getFilledQuantity(), status, mutation.isPartial() ? "T+1可卖数量不足，部分成交" : execution.getReason());
        QuantPaperFillEntity fill = fill(account, order, security, quote.getTradeDate(), "SELL", mutation.getFilledQuantity(), execution.getPrice(), mutation.getAmount(), execution.getFee(), mutation.getRealizedProfit());
        for (QuantPaperTradingLedgerEngine.LotAllocation allocation : mutation.getAllocations()) {
            QuantPaperLotEntity lot = lotDao.selectById(allocation.getLotId()); lot.setRemainingQuantity(lot.getRemainingQuantity().subtract(allocation.getQuantity()));
            lot.setLotStatus(lot.getRemainingQuantity().signum() == 0 ? "CLOSED" : "OPEN"); lot.setUpdateTime(LocalDateTime.now()); lotDao.updateById(lot);
        }
        BigDecimal cashBefore = account.getAvailableCash();
        account.setAvailableCash(money(cashBefore.add(mutation.getNetProceeds()))); account.setUpdateTime(LocalDateTime.now()); accountDao.updateById(account);
        appendLedger(account, quote.getTradeDate(), "SELL", "FILL", fill.getFillId(), mutation.getAmount(), "卖出" + security.getSecurityName(), null,
                cashBefore.add(mutation.getAmount()));
        appendLedger(account, quote.getTradeDate(), "FEE", "FILL", fill.getFillId(), execution.getFee().negate(), "卖出费用", null, account.getAvailableCash());
        completePlan(plan, "EXECUTED", mutation.isPartial() ? "受T+1限制部分成交，剩余持仓需重新生成计划" : "已按下一交易日日K规则成交");
        if (mutation.isPartial()) result.setPartialOrderCount(result.getPartialOrderCount() + 1); else result.setFilledOrderCount(result.getFilledOrderCount() + 1);
    }

    private QuantRiskGateResult evaluatePaperBuyGate(QuantPaperAccountEntity account, Long securityId, BigDecimal plannedBuyAmount,
                                                     BigDecimal stopLoss, BigDecimal referencePrice,
                                                     BigDecimal currentTotalPositionAmount, BigDecimal currentSecurityPositionAmount,
                                                     BigDecimal todayBuyAmount) {
        if (riskGateService == null || account == null) return null;
        QuantRiskGateService.BuyRequest request = new QuantRiskGateService.BuyRequest();
        request.setEmployeeId(account.getEmployeeId());
        request.setSecurityId(securityId);
        request.setStrategyScope("FACTOR_VERSION");
        request.setStrategyRefId(account.getStrategyVersionId());
        request.setPlannedBuyAmount(plannedBuyAmount);
        request.setPlannedRiskAmount(resolvePaperPlannedRisk(plannedBuyAmount, stopLoss, referencePrice));
        request.setCurrentTotalPositionAmount(currentTotalPositionAmount);
        request.setCurrentSecurityPositionAmount(currentSecurityPositionAmount);
        request.setTotalEquity(account.getTotalEquity());
        request.setAvailableCash(account.getAvailableCash());
        request.setMaxTotalPositionPct(account.getMaxTotalPositionPct());
        request.setMaxSinglePositionPct(account.getMaxSinglePositionPct());
        request.setRiskBudgetPct(account.getRiskBudgetPct());
        request.setTodayBuyAmount(todayBuyAmount);
        request.setSyncAlerts(false);
        return riskGateService.evaluateBuyRequest(request);
    }

    private BigDecimal resolvePaperPlannedRisk(BigDecimal plannedBuyAmount, BigDecimal stopLoss, BigDecimal referencePrice) {
        if (plannedBuyAmount == null || stopLoss == null || referencePrice == null || referencePrice.signum() <= 0) return BigDecimal.ZERO;
        BigDecimal riskPerUnit = referencePrice.subtract(stopLoss).max(BigDecimal.ZERO);
        if (riskPerUnit.signum() <= 0) return BigDecimal.ZERO;
        return plannedBuyAmount.multiply(riskPerUnit).divide(referencePrice, 2, RoundingMode.HALF_UP);
    }

    private BigDecimal filledBuyAmount(Long accountId, LocalDate tradeDate) {
        if (accountId == null || tradeDate == null) return BigDecimal.ZERO;
        return fillDao.selectList(new LambdaQueryWrapper<QuantPaperFillEntity>()
                .eq(QuantPaperFillEntity::getAccountId, accountId)
                .eq(QuantPaperFillEntity::getTradeDate, tradeDate)
                .eq(QuantPaperFillEntity::getSide, "BUY"))
                .stream().map(QuantPaperFillEntity::getAmount).map(this::value).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal firstPositive(BigDecimal first, BigDecimal second) {
        return first != null && first.signum() > 0 ? first : second;
    }
    private void createPlan(QuantPaperAccountEntity account, QuantSecurityEntity security, LocalDate signalDate, String side, int score,
                            List<String> reasons, BigDecimal targetPct, BigDecimal stop, BigDecimal takeProfit, PaperOperationResultVO result) {
        Long exists = planDao.selectCount(new LambdaQueryWrapper<QuantPaperPlanEntity>().eq(QuantPaperPlanEntity::getAccountId, account.getAccountId())
                .eq(QuantPaperPlanEntity::getSecurityId, security.getSecurityId()).eq(QuantPaperPlanEntity::getSignalDate, signalDate).eq(QuantPaperPlanEntity::getSide, side));
        if (exists > 0) return;
        QuantPaperPlanEntity plan = new QuantPaperPlanEntity(); plan.setAccountId(account.getAccountId()); plan.setSecurityId(security.getSecurityId()); plan.setSymbol(security.getSymbol()); plan.setSecurityName(security.getSecurityName());
        plan.setSignalDate(signalDate); plan.setSide(side); plan.setScore(score); plan.setReasonJson(JSON.toJSONString(reasons)); plan.setTargetPositionPct(targetPct); plan.setStopLoss(stop); plan.setTakeProfit(takeProfit);
        plan.setStrategyVersionId(account.getStrategyVersionId()); plan.setStrategyVersionName(account.getStrategyVersionName()); plan.setStrategyConfigJson(account.getStrategyConfigJson()); plan.setDataCutoffDate(signalDate);
        plan.setPlanStatus("PENDING"); plan.setStatusNote("等待信号日之后的交易日日K撮合"); plan.setCreateTime(LocalDateTime.now()); plan.setUpdateTime(LocalDateTime.now()); planDao.insert(plan);
        result.setCreatedPlanCount(result.getCreatedPlanCount() + 1);
    }

    private PaperTradingOverviewVO buildOverview(QuantPaperAccountEntity account) {
        PaperTradingOverviewVO result = new PaperTradingOverviewVO(); result.setAccount(account); result.setPositions(positions(account, null));
        result.setPlans(planDao.selectList(new LambdaQueryWrapper<QuantPaperPlanEntity>().eq(QuantPaperPlanEntity::getAccountId, account.getAccountId()).orderByDesc(QuantPaperPlanEntity::getPlanId).last("LIMIT 100")));
        result.setOrders(orderDao.selectList(new LambdaQueryWrapper<QuantPaperOrderEntity>().eq(QuantPaperOrderEntity::getAccountId, account.getAccountId()).orderByDesc(QuantPaperOrderEntity::getOrderId).last("LIMIT 100")));
        result.setFills(fillDao.selectList(new LambdaQueryWrapper<QuantPaperFillEntity>().eq(QuantPaperFillEntity::getAccountId, account.getAccountId()).orderByDesc(QuantPaperFillEntity::getFillId).last("LIMIT 100")));
        result.setLedger(ledgerDao.selectList(new LambdaQueryWrapper<QuantPaperLedgerEntity>().eq(QuantPaperLedgerEntity::getAccountId, account.getAccountId()).orderByDesc(QuantPaperLedgerEntity::getLedgerId).last("LIMIT 200")));
        result.setNav(navDao.selectList(new LambdaQueryWrapper<QuantPaperNavEntity>().eq(QuantPaperNavEntity::getAccountId, account.getAccountId()).orderByAsc(QuantPaperNavEntity::getTradeDate)));
        result.setDeviation(deviation(account, result.getOrders(), result.getNav())); return result;
    }

    private List<PaperPositionVO> positions(QuantPaperAccountEntity account, LocalDate date) {
        List<QuantPaperLotEntity> lots = lotDao.selectList(new LambdaQueryWrapper<QuantPaperLotEntity>().eq(QuantPaperLotEntity::getAccountId, account.getAccountId()).eq(QuantPaperLotEntity::getLotStatus, "OPEN").gt(QuantPaperLotEntity::getRemainingQuantity, BigDecimal.ZERO).orderByAsc(QuantPaperLotEntity::getBuyDate));
        Map<Long, List<QuantPaperLotEntity>> grouped = lots.stream().collect(Collectors.groupingBy(QuantPaperLotEntity::getSecurityId, LinkedHashMap::new, Collectors.toList()));
        List<PaperPositionVO> result = new ArrayList<>(); BigDecimal equityBase = value(account.getTotalEquity()).max(BigDecimal.ONE);
        for (Map.Entry<Long, List<QuantPaperLotEntity>> entry : grouped.entrySet()) {
            List<QuantPaperLotEntity> securityLots = entry.getValue(); QuantPaperLotEntity first = securityLots.get(0);
            BigDecimal quantity = securityLots.stream().map(QuantPaperLotEntity::getRemainingQuantity).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal cost = securityLots.stream().map(lot -> lot.getUnitCost().multiply(lot.getRemainingQuantity())).reduce(BigDecimal.ZERO, BigDecimal::add);
            QuantDailyQuoteEntity quote = latestQuote(entry.getKey(), date); BigDecimal price = quote == null ? cost.divide(quantity, 6, RoundingMode.HALF_UP) : quote.getClosePrice();
            QuantSecurityEntity security = securityDao.selectById(entry.getKey());
            boolean t0 = security != null && "ETF".equalsIgnoreCase(security.getSecurityType()) && Boolean.TRUE.equals(security.getT0AllowedFlag());
            PaperPositionVO position = new PaperPositionVO(); position.setSecurityId(entry.getKey()); position.setSymbol(first.getSymbol()); position.setSecurityName(first.getSecurityName()); position.setQuantity(quantity);
            position.setAvailableQuantity(availableQuantity(securityLots, date == null ? LocalDate.now() : date, t0)); position.setAverageCost(cost.divide(quantity, 6, RoundingMode.HALF_UP)); position.setLatestPrice(price);
            position.setMarketValue(money(price.multiply(quantity))); position.setUnrealizedProfit(money(position.getMarketValue().subtract(cost)));
            position.setPositionPct(position.getMarketValue().multiply(ONE_HUNDRED).divide(equityBase, 2, RoundingMode.HALF_UP));
            position.setLatestBuyDate(securityLots.stream().map(QuantPaperLotEntity::getBuyDate).max(LocalDate::compareTo).orElse(null)); result.add(position);
        }
        return result;
    }

    private void refreshNav(QuantPaperAccountEntity account, LocalDate date) { snapshot(account, date == null ? latestMarketDate(account) : date, positions(account, date)); }
    private void snapshot(QuantPaperAccountEntity account, LocalDate date, List<PaperPositionVO> positions) {
        if (date == null) date = LocalDate.now();
        BigDecimal market = positions.stream().map(PaperPositionVO::getMarketValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal unrealized = positions.stream().map(PaperPositionVO::getUnrealizedProfit).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal realized = fillDao.selectList(new LambdaQueryWrapper<QuantPaperFillEntity>().eq(QuantPaperFillEntity::getAccountId, account.getAccountId()).eq(QuantPaperFillEntity::getSide, "SELL"))
                .stream().map(QuantPaperFillEntity::getRealizedProfit).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal equity = money(account.getAvailableCash().add(account.getFrozenCash()).add(market)); account.setTotalEquity(equity); account.setUpdateTime(LocalDateTime.now()); accountDao.updateById(account);
        QuantPaperNavEntity nav = navDao.selectOne(new LambdaQueryWrapper<QuantPaperNavEntity>().eq(QuantPaperNavEntity::getAccountId, account.getAccountId()).eq(QuantPaperNavEntity::getTradeDate, date).last("LIMIT 1"));
        if (nav == null) { nav = new QuantPaperNavEntity(); nav.setAccountId(account.getAccountId()); nav.setTradeDate(date); nav.setCreateTime(LocalDateTime.now()); }
        nav.setAvailableCash(account.getAvailableCash()); nav.setFrozenCash(account.getFrozenCash()); nav.setMarketValue(market); nav.setTotalEquity(equity); nav.setRealizedProfit(money(realized)); nav.setUnrealizedProfit(money(unrealized)); nav.setPositionCount(positions.size());
        if (nav.getNavId() == null) navDao.insert(nav); else navDao.updateById(nav);
    }

    private PaperDeviationVO deviation(QuantPaperAccountEntity account, List<QuantPaperOrderEntity> orders, List<QuantPaperNavEntity> nav) {
        PaperDeviationVO result = new PaperDeviationVO(); int filled = (int) orders.stream().filter(item -> "FILLED".equals(item.getOrderStatus()) || "PARTIAL".equals(item.getOrderStatus())).count();
        result.setOrderCount(orders.size()); result.setFilledOrderCount(filled); result.setFillRatePct(orders.isEmpty() ? BigDecimal.ZERO : BigDecimal.valueOf(filled * 100L).divide(BigDecimal.valueOf(orders.size()), 2, RoundingMode.HALF_UP));
        result.setCompletedSellCount((int) orders.stream().filter(item -> "SELL".equals(item.getSide()) && ("FILLED".equals(item.getOrderStatus()) || "PARTIAL".equals(item.getOrderStatus()))).count());
        result.setPaperReturnPct(account.getTotalEquity().divide(account.getInitialCash(), 8, RoundingMode.HALF_UP).subtract(BigDecimal.ONE).multiply(ONE_HUNDRED).setScale(2, RoundingMode.HALF_UP));
        result.setPaperMaxDrawdownPct(maxDrawdown(nav)); result.setConfiguredSlippagePct(account.getSlippageRate().multiply(ONE_HUNDRED).setScale(4, RoundingMode.HALF_UP));
        QuantRollingBacktestRunEntity rolling = rollingRunDao.selectOne(new LambdaQueryWrapper<QuantRollingBacktestRunEntity>().eq(QuantRollingBacktestRunEntity::getEmployeeId, account.getEmployeeId())
                .eq(account.getStrategyVersionId() != null, QuantRollingBacktestRunEntity::getStrategyVersionId, account.getStrategyVersionId()).orderByDesc(QuantRollingBacktestRunEntity::getRunId).last("LIMIT 1"));
        if (rolling != null) { result.setRollingAverageReturnPct(rolling.getAverageValidationReturnPct()); result.setRollingAverageMaxDrawdownPct(rolling.getAverageMaxDrawdownPct()); result.setComparisonNote("模拟盘与最近一次同策略滚动验证对照；样本数量和区间不同，差异仅用于发现执行偏离"); }
        else result.setComparisonNote("尚无可对照的同策略滚动验证记录，请先完成第5阶段环境验收");
        return result;
    }

    private QuantPaperOrderEntity order(QuantPaperAccountEntity account, QuantPaperPlanEntity plan, LocalDate date, BigDecimal requested, BigDecimal filled, String status, String reason) {
        QuantPaperOrderEntity order = new QuantPaperOrderEntity(); order.setAccountId(account.getAccountId()); order.setPlanId(plan.getPlanId()); order.setSecurityId(plan.getSecurityId()); order.setSymbol(plan.getSymbol()); order.setSecurityName(plan.getSecurityName());
        order.setSignalDate(plan.getSignalDate()); order.setOrderDate(date); order.setSide(plan.getSide()); order.setRequestedQuantity(value(requested)); order.setFilledQuantity(value(filled)); order.setOrderStatus(status); order.setReason(reason); order.setCreateTime(LocalDateTime.now()); orderDao.insert(order); return order;
    }
    private QuantPaperFillEntity fill(QuantPaperAccountEntity account, QuantPaperOrderEntity order, QuantSecurityEntity security, LocalDate date, String side, BigDecimal quantity, BigDecimal price, BigDecimal amount, BigDecimal fee, BigDecimal realized) {
        QuantPaperFillEntity fill = new QuantPaperFillEntity(); fill.setAccountId(account.getAccountId()); fill.setOrderId(order.getOrderId()); fill.setSecurityId(security.getSecurityId()); fill.setSymbol(security.getSymbol()); fill.setSecurityName(security.getSecurityName()); fill.setTradeDate(date); fill.setSide(side); fill.setQuantity(quantity); fill.setFillPrice(price); fill.setAmount(money(amount)); fill.setFee(money(fee)); fill.setRealizedProfit(money(realized)); fill.setCreateTime(LocalDateTime.now()); fillDao.insert(fill); return fill;
    }
    private void failOrder(QuantPaperAccountEntity account, QuantPaperPlanEntity plan, LocalDate date, BigDecimal requested, String reason) { order(account, plan, date, requested, BigDecimal.ZERO, "FAILED", reason); completePlan(plan, "FAILED", reason); }
    private void completePlan(QuantPaperPlanEntity plan, String status, String note) { plan.setPlanStatus(status); plan.setStatusNote(note); plan.setUpdateTime(LocalDateTime.now()); planDao.updateById(plan); }
    private void appendLedger(QuantPaperAccountEntity account, LocalDate date, String type, String referenceType, Long referenceId, BigDecimal change, String note, Long reversalOf) {
        appendLedger(account, date, type, referenceType, referenceId, change, note, reversalOf, account.getAvailableCash());
    }
    private void appendLedger(QuantPaperAccountEntity account, LocalDate date, String type, String referenceType, Long referenceId, BigDecimal change, String note, Long reversalOf, BigDecimal cashBalance) {
        QuantPaperLedgerEntity ledger = new QuantPaperLedgerEntity(); ledger.setAccountId(account.getAccountId()); ledger.setTradeDate(date); ledger.setBusinessType(type); ledger.setReferenceType(referenceType); ledger.setReferenceId(referenceId); ledger.setCashChange(money(change));
        ledger.setCashBalance(money(cashBalance)); ledger.setNote(note); ledger.setReversalOfLedgerId(reversalOf); ledger.setCreateTime(LocalDateTime.now()); ledgerDao.insert(ledger);
    }

    private QuantDailyQuoteEntity executionQuote(QuantPaperPlanEntity plan, LocalDate date) {
        LambdaQueryWrapper<QuantDailyQuoteEntity> wrapper = new LambdaQueryWrapper<QuantDailyQuoteEntity>().eq(QuantDailyQuoteEntity::getSecurityId, plan.getSecurityId()).eq(QuantDailyQuoteEntity::getAdjustType, "forward").gt(QuantDailyQuoteEntity::getTradeDate, plan.getSignalDate());
        if (date != null) wrapper.eq(QuantDailyQuoteEntity::getTradeDate, date); else wrapper.orderByAsc(QuantDailyQuoteEntity::getTradeDate);
        return dailyQuoteDao.selectOne(wrapper.last("LIMIT 1"));
    }
    private QuantDailyQuoteEntity latestQuote(Long securityId, LocalDate date) { LambdaQueryWrapper<QuantDailyQuoteEntity> wrapper = new LambdaQueryWrapper<QuantDailyQuoteEntity>().eq(QuantDailyQuoteEntity::getSecurityId, securityId).eq(QuantDailyQuoteEntity::getAdjustType, "forward"); if (date != null) wrapper.le(QuantDailyQuoteEntity::getTradeDate, date); return dailyQuoteDao.selectOne(wrapper.orderByDesc(QuantDailyQuoteEntity::getTradeDate).last("LIMIT 1")); }
    private List<QuantDailyQuoteEntity> recentQuotes(Long securityId, LocalDate date, int limit) { List<QuantDailyQuoteEntity> result = dailyQuoteDao.selectList(new LambdaQueryWrapper<QuantDailyQuoteEntity>().eq(QuantDailyQuoteEntity::getSecurityId, securityId).eq(QuantDailyQuoteEntity::getAdjustType, "forward").le(date != null, QuantDailyQuoteEntity::getTradeDate, date).orderByDesc(QuantDailyQuoteEntity::getTradeDate).last("LIMIT " + limit)); Collections.reverse(result); return result; }
    private List<QuantPaperLotEntity> openLots(Long accountId, Long securityId) { return lotDao.selectList(new LambdaQueryWrapper<QuantPaperLotEntity>().eq(QuantPaperLotEntity::getAccountId, accountId).eq(QuantPaperLotEntity::getSecurityId, securityId).eq(QuantPaperLotEntity::getLotStatus, "OPEN").gt(QuantPaperLotEntity::getRemainingQuantity, BigDecimal.ZERO).orderByAsc(QuantPaperLotEntity::getBuyDate).orderByAsc(QuantPaperLotEntity::getLotId)); }
    private BigDecimal availableQuantity(List<QuantPaperLotEntity> lots, LocalDate date, boolean t0) { return lots.stream().filter(lot -> t0 || lot.getBuyDate().isBefore(date)).map(QuantPaperLotEntity::getRemainingQuantity).reduce(BigDecimal.ZERO, BigDecimal::add); }
    private PaperPositionVO findPosition(List<PaperPositionVO> positions, Long securityId) { return positions.stream().filter(item -> securityId.equals(item.getSecurityId())).findFirst().orElse(null); }
    private BacktestForm executionForm(QuantPaperAccountEntity account, Long securityId) { BacktestForm form = new BacktestForm(); form.setSecurityId(securityId); form.setInitialCapital(account.getTotalEquity()); form.setMaxTotalPositionPct(account.getMaxTotalPositionPct()); form.setMaxSinglePositionPct(account.getMaxSinglePositionPct()); form.setRiskBudgetPct(account.getRiskBudgetPct()); form.setCommissionRate(account.getCommissionRate()); form.setMinimumCommission(account.getMinimumCommission()); form.setStampDutyRate(account.getStampDutyRate()); form.setTransferFeeRate(account.getTransferFeeRate()); form.setSlippageRate(account.getSlippageRate()); return form; }
    private LocalDate latestMarketDate(QuantPaperAccountEntity account) {
        List<QuantPaperLotEntity> lots = lotDao.selectList(new LambdaQueryWrapper<QuantPaperLotEntity>().eq(QuantPaperLotEntity::getAccountId, account.getAccountId())
                .eq(QuantPaperLotEntity::getLotStatus, "OPEN").gt(QuantPaperLotEntity::getRemainingQuantity, BigDecimal.ZERO));
        LocalDate latestQuoteDate = lots.stream().map(QuantPaperLotEntity::getSecurityId).distinct().map(securityId -> latestQuote(securityId, null))
                .filter(quote -> quote != null && quote.getTradeDate() != null).map(QuantDailyQuoteEntity::getTradeDate).max(LocalDate::compareTo).orElse(null);
        if (latestQuoteDate != null) return latestQuoteDate;
        QuantPaperNavEntity nav = navDao.selectOne(new LambdaQueryWrapper<QuantPaperNavEntity>().eq(QuantPaperNavEntity::getAccountId, account.getAccountId()).orderByDesc(QuantPaperNavEntity::getTradeDate).last("LIMIT 1"));
        return nav == null ? LocalDate.now() : nav.getTradeDate();
    }
    private BigDecimal maxDrawdown(List<QuantPaperNavEntity> nav) { BigDecimal peak = null, worst = BigDecimal.ZERO; for (QuantPaperNavEntity point : nav) { if (peak == null || point.getTotalEquity().compareTo(peak) > 0) peak = point.getTotalEquity(); if (peak.signum() > 0) { BigDecimal drawdown = point.getTotalEquity().divide(peak, 8, RoundingMode.HALF_UP).subtract(BigDecimal.ONE).multiply(ONE_HUNDRED); if (drawdown.compareTo(worst) < 0) worst = drawdown; } } return worst.setScale(2, RoundingMode.HALF_UP); }
    private QuantPaperAccountEntity ownedAccount(Long accountId, boolean required) { Long employeeId = currentEmployeeId(); LambdaQueryWrapper<QuantPaperAccountEntity> wrapper = new LambdaQueryWrapper<QuantPaperAccountEntity>().eq(QuantPaperAccountEntity::getEmployeeId, employeeId); if (accountId != null) wrapper.eq(QuantPaperAccountEntity::getAccountId, accountId); QuantPaperAccountEntity result = accountDao.selectOne(wrapper.last("LIMIT 1")); if (result == null && required) throw new BusinessException("模拟账户不存在或无权访问"); return result; }
    private int countPlans(Long accountId) { return planDao.selectCount(new LambdaQueryWrapper<QuantPaperPlanEntity>().eq(QuantPaperPlanEntity::getAccountId, accountId)).intValue(); }
    private int countOrders(Long accountId) { return orderDao.selectCount(new LambdaQueryWrapper<QuantPaperOrderEntity>().eq(QuantPaperOrderEntity::getAccountId, accountId)).intValue(); }
    private int countLots(Long accountId) { return lotDao.selectCount(new LambdaQueryWrapper<QuantPaperLotEntity>().eq(QuantPaperLotEntity::getAccountId, accountId)).intValue(); }
    private Long currentEmployeeId() { Long id = AdminRequestUtil.getRequestUserId(); if (id == null) throw new BusinessException("无法获取当前登录用户"); return id; }
    private BigDecimal money(BigDecimal value) { return value(value).setScale(2, RoundingMode.HALF_UP); }
    private BigDecimal value(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }
    private String cell(String value) { return '"' + (value == null ? "" : value.replace("\"", "\"\"")) + '"'; }
}
