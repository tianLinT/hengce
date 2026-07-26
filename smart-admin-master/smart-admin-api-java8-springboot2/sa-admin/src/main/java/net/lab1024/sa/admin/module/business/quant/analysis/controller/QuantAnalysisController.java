package net.lab1024.sa.admin.module.business.quant.analysis.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.form.MarketAnalysisQueryForm;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.MarketAnalysisVO;
import net.lab1024.sa.admin.module.business.quant.analysis.service.QuantAnalysisService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;

@RestController
@RequestMapping("/quant/analysis")
@Tag(name = "量化系统-行情分析与大事件")
public class QuantAnalysisController {

    @Resource
    private QuantAnalysisService analysisService;

    @PostMapping("/overview")
    @Operation(summary = "查询行情分析与大事件", description = "按日期、行业主题和板块范围聚合行业/概念热度、代表标的及财经新闻；历史日期使用对应交易日快照。")
    @SaCheckPermission("quant:analysis:query")
    public ResponseDTO<MarketAnalysisVO> overview(@RequestBody @Valid MarketAnalysisQueryForm form) {
        return analysisService.analyze(form);
    }
}
