package net.lab1024.sa.admin.module.business.quant.strategy.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.strategy.domain.form.StrategyExecuteForm;
import net.lab1024.sa.admin.module.business.quant.strategy.domain.form.StrategyQueryForm;
import net.lab1024.sa.admin.module.business.quant.strategy.domain.form.StrategySaveForm;
import net.lab1024.sa.admin.module.business.quant.strategy.domain.vo.StrategyVO;
import net.lab1024.sa.admin.module.business.quant.strategy.service.QuantStrategyService;
import net.lab1024.sa.base.common.domain.PageResult;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;

@RestController
@RequestMapping("/quant/strategy")
@Tag(name = "量化系统-策略")
public class QuantStrategyController {
    @Resource private QuantStrategyService strategyService;

    @PostMapping("/query")
    @Operation(summary = "分页查询自定义策略", description = "只返回当前用户拥有且未删除的策略。")
    @SaCheckPermission("quant:strategy:query")
    public ResponseDTO<PageResult<StrategyVO>> query(@RequestBody @Valid StrategyQueryForm form) {
        return strategyService.query(form);
    }

    @PostMapping("/save")
    @Operation(summary = "新增或修改策略", description = "校验并保存结构化策略规则及其自选分组或证券绑定范围。")
    @SaCheckPermission("quant:strategy:update")
    public ResponseDTO<String> save(@RequestBody @Valid StrategySaveForm form) {
        return strategyService.save(form);
    }

    @GetMapping("/delete/{strategyId}")
    @Operation(summary = "删除策略", description = "软删除当前用户拥有的策略，并删除对应的范围绑定。")
    @SaCheckPermission("quant:strategy:update")
    public ResponseDTO<String> delete(@PathVariable Long strategyId) {
        return strategyService.delete(strategyId);
    }

    @PostMapping("/execute")
    @Operation(summary = "执行策略并生成信号", description = "对策略绑定范围内的标的计算规则并保存研究信号，不向券商发送交易委托。")
    @SaCheckPermission("quant:strategy:execute")
    public ResponseDTO<String> execute(@RequestBody @Valid StrategyExecuteForm form) {
        return strategyService.execute(form);
    }
}
