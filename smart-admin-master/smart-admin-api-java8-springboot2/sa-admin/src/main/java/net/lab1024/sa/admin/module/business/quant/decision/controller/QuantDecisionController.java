package net.lab1024.sa.admin.module.business.quant.decision.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.BacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.BatchBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.SegmentedBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.DecisionAnalyzeForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PortfolioSettingSaveForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PortfolioBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.RollingBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PositionSaveForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.ResearchPromotionReviewForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BatchBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BacktestIndustryOptionVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.SegmentedBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioOverviewVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioSettingVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.StockDecisionVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantFactorScoreSnapshotVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RecommendationAuditVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationTaskStatusVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchChampionForwardResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchChampionForwardTaskStatusVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchPromotionReadinessVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioBacktestRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantRollingBacktestRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorLayerValidationRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantDecisionService;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantFactorScoreSnapshotService;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantFactorLayerValidationService;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantFactorLayerValidationTaskService;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantResearchForwardTaskService;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantResearchPromotionReviewService;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantBacktestUniverseService;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantPortfolioBacktestService;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantRollingBacktestService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;
import java.util.List;

@RestController
@RequestMapping("/quant/decision")
@Tag(name = "量化系统-持仓与个股决策")
public class QuantDecisionController {

    @Resource
    private QuantDecisionService decisionService;
    @Resource
    private QuantPortfolioBacktestService portfolioBacktestService;
    @Resource
    private QuantRollingBacktestService rollingBacktestService;
    @Resource
    private QuantBacktestUniverseService backtestUniverseService;
    @Resource
    private QuantFactorScoreSnapshotService factorScoreSnapshotService;
    @Resource
    private QuantFactorLayerValidationService factorLayerValidationService;
    @Resource
    private QuantFactorLayerValidationTaskService factorLayerValidationTaskService;
    @Resource
    private QuantResearchForwardTaskService researchForwardTaskService;
    @Resource
    private QuantResearchPromotionReviewService researchPromotionReviewService;

    @GetMapping("/overview")
    @Operation(summary = "查询当前用户持仓总览", description = "按最新可用行情计算持仓市值、累计浮盈亏和账户仓位；forceRefresh=true时优先刷新行情。")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<PortfolioOverviewVO> overview(@RequestParam(defaultValue = "false") boolean forceRefresh) {
        return decisionService.getOverview(forceRefresh);
    }

    @PostMapping("/position/save")
    @Operation(summary = "新增或修改持仓", description = "保存证券、持仓数量、可卖数量、成本价、持仓金额和首次买入日期。")
    @SaCheckPermission("quant:decision:update")
    public ResponseDTO<String> savePosition(@RequestBody @Valid PositionSaveForm form) {
        return decisionService.savePosition(form);
    }

    @GetMapping("/position/delete/{positionId}")
    @Operation(summary = "删除持仓", description = "仅删除当前登录用户拥有的持仓记录。")
    @SaCheckPermission("quant:decision:update")
    public ResponseDTO<String> deletePosition(@PathVariable Long positionId) {
        return decisionService.deletePosition(positionId);
    }

    @GetMapping("/setting")
    @Operation(summary = "查询账户风控配置", description = "返回账户总资金、最大总仓位、单只最大仓位和风险偏好。")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<PortfolioSettingVO> getSetting() {
        return decisionService.getSetting();
    }

    @PostMapping("/setting/save")
    @Operation(summary = "保存账户风控配置", description = "仓位字段使用0到100的百分数口径，供仓位建议和风险提示使用。")
    @SaCheckPermission("quant:decision:update")
    public ResponseDTO<String> saveSetting(@RequestBody @Valid PortfolioSettingSaveForm form) {
        return decisionService.saveSetting(form);
    }

