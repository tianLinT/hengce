package net.lab1024.sa.admin.module.business.quant.market.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternStrategyVersionEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternBacktestForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternStrategyRollbackForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternStrategyVersionSaveForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantPatternBacktestService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantPatternStrategyVersionService;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;
import java.util.List;

/** K线形态参数草稿、验证、发布及回滚接口。 */
@RestController
@RequestMapping("/quant/security/pattern/config")
@Tag(name = "量化系统-K线形态参数版本")
public class QuantPatternStrategyController {

    @Resource private QuantPatternStrategyVersionService versionService;
    @Resource private QuantPatternBacktestService backtestService;

    @GetMapping("/active")
    @Operation(summary = "查询当前生效形态参数", description = "普通用户只读取当前发布版本；尚无发布版本时返回只读默认配置。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantPatternStrategyVersionEntity> active() {
        return ResponseDTO.ok(versionService.activeView());
    }

    @GetMapping("/version/list")
    @Operation(summary = "查询形态参数版本", description = "仅管理员或策略研究人员可查看草稿和历史版本。")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<List<QuantPatternStrategyVersionEntity>> list() {
        return ResponseDTO.ok(versionService.list());
    }

    @PostMapping("/version/save")
    @Operation(summary = "保存形态参数草稿", description = "草稿每次修改都会清除旧回测证据。")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<QuantPatternStrategyVersionEntity> save(
            @RequestBody @Valid QuantPatternStrategyVersionSaveForm form) {
        return versionService.saveDraft(form, currentEmployeeId());
    }

    @PostMapping("/version/{versionId}/copy")
    @Operation(summary = "复制形态参数版本为草稿")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<QuantPatternStrategyVersionEntity> copy(
            @PathVariable Long versionId) {
        return versionService.copyDraft(versionId, currentEmployeeId());
    }

    @PostMapping("/version/{versionId}/backtest")
    @Operation(summary = "使用草稿执行严格时点回测", description = "回测结果自动关联草稿；只有样本外门槛通过后才允许发布。")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<QuantPatternBacktestResultVO> backtest(
            @PathVariable Long versionId,
            @RequestBody @Valid QuantPatternBacktestForm form) {
        return backtestService.runVersion(form, versionId);
    }

    @PostMapping("/version/{versionId}/publish")
    @Operation(summary = "发布已验证形态参数草稿")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<QuantPatternStrategyVersionEntity> publish(
            @PathVariable Long versionId) {
        return versionService.publish(versionId, currentEmployeeId());
    }

    @PostMapping("/version/{versionId}/rollback")
    @Operation(summary = "回滚到已验证历史形态参数", description = "复制历史快照为新的发布版本，不改写旧记录。")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<QuantPatternStrategyVersionEntity> rollback(
            @PathVariable Long versionId,
            @RequestBody @Valid QuantPatternStrategyRollbackForm form) {
        return versionService.rollback(versionId, form, currentEmployeeId());
    }

    @PostMapping("/version/{versionId}/delete")
    @Operation(summary = "删除未发布形态参数草稿")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<String> delete(@PathVariable Long versionId) {
        return versionService.deleteDraft(versionId);
    }

    private Long currentEmployeeId() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) throw new BusinessException("无法获取当前登录用户");
        return employeeId;
    }
}