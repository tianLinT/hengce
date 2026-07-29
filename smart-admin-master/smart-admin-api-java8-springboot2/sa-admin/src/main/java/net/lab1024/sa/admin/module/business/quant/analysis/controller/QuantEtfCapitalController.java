package net.lab1024.sa.admin.module.business.quant.analysis.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.EtfCapitalDetailVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.EtfCapitalOverviewVO;
import net.lab1024.sa.admin.module.business.quant.analysis.service.QuantEtfCapitalService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;

/** ETF 申赎资金和汇金、证金持仓观察接口。 */
@RestController
@RequestMapping("/quant/analysis/etf-capital")
@Tag(name = "量化系统-ETF资金与国家队持仓")
public class QuantEtfCapitalController {

    @Resource
    private QuantEtfCapitalService quantEtfCapitalService;

    @GetMapping("/overview")
    @Operation(summary = "查询ETF资金分组概览", description = "按ETF分组返回最近1日、5日、20日估算净申赎、历史分位和最新机构披露。")
    @SaCheckPermission("quant:analysis:query")
    public ResponseDTO<EtfCapitalOverviewVO> overview(@RequestParam(required = false) String group) {
        return ResponseDTO.ok(quantEtfCapitalService.overview(group));
    }

    @GetMapping("/detail")
    @Operation(summary = "查询单只ETF资金详情", description = "返回日度价格、份额、估算净申赎和汇金证金关联主体定期报告持仓。")
    @SaCheckPermission("quant:analysis:query")
    public ResponseDTO<EtfCapitalDetailVO> detail(@RequestParam String code,
                                                   @RequestParam(defaultValue = "180") int days) {
        return ResponseDTO.ok(quantEtfCapitalService.detail(code, days));
    }
}
