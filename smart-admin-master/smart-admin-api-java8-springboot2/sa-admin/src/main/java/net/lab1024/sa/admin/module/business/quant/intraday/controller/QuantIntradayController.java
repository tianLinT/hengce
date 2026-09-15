package net.lab1024.sa.admin.module.business.quant.intraday.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayDecisionEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayReplayRunEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayStrategyConfigEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.form.QuantIntradayConfigSaveForm;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.form.QuantIntradayReplayBatchForm;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.form.QuantIntradayReplayForm;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.form.QuantIntradaySignalAdoptionSaveForm;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayDecisionVO;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayReplayBatchVO;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayReplayDetailVO;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayReplayStatsVO;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayReplayVO;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayPromotionReadinessVO;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradaySignalAdoptionVO;
import net.lab1024.sa.admin.module.business.quant.intraday.service.QuantIntradayDecisionService;
import net.lab1024.sa.admin.module.business.quant.intraday.service.QuantIntradayReplayService;
import net.lab1024.sa.admin.module.business.quant.intraday.service.QuantIntradaySignalAdoptionService;
import net.lab1024.sa.admin.module.business.quant.intraday.service.QuantIntradayStrategyConfigService;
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
import java.util.List;

/** 盘中分时辅助决策接口，不包含任何真实券商委托能力。 */
@RestController
@RequestMapping("/quant/intraday")
@Tag(name = "量化系统-盘中分时决策")
public class QuantIntradayController {

    @Resource private QuantIntradayDecisionService quantIntradayDecisionService;
    @Resource private QuantIntradayStrategyConfigService quantIntradayStrategyConfigService;
    @Resource private QuantIntradayReplayService quantIntradayReplayService;
    @Resource private QuantIntradaySignalAdoptionService quantIntradaySignalAdoptionService;

    @GetMapping("/decision/{securityId}")
    @Operation(summary = "生成盘中分时决策", description = "日线决定方向，5分钟K判断时机；只生成参考或影子记录，不连接券商。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<QuantIntradayDecisionVO> decision(@PathVariable Long securityId,
            @RequestParam(defaultValue = "false") boolean forceRefresh) {
        return quantIntradayDecisionService.analyze(securityId, forceRefresh);
    }

    @GetMapping("/decision/history/{securityId}")
    @Operation(summary = "查询盘中决策历史")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<List<QuantIntradayDecisionEntity>> decisionHistory(@PathVariable Long securityId,
            @RequestParam(defaultValue = "30") int limit) {
        return ResponseDTO.ok(quantIntradayDecisionService.history(securityId, limit));
    }

    @PostMapping("/adoption")
    @Operation(summary = "记录盘中信号人工采纳结果", description = "记录用户是否执行、观察或忽略某条盘中决策，不连接券商、不代表真实订单。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<QuantIntradaySignalAdoptionVO> saveAdoption(@RequestBody @Valid QuantIntradaySignalAdoptionSaveForm form) {
        return ResponseDTO.ok(quantIntradaySignalAdoptionService.save(form));
    }

    @GetMapping("/adoption/decision/{decisionId}")
    @Operation(summary = "查询某条盘中决策的人工采纳结果")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<QuantIntradaySignalAdoptionVO> adoptionByDecision(@PathVariable Long decisionId) {
        return ResponseDTO.ok(quantIntradaySignalAdoptionService.getByDecision(decisionId));
    }

    @GetMapping("/adoption/recent/{securityId}")
    @Operation(summary = "查询标的近期盘中信号采纳记录")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<List<QuantIntradaySignalAdoptionVO>> recentAdoptions(@PathVariable Long securityId,
            @RequestParam(defaultValue = "10") int limit) {
        return ResponseDTO.ok(quantIntradaySignalAdoptionService.recent(securityId, limit));
    }

    @GetMapping("/strategy/config")
    @Operation(summary = "查询当前盘中策略配置")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<QuantIntradayStrategyConfigEntity> activeConfig() {
        return ResponseDTO.ok(quantIntradayStrategyConfigService.active());
    }

    @GetMapping("/strategy/config/list")
    @Operation(summary = "查询盘中策略配置版本")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<List<QuantIntradayStrategyConfigEntity>> configList() {
        return ResponseDTO.ok(quantIntradayStrategyConfigService.list());
    }

    @PostMapping("/strategy/config/version")
    @Operation(summary = "创建并启用盘中策略配置版本")
    @SaCheckPermission("quant:decision:update")
    public ResponseDTO<QuantIntradayStrategyConfigEntity> saveConfig(@RequestBody @Valid QuantIntradayConfigSaveForm form) {
        return ResponseDTO.ok(quantIntradayStrategyConfigService.saveVersion(form));
    }

    @PostMapping("/strategy/config/promotion-readiness")
    @Operation(summary = "预检盘中策略正式启用证据", description = "比较1分钟确认通过与未通过样本的扣费后表现，不保存配置。")
    @SaCheckPermission("quant:decision:update")
    public ResponseDTO<QuantIntradayPromotionReadinessVO> promotionReadiness(
            @RequestBody @Valid QuantIntradayConfigSaveForm form) {
        return ResponseDTO.ok(quantIntradayStrategyConfigService.promotionReadiness(form));
    }

    @PostMapping("/replay/start")
    @Operation(summary = "执行单日分钟顺序回放", description = "只使用当前时点之前的分钟K计算信号，不接券商、不生成真实订单。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<QuantIntradayReplayVO> replay(@RequestBody @Valid QuantIntradayReplayForm form) {
        return quantIntradayReplayService.run(form);
    }

    @PostMapping("/replay/batch/start")
    @Operation(summary = "批量执行分钟顺序回放", description = "用于扩大盘中参数样本；单次最多80个标的-日期组合，不连接券商、不生成真实订单。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<QuantIntradayReplayBatchVO> replayBatch(@RequestBody @Valid QuantIntradayReplayBatchForm form) {
        return quantIntradayReplayService.batchRun(form);
    }

    @GetMapping("/replay/stats")
    @Operation(summary = "查询盘中回放统计", description = "按策略配置和行情环境聚合最近回放结果，用于比较参数稳定性。")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<QuantIntradayReplayStatsVO> replayStats(@RequestParam(defaultValue = "200") int limit) {
        return ResponseDTO.ok(quantIntradayReplayService.stats(limit));
    }
    @GetMapping("/replay/history")
    @Operation(summary = "查询盘中回放记录")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<List<QuantIntradayReplayRunEntity>> replayHistory(@RequestParam(defaultValue = "20") int limit) {
        return ResponseDTO.ok(quantIntradayReplayService.history(limit));
    }

    @GetMapping("/replay/{runId}/detail")
    @Operation(summary = "查询单次分钟回放逐次明细", description = "返回逐次信号、下一根模拟成交和1分钟影子确认状态；支持 offset/limit 分页，不生成订单。")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<QuantIntradayReplayDetailVO> replayDetail(@PathVariable Long runId,
                                                                  @RequestParam(defaultValue = "0") int offset,
                                                                  @RequestParam(defaultValue = "2000") int limit) {
        return ResponseDTO.ok(quantIntradayReplayService.detail(runId, offset, limit));
    }
}