    @PostMapping("/analyze")
    @Operation(summary = "生成个股量化决策", description = "基于本地日K、技术因子、当前持仓和风控配置生成买入、卖出或观望参考，不会自动下单。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<StockDecisionVO> analyze(@RequestBody @Valid DecisionAnalyzeForm form) {
        return decisionService.analyze(form);
    }
    @GetMapping("/factor-snapshot/recent/{securityId}")
    @Operation(summary = "查询最近因子评分快照", description = "返回当前登录用户对指定标的最近保存的因子评分快照。")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<List<QuantFactorScoreSnapshotVO>> recentFactorSnapshots(@PathVariable Long securityId,
                                                                               @RequestParam(defaultValue = "10") int limit) {
        return ResponseDTO.ok(factorScoreSnapshotService.listRecent(AdminRequestUtil.getRequestUserId(), securityId, limit));
    }

    @GetMapping("/factor-snapshot/audit/{snapshotId}")
    @Operation(summary = "查询推荐计算审计证据", description = "按快照返回评分日期、数据截止日、策略版本、因子、参数、分位和风险门禁，并标记未来数据或证据缺失风险。")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<RecommendationAuditVO> recommendationAudit(@PathVariable Long snapshotId) {
        RecommendationAuditVO audit = factorScoreSnapshotService.getRecommendationAudit(
                AdminRequestUtil.getRequestUserId(), snapshotId);
        if (audit == null) return ResponseDTO.userErrorParam("推荐审计快照不存在或无权访问");
        return ResponseDTO.ok(audit);
    }

    @GetMapping("/factor-layer/history")
    @Operation(summary = "查询因子分层收益验证批次", description = "返回当前用户最近的因子验证批次摘要，用于长期追踪策略参数稳定性。")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<List<QuantFactorLayerValidationRunEntity>> factorLayerHistory(@RequestParam(defaultValue = "20") int limit) {
        return ResponseDTO.ok(factorLayerValidationService.history(limit));
    }
    @PostMapping("/factor-layer/validate")
    @Operation(summary = "执行因子分层收益验证", description = "按历史T日评分和T+n日收益分层，验证高分组是否稳定跑赢低分组。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<FactorLayerValidationResultVO> validateFactorLayer(@RequestBody @Valid FactorLayerValidationForm form) {
        return factorLayerValidationService.validate(form);
    }

