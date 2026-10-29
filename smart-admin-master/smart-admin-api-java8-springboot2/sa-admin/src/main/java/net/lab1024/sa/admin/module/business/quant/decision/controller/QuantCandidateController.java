package net.lab1024.sa.admin.module.business.quant.decision.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.CandidateQueryForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.CandidateManualReviewSaveForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidateForwardValidationVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidateManualReviewListVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidateManualReviewVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidatePoolVO;
import net.lab1024.sa.admin.module.business.quant.decision.job.QuantLongTaskLimits;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantCandidateOutcomeService;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantCandidateForwardValidationService;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantCandidateManualReviewService;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantCandidateService;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;
import java.time.LocalDate;

@RestController
@RequestMapping("/quant/decision/candidates")
@Tag(name = "量化系统-量化候选池")
public class QuantCandidateController {

    @Resource
    private QuantCandidateService quantCandidateService;

    @Resource
    private QuantCandidateForwardValidationService forwardValidationService;

    @Resource
    private QuantCandidateOutcomeService outcomeService;

    @Resource
    private QuantCandidateManualReviewService manualReviewService;

    @PostMapping("/scan")
    @Operation(summary = "扫描量化候选池", description = "扫描本地已有的前复权日K，按技术评分、流动性和板块资金共振筛选A股或ETF。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<CandidatePoolVO> scan(@RequestBody @Valid CandidateQueryForm form) {
        return quantCandidateService.scan(form);
    }

    @GetMapping("/forward-validation")
    @Operation(summary = "正式候选前向验证", description = "汇总系统每日正式候选的5/10/20交易日真实收益、跨行业两周模拟观察、行业基准、失效原因和挑战者旁路结果。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<CandidateForwardValidationVO> forwardValidation(
            @RequestParam(defaultValue = "STOCK") String securityType,
            @RequestParam(defaultValue = "180") Integer lookbackDays) {
        return ResponseDTO.ok(forwardValidationService.summary(AdminRequestUtil.getRequestUserId(), securityType, lookbackDays));
    }

    @PostMapping("/forward-validation/fill")
    @Operation(summary = "立即回填正式候选前向结果", description = "补齐已成熟正式候选的5/10/20交易日结果；单条失败会保留审计并继续处理，不阻断后续候选。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<QuantCandidateOutcomeService.FillResult> fillForwardOutcomes(
            @RequestParam(defaultValue = "2000") Integer limit) {
        int safeLimit = QuantLongTaskLimits.outcomeFillLimit(
                limit == null ? QuantLongTaskLimits.OUTCOME_FILL_DEFAULT : limit);
        return ResponseDTO.ok(outcomeService.fillPending(safeLimit));
    }

    @GetMapping("/manual-review/list")
    @Operation(summary = "查询候选池人工复核台账", description = "按用户、评分日和标的类型读取候选复核状态；表未升级时返回降级信息。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<CandidateManualReviewListVO> manualReviewList(
            @RequestParam String securityType,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate quoteDate) {
        return ResponseDTO.ok(manualReviewService.list(AdminRequestUtil.getRequestUserId(), securityType, quoteDate));
    }

    @PostMapping("/manual-review/save")
    @Operation(summary = "保存候选池人工复核台账", description = "只保存人工研究状态，不改变正式推荐分、候选排序、买入门禁或策略启用。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<CandidateManualReviewVO> manualReviewSave(
            @RequestBody @Valid CandidateManualReviewSaveForm form) {
        return manualReviewService.save(AdminRequestUtil.getRequestUserId(), form);
    }
}
