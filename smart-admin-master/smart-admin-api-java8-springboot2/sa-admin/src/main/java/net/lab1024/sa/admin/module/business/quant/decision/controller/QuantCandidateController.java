package net.lab1024.sa.admin.module.business.quant.decision.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.CandidateQueryForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidatePoolVO;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantCandidateService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;

@RestController
@RequestMapping("/quant/decision/candidates")
@Tag(name = "量化系统-量化候选池")
public class QuantCandidateController {

    @Resource
    private QuantCandidateService quantCandidateService;

    @PostMapping("/scan")
    @Operation(summary = "扫描量化候选池", description = "扫描本地已有的前复权日K，按技术评分、流动性和板块资金共振筛选A股或ETF。")
    @SaCheckPermission("quant:decision:analyze")
    public ResponseDTO<CandidatePoolVO> scan(@RequestBody @Valid CandidateQueryForm form) {
        return quantCandidateService.scan(form);
    }
}
