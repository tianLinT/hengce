package net.lab1024.sa.admin.module.business.quant.validation.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.validation.domain.form.LiveTradeSaveForm;
import net.lab1024.sa.admin.module.business.quant.validation.domain.form.LiveTradeVoidForm;
import net.lab1024.sa.admin.module.business.quant.validation.domain.form.LiveValidationAccountSaveForm;
import net.lab1024.sa.admin.module.business.quant.validation.domain.vo.LiveTradeImportResultVO;
import net.lab1024.sa.admin.module.business.quant.validation.domain.vo.LiveValidationOverviewVO;
import net.lab1024.sa.admin.module.business.quant.validation.service.QuantLiveValidationService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import javax.annotation.Resource;
import javax.validation.Valid;

@RestController
@RequestMapping("/quant/live-validation")
@Tag(name = "量化系统-小资金人工验证")
public class QuantLiveValidationController {

    @Resource private QuantLiveValidationService validationService;

    @GetMapping("/overview")
    @Operation(summary = "查询真实成交、模拟对照和每周偏差")
    @SaCheckPermission("quant:live-validation:query")
    public ResponseDTO<LiveValidationOverviewVO> overview() {
        return validationService.overview();
    }

    @PostMapping("/account/save")
    @Operation(summary = "创建或维护小资金验证账户")
    @SaCheckPermission("quant:live-validation:update")
    public ResponseDTO<LiveValidationOverviewVO> saveAccount(@RequestBody @Valid LiveValidationAccountSaveForm form) {
        return validationService.saveAccount(form);
    }

    @PostMapping("/trade/save")
    @Operation(summary = "手工录入一笔真实成交")
    @SaCheckPermission("quant:live-validation:import")
    public ResponseDTO<LiveValidationOverviewVO> saveTrade(@RequestBody @Valid LiveTradeSaveForm form) {
        return validationService.saveTrade(form);
    }

    @PostMapping("/trade/void")
    @Operation(summary = "作废错误的真实成交并保留审计")
    @SaCheckPermission("quant:live-validation:update")
    public ResponseDTO<String> voidTrade(@RequestBody @Valid LiveTradeVoidForm form) {
        return validationService.voidTrade(form);
    }

    @PostMapping("/trade/import")
    @Operation(summary = "按模板批量导入真实成交CSV")
    @SaCheckPermission("quant:live-validation:import")
    public ResponseDTO<LiveTradeImportResultVO> importTrades(@RequestParam Long validationAccountId,
                                                              @RequestParam MultipartFile file) {
        return validationService.importCsv(validationAccountId, file);
    }

    @GetMapping("/trade/template")
    @Operation(summary = "下载真实成交CSV模板")
    @SaCheckPermission("quant:live-validation:query")
    public ResponseEntity<byte[]> template() {
        return csv("quant-live-trade-template.csv", validationService.csvTemplate());
    }

    @GetMapping("/export")
    @Operation(summary = "导出真实成交对账结果")
    @SaCheckPermission("quant:live-validation:query")
    public ResponseEntity<byte[]> export() {
        return csv("quant-live-validation.csv", validationService.exportCsv());
    }

    private ResponseEntity<byte[]> csv(String fileName, byte[] content) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + fileName).body(content);
    }
}
