package net.lab1024.sa.admin.module.business.quant.decision.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantStrategyVersionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.QuantFactorConfigForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.StrategyVersionSaveForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.StrategyPaperValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.StrategyVersionDemotionForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantFactorRecommendationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantFactorRecommendationRunVO;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantFactorConfigService;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantFactorRecommendationService;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantStrategyVersionService;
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
@RequestMapping("/quant/factor-config")
public class QuantFactorConfigController {
    @Resource private QuantFactorConfigService quantFactorConfigService;
    @Resource private QuantStrategyVersionService quantStrategyVersionService;
    @Resource private QuantFactorRecommendationService quantFactorRecommendationService;

    @GetMapping
    @SaCheckPermission("quant:factor:query")
    public ResponseDTO<QuantFactorConfigEntity> get() { return ResponseDTO.ok(quantFactorConfigService.getConfig()); }

    @PostMapping
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<QuantFactorConfigEntity> update(@Valid @RequestBody QuantFactorConfigForm form) {
        return ResponseDTO.userErrorParam("因子参数不允许直接覆盖当前启用配置，请保存为策略版本并依次完成滚动验证、同版本前向审核和模拟验证登记");
    }

    @GetMapping("/recommendations")
    @SaCheckPermission("quant:factor:query")
    public ResponseDTO<QuantFactorRecommendationResultVO> recommendations() { return ResponseDTO.ok(quantFactorRecommendationService.recommend()); }

    @GetMapping("/recommendation-runs")
    @SaCheckPermission("quant:factor:query")
    public ResponseDTO<List<QuantFactorRecommendationRunVO>> recommendationRuns(@RequestParam(defaultValue = "8") Integer limit) {
        return ResponseDTO.ok(quantFactorRecommendationService.listRecent(limit == null ? 8 : limit));
    }

    @GetMapping("/version/list")
    @SaCheckPermission("quant:factor:query")
    public ResponseDTO<List<QuantStrategyVersionEntity>> listVersions() {
        return ResponseDTO.ok(quantStrategyVersionService.list(AdminRequestUtil.getRequestUserId()));
    }

    @PostMapping("/version/save")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<QuantStrategyVersionEntity> saveVersion(@Valid @RequestBody StrategyVersionSaveForm form) { return quantStrategyVersionService.save(form); }

    @GetMapping("/version/copy/{versionId}")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<QuantStrategyVersionEntity> copyVersion(@PathVariable Long versionId) { return quantStrategyVersionService.copy(versionId); }

    @GetMapping("/version/activate/{versionId}")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<String> activateVersion(@PathVariable Long versionId) {
        return quantStrategyVersionService.activate(AdminRequestUtil.getRequestUserId(), versionId);
    }

    @PostMapping("/version/paper-validation/{versionId}")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<String> markPaperValidated(@PathVariable Long versionId,
                                                   @Valid @RequestBody StrategyPaperValidationForm form) {
        return quantStrategyVersionService.markPaperValidated(
                AdminRequestUtil.getRequestUserId(), versionId, form.getReviewComment());
    }

    @PostMapping("/version/demote/{versionId}")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<String> demoteVersion(@PathVariable Long versionId,
                                              @Valid @RequestBody StrategyVersionDemotionForm form) {
        return quantStrategyVersionService.demote(AdminRequestUtil.getRequestUserId(), versionId,
                form.getFallbackVersionId(), form.getReason());
    }

    @GetMapping("/version/delete/{versionId}")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<String> deleteVersion(@PathVariable Long versionId) { return quantStrategyVersionService.delete(versionId); }
}
