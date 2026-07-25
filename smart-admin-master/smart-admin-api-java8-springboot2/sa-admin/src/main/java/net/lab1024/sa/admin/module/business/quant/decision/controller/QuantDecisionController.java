package net.lab1024.sa.admin.module.business.quant.decision.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.BacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.BatchBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.SegmentedBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.DecisionAnalyzeForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PortfolioSettingSaveForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PositionSaveForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BatchBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.SegmentedBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioOverviewVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioSettingVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.StockDecisionVO;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantDecisionService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;

@RestController
@RequestMapping("/quant/decision")
@Tag(name = "量化系统-持仓与个股决策")
public class QuantDecisionController {

    @Resource
    private QuantDecisionService decisionService;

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

    @PostMapping("/backtest/segmented")
    @Operation(summary = "执行调参区与样本外分段验证")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<SegmentedBacktestResultVO> segmentedBacktest(@RequestBody @Valid SegmentedBacktestForm form) {
        return decisionService.segmentedBacktest(form);
    }
}
