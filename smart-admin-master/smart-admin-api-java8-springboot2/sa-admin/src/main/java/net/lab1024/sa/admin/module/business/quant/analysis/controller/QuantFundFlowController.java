package net.lab1024.sa.admin.module.business.quant.analysis.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.FundFlowOverviewVO;
import net.lab1024.sa.admin.module.business.quant.analysis.service.QuantFundFlowService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;

@RestController
@RequestMapping("/quant/analysis/fund-flow")
@Tag(name = "量化系统-主力资金流向")
public class QuantFundFlowController {

    @Resource
    private QuantFundFlowService quantFundFlowService;

    @GetMapping("/overview")
    @Operation(summary = "查询板块主力资金流向", description = "返回行业或概念板块的主力净流入、净流出及超大单、大单、中单、小单拆分。")
    @SaCheckPermission("quant:analysis:query")
    public ResponseDTO<FundFlowOverviewVO> overview(@RequestParam(defaultValue = "ALL") String sectorType,
                                                     @RequestParam(defaultValue = "10") int limit) {
        return quantFundFlowService.overview(sectorType, limit);
    }
}
