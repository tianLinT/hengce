package net.lab1024.sa.admin.module.business.quant.decision.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PaperAccountIdForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PaperAccountSaveForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PaperCashAdjustmentForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PaperOperationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PaperTradingOverviewVO;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantPaperTradingService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;

@RestController
@RequestMapping("/quant/decision/paper")
@Tag(name = "量化系统-模拟盘")
public class QuantPaperTradingController {

    @Resource private QuantPaperTradingService paperTradingService;

    @GetMapping("/overview")
    @Operation(summary = "查询模拟账户、持仓、计划、成交、流水和净值")
    @SaCheckPermission("quant:decision:query")
    public ResponseDTO<PaperTradingOverviewVO> overview() { return paperTradingService.overview(); }

    @PostMapping("/account/save")
    @Operation(summary = "创建或保存尚未交易的模拟账户")
    @SaCheckPermission("quant:decision:update")
    public ResponseDTO<PaperTradingOverviewVO> saveAccount(@RequestBody @Valid PaperAccountSaveForm form) {
        return paperTradingService.saveAccount(form);
    }

    @PostMapping("/plan/generate")
    @Operation(summary = "根据最新收盘数据生成次日模拟计划")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<PaperOperationResultVO> generatePlans(@RequestBody @Valid PaperAccountIdForm form) {
        return paperTradingService.generatePlans(form);
    }

    @PostMapping("/match")
    @Operation(summary = "使用计划信号日之后的日K执行模拟撮合")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<PaperOperationResultVO> match(@RequestBody @Valid PaperAccountIdForm form) {
        return paperTradingService.match(form);
    }

    @GetMapping("/plan/cancel/{planId}")
    @Operation(summary = "取消尚未执行的模拟计划")
    @SaCheckPermission("quant:decision:update")
    public ResponseDTO<String> cancelPlan(@PathVariable Long planId) { return paperTradingService.cancelPlan(planId); }

    @PostMapping("/cash-adjustment")
    @Operation(summary = "记录模拟分红或补充资金流水")
    @SaCheckPermission("quant:decision:update")
    public ResponseDTO<String> cashAdjustment(@RequestBody @Valid PaperCashAdjustmentForm form) {
        return paperTradingService.addCashAdjustment(form);
    }

    @GetMapping("/ledger/reverse/{ledgerId}")
    @Operation(summary = "通过新增冲正流水撤销手工分红或补充流水")
    @SaCheckPermission("quant:decision:update")
    public ResponseDTO<String> reverseLedger(@PathVariable Long ledgerId) { return paperTradingService.reverseLedger(ledgerId); }

    @GetMapping("/export")
    @Operation(summary = "导出模拟成交与资金流水CSV")
    @SaCheckPermission("quant:decision:query")
    public ResponseEntity<byte[]> export() {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=quant-paper-trading.csv")
                .body(paperTradingService.exportCsv());
    }
}
