package net.lab1024.sa.admin.module.business.quant.analysis.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexQuoteVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexTrendVO;
import net.lab1024.sa.admin.module.business.quant.analysis.service.QuantAnalysisService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import java.util.List;

@RestController
@RequestMapping("/quant/analysis/index")
@Tag(name = "量化系统-主要指数行情")
public class QuantIndexController {

    @Resource
    private QuantAnalysisService analysisService;

    @GetMapping("/quotes")
    @Operation(summary = "查询主要A股指数实时快照", description = "返回上证、深证、创业板、科创板等主要指数的当前点位、涨跌幅和成交信息。")
    @SaCheckPermission("quant:analysis:query")
    public ResponseDTO<List<IndexQuoteVO>> quotes() {
        return analysisService.getIndexQuotes();
    }

    @GetMapping("/trend")
    @Operation(summary = "查询指数分时、5日或K线走势", description = "period支持intraday、5d及日K周期，返回对应时间轴与价格走势。")
    @SaCheckPermission("quant:analysis:query")
    public ResponseDTO<IndexTrendVO> trend(@RequestParam String code,
                                           @RequestParam(required = false, defaultValue = "intraday") String period) {
        return analysisService.getIndexTrend(code, period);
    }
}
