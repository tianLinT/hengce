package net.lab1024.sa.admin.module.business.quant.signal.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.signal.domain.form.SignalQueryForm;
import net.lab1024.sa.admin.module.business.quant.signal.domain.vo.SignalVO;
import net.lab1024.sa.admin.module.business.quant.signal.service.QuantSignalService;
import net.lab1024.sa.base.common.domain.PageResult;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;

@RestController
@RequestMapping("/quant/signal")
@Tag(name = "量化系统-信号")
public class QuantSignalController {
    @Resource private QuantSignalService signalService;

    @PostMapping("/query")
    @Operation(summary = "分页查询量化信号", description = "按标的、策略、信号类型和日期筛选历史研究信号。")
    @SaCheckPermission("quant:signal:query")
    public ResponseDTO<PageResult<SignalVO>> query(@RequestBody @Valid SignalQueryForm form) {
        return signalService.query(form);
    }
}
