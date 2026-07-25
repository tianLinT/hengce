package net.lab1024.sa.admin.module.business.quant.decision.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.QuantFactorConfigForm;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantFactorConfigService;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantStrategyVersionService;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantStrategyVersionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.StrategyVersionSaveForm;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.web.bind.annotation.*;
import javax.annotation.Resource;
import javax.validation.Valid;
import java.util.List;

@RestController
@RequestMapping("/quant/factor-config")
public class QuantFactorConfigController {
    @Resource private QuantFactorConfigService quantFactorConfigService;
    @Resource private QuantStrategyVersionService quantStrategyVersionService;

    @GetMapping
    @SaCheckPermission("quant:factor:query")
    public ResponseDTO<QuantFactorConfigEntity> get() { return ResponseDTO.ok(quantFactorConfigService.getConfig()); }

    @PostMapping
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<QuantFactorConfigEntity> update(@Valid @RequestBody QuantFactorConfigForm form) {
        return quantFactorConfigService.update(form);
    }

    @GetMapping("/version/list")
    @SaCheckPermission("quant:factor:query")
    public ResponseDTO<List<QuantStrategyVersionEntity>> listVersions() { return ResponseDTO.ok(quantStrategyVersionService.list()); }

    @PostMapping("/version/save")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<QuantStrategyVersionEntity> saveVersion(@Valid @RequestBody StrategyVersionSaveForm form) { return quantStrategyVersionService.save(form); }

    @GetMapping("/version/copy/{versionId}")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<QuantStrategyVersionEntity> copyVersion(@PathVariable Long versionId) { return quantStrategyVersionService.copy(versionId); }

    @GetMapping("/version/activate/{versionId}")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<String> activateVersion(@PathVariable Long versionId) { return quantStrategyVersionService.activate(versionId); }

    @GetMapping("/version/delete/{versionId}")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<String> deleteVersion(@PathVariable Long versionId) { return quantStrategyVersionService.delete(versionId); }
}
