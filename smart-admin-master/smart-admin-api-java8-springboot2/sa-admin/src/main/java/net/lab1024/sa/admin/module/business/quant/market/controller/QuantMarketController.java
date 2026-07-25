package net.lab1024.sa.admin.module.business.quant.market.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.KlineQueryForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.SecurityQueryForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.KlineVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.KlineBatchSyncStatusVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.SecurityVO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketService;
import net.lab1024.sa.admin.module.business.quant.market.job.QuantDailyKlineSyncJob;
import net.lab1024.sa.base.common.domain.PageResult;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;
import java.util.List;

@RestController
@RequestMapping("/quant/security")
@Tag(name = "量化系统-标的与行情")
public class QuantMarketController {

    @Resource
    private QuantMarketService marketService;
    @Resource
    private QuantDailyKlineSyncJob quantDailyKlineSyncJob;

    @PostMapping("/query")
    @Operation(summary = "分页查询标的", description = "按代码、名称、证券类型和市场查询本地A股及ETF主数据。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<PageResult<SecurityVO>> query(@RequestBody @Valid SecurityQueryForm form) {
        return marketService.query(form);
    }

    @GetMapping("/sync")
    @Operation(summary = "从TickFlow同步A股与ETF标的", description = "从配置的股票和ETF证券池拉取标的资料，并按symbol幂等更新本地数据库。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> sync() {
        return marketService.syncSecurities();
    }

    @PostMapping("/syncKlines")
    @Operation(summary = "同步指定标的日K", description = "从TickFlow拉取指定标的、复权方式和条数的日K，并按交易日幂等保存。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> syncKlines(@RequestBody @Valid KlineQueryForm form) {
        return marketService.syncDailyKlines(form);
    }

    @GetMapping("/syncKlines/batch/start")
    @Operation(summary = "启动全部标的日K同步", description = "后台同步全部上市A股和ETF最近5根前复权日K。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> startBatchKlineSync() {
        if (!quantDailyKlineSyncJob.startAsync(5)) {
            return ResponseDTO.userErrorParam("日K批量同步正在执行中，请勿重复启动");
        }
        return ResponseDTO.okMsg("已启动全部标的日K后台同步");
    }

    @GetMapping("/syncKlines/batch/start/full")
    @Operation(summary = "启动全部标的完整日K同步", description = "后台同步全部上市A股和ETF最近500根前复权日K，用于首次初始化和历史回测。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> startFullBatchKlineSync() {
        if (!quantDailyKlineSyncJob.startAsync(500)) {
            return ResponseDTO.userErrorParam("日K批量同步正在执行中，请等待当前任务完成");
        }
        return ResponseDTO.okMsg("已启动全部标的完整日K后台同步");
    }

    @GetMapping("/syncKlines/batch/status")
    @Operation(summary = "查询全部标的日K同步进度")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<KlineBatchSyncStatusVO> batchKlineSyncStatus() {
        return ResponseDTO.ok(quantDailyKlineSyncJob.getStatus());
    }

    @PostMapping("/klines")
    @Operation(summary = "查询日K及均线", description = "查询本地日K并计算MA5、MA10、MA20、MA26和MA60；需要时可先同步远端数据。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<List<KlineVO>> klines(@RequestBody @Valid KlineQueryForm form) {
        return marketService.getKlines(form);
    }
}