    @PostMapping("/factor-layer/validation-task/start")
    @Operation(summary = "启动因子分层收益验证任务", description = "在后台串行执行耗时验证，避免网关超时中断。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<FactorLayerValidationTaskStatusVO> startFactorLayerValidationTask(
            @RequestBody @Valid FactorLayerValidationForm form) {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) return ResponseDTO.userErrorParam("无法获取当前登录用户");
        if (!factorLayerValidationTaskService.startAsync(form, employeeId)) {
            return ResponseDTO.userErrorParam("已有横截面因子验证正在运行，请等待当前任务完成");
        }
        return ResponseDTO.ok(factorLayerValidationTaskService.getStatus(employeeId));
    }

    @GetMapping("/factor-layer/validation-task/status")
    @Operation(summary = "查询因子分层收益验证任务状态")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<FactorLayerValidationTaskStatusVO> factorLayerValidationTaskStatus() {
        return ResponseDTO.ok(factorLayerValidationTaskService.getStatus(AdminRequestUtil.getRequestUserId()));
    }

    @PostMapping("/factor-layer/research-forward/start")
    @Operation(summary = "启动冻结研究冠军前向检查", description = "冻结最近V31基线配置，只评价基线结束日之后的新增成熟标签，不进入正式候选排序。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<ResearchChampionForwardTaskStatusVO> startResearchForwardTask() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) return ResponseDTO.userErrorParam("无法获取当前登录用户");
        if (!researchForwardTaskService.startAsync(employeeId)) {
            return ResponseDTO.userErrorParam("已有冻结研究前向检查正在运行，请等待当前任务完成");
        }
        return ResponseDTO.ok(researchForwardTaskService.getStatus(employeeId));
    }

    @GetMapping("/factor-layer/research-forward/status")
    @Operation(summary = "查询冻结研究冠军前向检查任务")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<ResearchChampionForwardTaskStatusVO> researchForwardTaskStatus() {
        return ResponseDTO.ok(researchForwardTaskService.getStatus(AdminRequestUtil.getRequestUserId()));
    }

    @GetMapping("/factor-layer/research-forward/latest")
    @Operation(summary = "查询最近冻结研究冠军前向结果")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<ResearchChampionForwardResultVO> latestResearchForward() {
        return ResponseDTO.ok(factorLayerValidationService.latestResearchForward(
                AdminRequestUtil.getRequestUserId()));
    }

    @GetMapping("/factor-layer/research-forward/promotion-readiness")
    @Operation(summary = "查询冻结研究冠军受限试用就绪度", description = "只读评估60日前向门禁和人工审核记录，不修改生产配置。")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<ResearchPromotionReadinessVO> researchPromotionReadiness() {
        return ResponseDTO.ok(researchPromotionReviewService.readiness(
                AdminRequestUtil.getRequestUserId()));
    }

    @PostMapping("/factor-layer/research-forward/promotion-review")
    @Operation(summary = "提交冻结研究冠军人工审核", description = "仅保存批准受限试用、延后或拒绝的证据快照，不自动启用策略或创建订单。")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<ResearchPromotionReadinessVO> submitResearchPromotionReview(
            @RequestBody @Valid ResearchPromotionReviewForm form) {
        return researchPromotionReviewService.submit(AdminRequestUtil.getRequestUserId(), form);
    }
    @PostMapping("/backtest")
    @Operation(summary = "执行个股历史回测", description = "使用指定标的的历史日K验证当前决策规则，返回收益、回撤和交易明细。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<BacktestResultVO> backtest(@RequestBody @Valid BacktestForm form) {
        return decisionService.backtest(form);
    }

    @PostMapping("/backtest/batch")
    @Operation(summary = "执行批量历史回测", description = "按标的类型批量验证当前决策规则，返回整体统计和每只标的的关键指标。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<BatchBacktestResultVO> batchBacktest(@RequestBody @Valid BatchBacktestForm form) {
        return decisionService.batchBacktest(form);
    }

    @GetMapping("/backtest/industry/options")
    @Operation(summary = "查询批量回测行业选项", description = "返回东方财富当前行业板块代码和名称，供批量回测限定行业范围。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<List<BacktestIndustryOptionVO>> backtestIndustryOptions() {
        return ResponseDTO.ok(backtestUniverseService.listIndustryOptions());
    }

    @PostMapping("/backtest/segmented")
    @Operation(summary = "执行调参区与样本外分段验证")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<SegmentedBacktestResultVO> segmentedBacktest(@RequestBody @Valid SegmentedBacktestForm form) {
        return decisionService.segmentedBacktest(form);
    }

    @PostMapping("/backtest/portfolio")
    @Operation(summary = "执行共享资金组合回测", description = "所有标的共用现金和仓位上限，每日先卖后买并按前一日评分确定买入顺序。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<PortfolioBacktestResultVO> portfolioBacktest(@RequestBody @Valid PortfolioBacktestForm form) {
        return portfolioBacktestService.run(form);
    }

    @GetMapping("/backtest/portfolio/history")
    @Operation(summary = "查询组合回测历史")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<List<QuantPortfolioBacktestRunEntity>> portfolioHistory(@RequestParam(defaultValue = "20") int limit) {
        return portfolioBacktestService.history(limit);
    }

    @GetMapping("/backtest/portfolio/{runId}")
    @Operation(summary = "查询组合回测明细")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<PortfolioBacktestResultVO> portfolioDetail(@PathVariable Long runId) {
        return portfolioBacktestService.detail(runId);
    }

    @PostMapping("/backtest/rolling")
    @Operation(summary = "执行滚动样本外与参数敏感性验证", description = "固定策略版本，使用互不重叠验证窗口重复执行共享资金组合回测。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<RollingBacktestResultVO> rollingBacktest(@RequestBody @Valid RollingBacktestForm form) {
        return rollingBacktestService.run(form);
    }

    @GetMapping("/backtest/rolling/history")
    @Operation(summary = "查询滚动验证历史")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<List<QuantRollingBacktestRunEntity>> rollingHistory(@RequestParam(defaultValue = "20") int limit) {
        return rollingBacktestService.history(limit);
    }

    @GetMapping("/backtest/rolling/{runId}")
    @Operation(summary = "查询滚动验证明细")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<RollingBacktestResultVO> rollingDetail(@PathVariable Long runId) {
        return rollingBacktestService.detail(runId);
    }
}
