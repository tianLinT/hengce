package net.lab1024.sa.admin.module.business.quant.market.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.KlineQueryForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantKlineDrawingQueryForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantKlineDrawingSaveForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternAnalysisForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternBacktestForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternManualReviewSaveForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.SecurityQueryForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantKlineSyncDetailEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantKlineSyncTaskEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecuritySyncDetailEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecuritySyncTaskEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.KlineVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantKlineDrawingVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternForwardValidationSummaryVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternManualReviewBackfillVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternManualReviewSummaryVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternManualReviewVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternSamplePreviewVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternSampleTaskStatusVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeMarketSnapshotVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.KlineBatchSyncStatusVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.SecurityVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.SecurityCoverageVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.ZhituBatchRefreshStatusVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.ZhituStockDataVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantIndustryBackfillStatusVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantSecurityStatusHistoryCoverageVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantSecurityStatusBackfillStatusVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantSecurityEnrichmentStatusVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantFinancialCoverageBackfillStatusVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantFinancialDisclosureSyncResultVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantConceptSyncStatusVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantMarketCapBackfillStatusVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantMarketCapCoverageVO;
import net.lab1024.sa.admin.module.business.quant.market.constant.QuantKlineSyncConstants;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantKlineDrawingService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantPatternAnalysisService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantPatternBacktestService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantPatternManualReviewService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantPatternStratifiedSampleService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantRealtimeMarketService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantSecurityMasterDataService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantSecuritySyncService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantSecurityEnrichmentService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantIndustrySyncService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantIndustryHistoryBackfillService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantFinancialCoverageBackfillService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantFinancialDisclosureSyncService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantSecurityStatusHistoryService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantSecurityStatusHistoryBackfillService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantSecurityConceptSyncService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketCapSnapshotService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantZhituBatchRefreshService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantZhituDataService;
import net.lab1024.sa.admin.module.business.quant.market.job.QuantDailyKlineSyncJob;
import net.lab1024.sa.base.common.domain.PageResult;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.format.annotation.DateTimeFormat;

import javax.annotation.Resource;
import javax.validation.Valid;
import java.util.List;
import java.time.LocalDate;

@RestController
@RequestMapping("/quant/security")
@Tag(name = "量化系统-标的与行情")
public class QuantMarketController {

    @Resource
    private QuantMarketService marketService;
    @Resource
    private QuantFinancialDisclosureSyncService quantFinancialDisclosureSyncService;
    @Resource
    private QuantKlineDrawingService klineDrawingService;
    @Resource
    private QuantPatternAnalysisService patternAnalysisService;
    @Resource
    private QuantPatternBacktestService patternBacktestService;
    @Resource
    private QuantPatternManualReviewService patternManualReviewService;
    @Resource
    private QuantPatternStratifiedSampleService patternStratifiedSampleService;
    @Resource
    private QuantRealtimeMarketService quantRealtimeMarketService;
    @Resource
    private QuantDailyKlineSyncJob quantDailyKlineSyncJob;
    @Resource
    private QuantDataQualityService quantDataQualityService;
    @Resource
    private QuantZhituDataService quantZhituDataService;
    @Resource
    private QuantZhituBatchRefreshService quantZhituBatchRefreshService;
    @Resource
    private QuantSecurityMasterDataService quantSecurityMasterDataService;
    @Resource
    private QuantSecuritySyncService quantSecuritySyncService;
    @Resource
    private QuantIndustrySyncService quantIndustrySyncService;
    @Resource
    private QuantIndustryHistoryBackfillService quantIndustryHistoryBackfillService;
    @Resource
    private QuantSecurityEnrichmentService quantSecurityEnrichmentService;
    @Resource
    private QuantFinancialCoverageBackfillService quantFinancialCoverageBackfillService;
    @Resource
    private QuantSecurityStatusHistoryService securityStatusHistoryService;
    @Resource
    private QuantSecurityStatusHistoryBackfillService securityStatusHistoryBackfillService;
    @Resource
    private QuantSecurityConceptSyncService securityConceptSyncService;
    @Resource
    private QuantMarketCapSnapshotService marketCapSnapshotService;

    @PostMapping("/query")
    @Operation(summary = "分页查询标的", description = "按代码、名称、证券类型和市场查询本地A股、ETF、可转债及指数主数据。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<PageResult<SecurityVO>> query(@RequestBody @Valid SecurityQueryForm form) {
        return marketService.query(form);
    }


    @GetMapping("/coverage")
    @Operation(summary = "查询标的主数据覆盖率", description = "按标的类型统计基础主数据、可转债补充字段和最近同步时间。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<SecurityCoverageVO> coverage() {
        return marketService.coverage();
    }

    @PostMapping("/masterData/market-cap/history/sync/{securityId}")
    @Operation(summary = "同步单只股票评分日市值历史",
            description = "手动读取未复权日K和股本生效历史并保存；不会使用当前股本倒填历史，也不会由日K任务自动触发。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<Integer> syncMarketCapHistory(
            @PathVariable Long securityId,
              @RequestParam(defaultValue = "2000") Integer count,
            @RequestParam(defaultValue = "false") boolean forceRefresh) {
        return ResponseDTO.ok(marketCapSnapshotService.syncSecurity(securityId, count, forceRefresh));
    }

    @PostMapping("/masterData/market-cap/history/backfill/start")
    @Operation(summary = "启动全市场评分日市值回填",
              description = "只处理近七年存在本地日K的历史验证股票；三路抓取、单路分批写库，不会随日K同步或应用启动自动执行。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> startMarketCapBackfill(
              @RequestParam(defaultValue = "2000") Integer count) {
        if (!marketCapSnapshotService.startAsync(count)) {
            return ResponseDTO.userErrorParam("评分日市值回填正在执行，请勿重复启动");
        }
        return ResponseDTO.okMsg(marketCapSnapshotService.getStatus().getMessage());
    }

    @PostMapping("/masterData/market-cap/history/backfill/pause")
    @Operation(summary = "暂停评分日市值回填")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> pauseMarketCapBackfill() {
        if (!marketCapSnapshotService.pause()) {
            return ResponseDTO.userErrorParam("当前没有运行中的评分日市值回填任务");
        }
          return ResponseDTO.okMsg("暂停请求已提交，将在当前并发批次完成后暂停");
    }

    @PostMapping("/masterData/market-cap/history/backfill/resume")
    @Operation(summary = "继续评分日市值回填")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> resumeMarketCapBackfill() {
        if (!marketCapSnapshotService.resumeAsync()) {
            return ResponseDTO.userErrorParam("当前没有可继续的评分日市值回填任务");
        }
        return ResponseDTO.okMsg("评分日市值回填已继续");
    }

    @PostMapping("/masterData/market-cap/history/backfill/retry")
    @Operation(summary = "重试评分日市值回填失败标的")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> retryMarketCapBackfill() {
        if (!marketCapSnapshotService.retryFailedAsync()) {
            return ResponseDTO.userErrorParam("当前没有可重试的评分日市值失败标的");
        }
        return ResponseDTO.okMsg("评分日市值失败重试已启动");
    }

    @GetMapping("/masterData/market-cap/history/backfill/status")
    @Operation(summary = "查询评分日市值回填状态")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantMarketCapBackfillStatusVO> marketCapBackfillStatus() {
        return ResponseDTO.ok(marketCapSnapshotService.getStatus());
    }

    @GetMapping("/masterData/market-cap/history/coverage")
    @Operation(summary = "查询评分日市值真实覆盖率")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantMarketCapCoverageVO> marketCapCoverage(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate,
            @RequestParam(defaultValue = "false") boolean refresh) {
        return ResponseDTO.ok(marketCapSnapshotService.coverageStatus(startDate, endDate, refresh));
    }
    @GetMapping("/sync")
    @Operation(summary = "增量同步A股、ETF、可转债与指数标的", description = "AKShare优先、TickFlow降级拉取A股/ETF/可转债/指数资料；只写入新增或变更标的，并保留任务与失败明细。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> sync() {
        return quantSecuritySyncService.startIncrementalAsync();
    }

    @GetMapping("/sync/tasks")
    @Operation(summary = "查询标的主数据同步任务", description = "查看A股/ETF/可转债/指数主数据同步任务列表。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<List<QuantSecuritySyncTaskEntity>> securitySyncTasks(@RequestParam(defaultValue = "20") int limit) {
        return ResponseDTO.ok(quantSecuritySyncService.listTasks(limit));
    }

    @PostMapping("/masterData/concept/sync/start")
    @Operation(summary = "同步概念板块成分", description = "后台按概念板块拉取东方财富成分快照，单个概念失败不会阻断其他概念，并完成标的概念摘要聚合。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> startConceptSync() {
        if (!securityConceptSyncService.startAsync()) {
            return ResponseDTO.userErrorParam("概念板块成分同步任务正在执行，请勿重复启动");
        }
        return ResponseDTO.okMsg("概念板块成分同步已在后台启动");
    }

    @PostMapping("/masterData/concept/sync/pause")
    @Operation(summary = "暂停概念板块成分同步")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> pauseConceptSync() {
        return securityConceptSyncService.pause() ? ResponseDTO.okMsg("暂停请求已提交，将在当前概念完成后暂停")
                : ResponseDTO.userErrorParam("当前没有正在执行的概念成分同步任务");
    }

    @PostMapping("/masterData/concept/sync/resume")
    @Operation(summary = "继续概念板块成分同步")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> resumeConceptSync() {
        return securityConceptSyncService.resumeAsync() ? ResponseDTO.okMsg("概念板块成分同步已继续")
                : ResponseDTO.userErrorParam("当前没有可继续的概念成分同步任务");
    }

    @PostMapping("/masterData/concept/sync/retry")
    @Operation(summary = "重试失败概念板块")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> retryConceptSync() {
        return securityConceptSyncService.retryFailedAsync() ? ResponseDTO.okMsg("失败概念板块重试已启动")
                : ResponseDTO.userErrorParam("当前没有可重试的失败概念板块");
    }

    @GetMapping("/masterData/concept/sync/status")
    @Operation(summary = "查询概念板块成分同步状态")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantConceptSyncStatusVO> conceptSyncStatus() {
        return ResponseDTO.ok(securityConceptSyncService.getStatus());
    }

    @GetMapping("/sync/tasks/{taskId}/details")
    @Operation(summary = "查询标的主数据同步明细", description = "查看单次主数据同步中每个标的的新增、更新、跳过或失败原因。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<List<QuantSecuritySyncDetailEntity>> securitySyncTaskDetails(@PathVariable Long taskId) {
        return ResponseDTO.ok(quantSecuritySyncService.listDetails(taskId));
    }

    @PostMapping("/masterData/refresh")
    @Operation(summary = "补齐标的行业/风格主数据", description = "从已有财务指标回填行业，并按证券类型/代码段补齐风格标签；不覆盖人工维护行业。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> refreshMasterData() {
        return ResponseDTO.okMsg(quantSecurityMasterDataService.refreshIndustryStyleFromExistingData());
    }

    @PostMapping("/masterData/industry/sync")
    @Operation(summary = "启动股票行业快照同步", description = "后台执行BaoStock优先、东方财富与新浪降级的当前行业同步；新浪只补充缺失行业，不覆盖已有有效分类。质量门槛达标后才更新当前行业并记录有效期历史。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> syncIndustry() {
        if (!quantIndustrySyncService.startCurrentSyncAsync()) {
            return ResponseDTO.userErrorParam("当前行业同步任务正在执行，请勿重复启动");
        }
        return ResponseDTO.okMsg("当前行业同步任务已在后台启动");
    }

    @GetMapping("/masterData/industry/sync/status")
    @Operation(summary = "查询当前行业同步状态")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantIndustrySyncService.CurrentSyncStatus> industrySyncStatus() {
        return ResponseDTO.ok(quantIndustrySyncService.getCurrentSyncStatus());
    }

    @PostMapping("/masterData/enrichment/start")
    @Operation(summary = "启动官方标的资料补全", description = "后台分批读取巨潮资讯公司概况和统一行业历史，补齐上市日期、当前行业和行业有效期。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> startSecurityEnrichment() {
        if (!quantSecurityEnrichmentService.startIncompleteAsync()) {
            return ResponseDTO.userErrorParam("官方资料补全任务正在执行，请勿重复启动");
        }
        return ResponseDTO.okMsg(quantSecurityEnrichmentService.getStatus().getMessage());
    }

    @PostMapping("/masterData/enrichment/pause")
    @Operation(summary = "暂停官方标的资料补全")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> pauseSecurityEnrichment() {
        if (!quantSecurityEnrichmentService.pause()) {
            return ResponseDTO.userErrorParam("当前没有可暂停的官方资料补全任务");
        }
        return ResponseDTO.okMsg("暂停请求已提交，将在当前标的完成后暂停");
    }

    @PostMapping("/masterData/enrichment/resume")
    @Operation(summary = "继续官方标的资料补全")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> resumeSecurityEnrichment() {
        if (!quantSecurityEnrichmentService.resumeAsync()) {
            return ResponseDTO.userErrorParam("当前没有可继续的官方资料补全任务");
        }
        return ResponseDTO.okMsg("官方资料补全任务已继续");
    }

    @PostMapping("/masterData/enrichment/retry")
    @Operation(summary = "重试官方资料补全失败标的")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> retrySecurityEnrichment() {
        if (!quantSecurityEnrichmentService.retryFailedAsync()) {
            return ResponseDTO.userErrorParam("当前没有可重试的失败标的");
        }
        return ResponseDTO.okMsg("失败标的重试任务已启动");
    }

    @GetMapping("/masterData/enrichment/status")
    @Operation(summary = "查询官方标的资料补全状态")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantSecurityEnrichmentStatusVO> securityEnrichmentStatus() {
        return ResponseDTO.ok(quantSecurityEnrichmentService.getStatus());
    }

    @PostMapping("/masterData/financial/backfill/start")
    @Operation(summary = "启动基本面覆盖补齐", description = "后台串行补齐缺失的标准财务指标，达到70%有效覆盖后自动停止；连续失败10只时保护性停止。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> startFinancialCoverageBackfill() {
        if (!quantFinancialCoverageBackfillService.startAsync()) {
            return ResponseDTO.userErrorParam("基本面覆盖补齐正在执行，请勿重复启动");
        }
        return ResponseDTO.okMsg(quantFinancialCoverageBackfillService.getStatus().getMessage());
    }

    @PostMapping("/masterData/financial/history/backfill/start")
    @Operation(summary = "启动四年历史基本面补齐", description = "重新抓取全部在市股票最近20个报告期，并按巨潮实际披露日保存；不会在当前覆盖达到70%时提前停止。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> startFinancialHistoryBackfill() {
        if (!quantFinancialCoverageBackfillService.startHistoricalAsync()) {
            return ResponseDTO.userErrorParam("基本面补齐任务正在执行，请勿重复启动");
        }
        return ResponseDTO.okMsg(quantFinancialCoverageBackfillService.getStatus().getMessage());
    }

    @PostMapping("/masterData/financial/report-period/backfill/start")
    @Operation(summary = "按报告期增量补齐财务指标", description = "只处理已有正式披露日但指定报告期缺少标准指标的股票；全市场批量读取，不执行逐股四年扫描。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> startFinancialReportPeriodBackfill(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate reportDate) {
        int month = reportDate == null ? 0 : reportDate.getMonthValue();
        boolean quarterEnd = reportDate != null
                && (month == 3 || month == 6 || month == 9 || month == 12)
                && reportDate.getDayOfMonth() == reportDate.lengthOfMonth();
        if (!quarterEnd || reportDate.isAfter(LocalDate.now())) {
            return ResponseDTO.userErrorParam("请选择不晚于今天的季度报告期末（03-31、06-30、09-30或12-31）");
        }
        if (!quantFinancialCoverageBackfillService.startReportPeriodAsync(reportDate)) {
            return ResponseDTO.userErrorParam("基本面补齐任务正在执行，请勿重复启动");
        }
        return ResponseDTO.okMsg(quantFinancialCoverageBackfillService.getStatus().getMessage());
    }

    @PostMapping("/masterData/financial/backfill/stop")
    @Operation(summary = "停止基本面覆盖补齐")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> stopFinancialCoverageBackfill() {
        if (!quantFinancialCoverageBackfillService.stop()) {
            return ResponseDTO.userErrorParam("当前没有正在执行的基本面覆盖补齐任务");
        }
        return ResponseDTO.okMsg("停止请求已提交，将在当前请求完成后停止");
    }

    @GetMapping("/masterData/financial/backfill/status")
    @Operation(summary = "查询基本面覆盖补齐状态")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantFinancialCoverageBackfillStatusVO> financialCoverageBackfillStatus() {
        return ResponseDTO.ok(quantFinancialCoverageBackfillService.getStatus());
    }

    @PostMapping("/masterData/financial/disclosure/sync")
    @Operation(summary = "同步财报实际披露日", description = "从巨潮资讯按报告期同步全市场实际披露日，并修正AKShare采集日占位值。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<QuantFinancialDisclosureSyncResultVO> syncFinancialDisclosures(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startReportDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endReportDate,
            @RequestParam(defaultValue = "false") boolean forceRefresh) {
        return ResponseDTO.ok(quantFinancialDisclosureSyncService.sync(
                startReportDate, endReportDate, forceRefresh));
    }

    @PostMapping("/masterData/industry/history/backfill/start")
    @Operation(summary = "启动历史行业回填", description = "按月末观察日串行回填BaoStock历史行业；东方财富和新浪当前快照禁止参与历史回填。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> startIndustryHistoryBackfill(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(defaultValue = "3") int stepMonths) {
        if (!quantIndustryHistoryBackfillService.startAsync(startDate, endDate, stepMonths)) {
            return ResponseDTO.userErrorParam("历史行业回填任务正在执行，请勿重复启动");
        }
        return ResponseDTO.okMsg("历史行业回填任务已启动，可通过状态接口查看进度");
    }

    @GetMapping("/masterData/industry/history/backfill/status")
    @Operation(summary = "查询历史行业回填状态")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantIndustryBackfillStatusVO> industryHistoryBackfillStatus() {
        return ResponseDTO.ok(quantIndustryHistoryBackfillService.getStatus());
    }

    @GetMapping("/masterData/status/history/coverage")
    @Operation(summary = "查询历史证券状态覆盖")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantSecurityStatusHistoryCoverageVO> securityStatusHistoryCoverage(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return ResponseDTO.ok(securityStatusHistoryService.coverage(startDate, endDate));
    }

    @PostMapping("/masterData/status/history/backfill/start")
    @Operation(summary = "启动历史ST状态回填", description = "BaoStock优先读取历史isST，连接失败时使用沪深交易所官方历史状态证据回退；已连续覆盖的股票自动跳过。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> startSecurityStatusHistoryBackfill(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(defaultValue = "false") boolean retryFailedOnly) {
        if (!securityStatusHistoryBackfillService.startAsync(startDate, endDate, retryFailedOnly)) {
            return ResponseDTO.userErrorParam("历史ST状态回填任务正在执行，请勿重复启动");
        }
        return ResponseDTO.okMsg(retryFailedOnly ? "历史ST状态失败项重试已启动" : "历史ST状态回填已启动");
    }

    @PostMapping("/masterData/status/history/backfill/pause")
    @Operation(summary = "暂停历史ST状态回填")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> pauseSecurityStatusHistoryBackfill() {
        if (!securityStatusHistoryBackfillService.pause()) {
            return ResponseDTO.userErrorParam("当前没有正在执行的历史ST状态回填任务");
        }
        return ResponseDTO.okMsg("暂停请求已提交，将在当前批次完成后暂停");
    }

    @GetMapping("/masterData/status/history/backfill/status")
    @Operation(summary = "查询历史ST状态回填进度")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantSecurityStatusBackfillStatusVO> securityStatusHistoryBackfillStatus() {
        return ResponseDTO.ok(securityStatusHistoryBackfillService.getStatus());
    }

    @PostMapping("/masterData/industry/history/backfill/stop")
    @Operation(summary = "停止历史行业回填")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> stopIndustryHistoryBackfill() {
        if (!quantIndustryHistoryBackfillService.stop()) {
            return ResponseDTO.userErrorParam("当前没有正在执行的历史行业回填任务");
        }
        return ResponseDTO.okMsg("停止请求已提交，将在当前观察日完成后停止");
    }
    @PostMapping("/syncKlines")
    @Operation(summary = "同步指定标的日K", description = "AKShare优先、TickFlow降级拉取指定标的日K，并按复权方式和交易日幂等保存。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> syncKlines(@RequestBody @Valid KlineQueryForm form) {
        return marketService.syncDailyKlines(form);
    }

    @GetMapping("/syncKlines/batch/start")
    @Operation(summary = "启动全部标的日K同步", description = "AKShare优先、TickFlow降级同步全部上市A股、ETF和主要指数最近5根日K。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> startBatchKlineSync() {
        if (!quantDailyKlineSyncJob.startAsync(QuantKlineSyncConstants.INCREMENTAL_COUNT)) {
            return ResponseDTO.userErrorParam("日K批量同步正在执行中，请勿重复启动");
        }
        return ResponseDTO.okMsg("已启动全部标的日K后台同步");
    }

    @GetMapping("/syncKlines/batch/start/full")
    @Operation(summary = "启动全部标的完整日K同步", description = "AKShare优先、TickFlow降级同步全部上市A股、ETF和主要指数最近1500根日K，用于多年度历史回测。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> startFullBatchKlineSync() {
        if (!quantDailyKlineSyncJob.startAsync(QuantKlineSyncConstants.FULL_HISTORY_COUNT)) {
            return ResponseDTO.userErrorParam("日K批量同步正在执行中，请等待当前任务完成");
        }
        return ResponseDTO.okMsg("已启动全部标的完整日K后台同步");
    }

    @GetMapping("/syncKlines/batch/start/retry")
    @Operation(summary = "重试同步失败或质量不完整标的", description = "只请求未检查、同步失败或质量不合格的标的，已完整标的自动跳过。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> startRetryKlineSync() {
        if (!quantDailyKlineSyncJob.startRetryAsync()) {
            return ResponseDTO.userErrorParam("日K批量同步正在执行中，请等待当前任务完成");
        }
        return ResponseDTO.okMsg("已启动失败/不完整标的重试");
    }

    @PostMapping("/syncKlines/batch/stop")
    @Operation(summary = "暂停全部标的日K同步", description = "当前批次完成后暂停，已写入数据保留，后续可继续同步或重试。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> stopBatchKlineSync() {
        if (!quantDailyKlineSyncJob.stop()) {
            return ResponseDTO.userErrorParam("当前没有正在执行的日K批量同步任务");
        }
        return ResponseDTO.okMsg("已提交日K同步暂停请求，当前批次完成后停止");
    }

    @GetMapping("/syncKlines/batch/status")
    @Operation(summary = "查询全部标的日K同步进度")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<KlineBatchSyncStatusVO> batchKlineSyncStatus() {
        return ResponseDTO.ok(quantDailyKlineSyncJob.getStatus());
    }

    @GetMapping("/syncKlines/tasks")
    @Operation(summary = "查询日K同步任务历史")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<List<QuantKlineSyncTaskEntity>> syncTasks(@RequestParam(defaultValue = "20") int limit) {
        return ResponseDTO.ok(quantDailyKlineSyncJob.listTasks(limit));
    }

    @GetMapping("/syncKlines/tasks/{taskId}/details")
    @Operation(summary = "查询日K同步任务标的明细")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<List<QuantKlineSyncDetailEntity>> syncTaskDetails(@PathVariable Long taskId) {
        return ResponseDTO.ok(quantDailyKlineSyncJob.listDetails(taskId));
    }

    @GetMapping("/quality/check")
    @Operation(summary = "检查全部标的日K数据质量", description = "依据本地交易日历检查历史深度、最新日期、中间缺口、重复日和OHLC/成交量异常。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> checkDataQuality() {
        boolean started = quantDataQualityService.startAsync();
        return ResponseDTO.okMsg(started ? "已启动后台数据质量检查" : "数据质量检查正在运行，请勿重复启动");
    }

    @GetMapping("/quality/status")
    @Operation(summary = "查询全部标的日K数据质量检查进度")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<net.lab1024.sa.admin.module.business.quant.market.domain.vo.KlineQualityCheckStatusVO> dataQualityStatus() {
        return ResponseDTO.ok(quantDataQualityService.getStatus());
    }

    @PostMapping("/klines")
    @Operation(summary = "查询日K及均线", description = "查询本地日K并计算MA5、MA10、MA20、MA26和MA60；需要时可先同步远端数据。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<List<KlineVO>> klines(@RequestBody @Valid KlineQueryForm form) {
        return marketService.getKlines(form);
    }

    @PostMapping("/drawing/get")
    @Operation(summary = "查询K线画线快照", description = "按当前登录用户、标的、图表模式、周期和复权方式查询已保存的画线标注。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantKlineDrawingVO> getDrawing(@RequestBody @Valid QuantKlineDrawingQueryForm form) {
        return klineDrawingService.get(form);
    }

    @PostMapping("/drawing/save")
    @Operation(summary = "保存K线画线快照", description = "保存或覆盖当前登录用户在指定标的和周期下的K线画线标注。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantKlineDrawingVO> saveDrawing(@RequestBody @Valid QuantKlineDrawingSaveForm form) {
        return klineDrawingService.save(form);
    }

    @PostMapping("/drawing/delete")
    @Operation(summary = "删除K线画线快照", description = "删除当前登录用户在指定标的和周期下的K线画线标注。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<String> deleteDrawing(@RequestBody @Valid QuantKlineDrawingQueryForm form) {
        return klineDrawingService.delete(form);
    }

    @PostMapping("/pattern/analyze")
    @Operation(summary = "智能K线形态研判", description = "识别头肩顶底、双顶底和趋势状态，返回确认、失效、目标区间及条件化情景路径。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantPatternAnalysisVO> analyzePattern(@RequestBody @Valid QuantPatternAnalysisForm form) {
        return patternAnalysisService.analyze(form);
    }

    @PostMapping("/pattern/backtest")
    @Operation(summary = "K线形态严格时点回测", description = "逐历史观察日重新运行形态引擎，确认后从下一根K线评价，并保存滚动样本外验证证据。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantPatternBacktestResultVO> backtestPattern(
            @RequestBody @Valid QuantPatternBacktestForm form) {
        return patternBacktestService.run(form);
    }

    @GetMapping("/pattern/forward/summary")
    @Operation(summary = "K线形态前向样本池统计", description = "汇总当前用户已落库的形态验证事件，按市场环境和形态类型拆分命中率、方向收益和硬失效率。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantPatternForwardValidationSummaryVO> patternForwardSummary(
            @RequestParam(required = false) Long securityId,
            @RequestParam(required = false) String period,
            @RequestParam(required = false) String adjustType,
            @RequestParam(defaultValue = "30") Integer limit) {
        return patternBacktestService.forwardSummary(securityId, period, adjustType, limit);
    }

    @PostMapping("/pattern/manual-review/save")
    @Operation(summary = "保存K线形态人工复核留痕", description = "保存当前智能形态研判快照，用于后续T+5/T+10/T+20真实表现回填。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantPatternManualReviewVO> savePatternManualReview(
            @RequestBody @Valid QuantPatternManualReviewSaveForm form) {
        return patternManualReviewService.save(form);
    }

    @PostMapping("/pattern/manual-review/backfill")
    @Operation(summary = "回填K线形态复核前向表现", description = "按当前用户已保存的形态复核留痕，计算T+5/T+10/T+20普通收益和方向收益。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantPatternManualReviewBackfillVO> backfillPatternManualReview(
            @RequestParam(defaultValue = "100") Integer limit) {
        return patternManualReviewService.backfillForward(limit);
    }

    @GetMapping("/pattern/manual-review/summary")
    @Operation(summary = "查询K线形态复核前向汇总", description = "支持按形态、方向、复核结论、可信等级和成熟样本门槛筛选，仅用于研究和人工复核。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantPatternManualReviewSummaryVO> patternManualReviewSummary(
            @RequestParam(defaultValue = "500") Integer limit,
            @RequestParam(required = false) String patternType,
            @RequestParam(required = false) String direction,
            @RequestParam(required = false) String reviewConclusion,
            @RequestParam(required = false) String reliabilityStatus,
            @RequestParam(required = false) Integer minimumMatured20,
            @RequestParam(required = false) Integer minimumSample,
            @RequestParam(defaultValue = "false") Boolean onlyQualified,
            @RequestParam(defaultValue = "false") Boolean onlyRisk) {
        return patternManualReviewService.summary(limit, patternType, direction, reviewConclusion,
                reliabilityStatus, minimumMatured20, minimumSample, onlyQualified, onlyRisk);
    }

    @GetMapping("/pattern/sample/preview")
    @Operation(summary = "预览行业均衡形态样本", description = "按固定日期和规则版本预览行业分层候选数与抽样分布，不写入任务。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantPatternSamplePreviewVO> patternSamplePreview(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate sampleDate,
            @RequestParam(required = false) Integer targetCount,
            @RequestParam(required = false) String ruleVersion) {
        return patternStratifiedSampleService.preview(targetCount, sampleDate, ruleVersion);
    }

    @PostMapping("/pattern/sample/start")
    @Operation(summary = "启动行业均衡形态样本任务")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<String> startPatternSample(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate sampleDate,
            @RequestParam(required = false) Integer targetCount,
            @RequestParam(required = false) String ruleVersion) {
        return patternStratifiedSampleService.start(targetCount, sampleDate, ruleVersion);
    }

    @PostMapping("/pattern/sample/pause")
    @Operation(summary = "暂停行业均衡形态样本任务")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<String> pausePatternSample() { return patternStratifiedSampleService.pause(); }

    @PostMapping("/pattern/sample/resume")
    @Operation(summary = "继续行业均衡形态样本任务")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<String> resumePatternSample() { return patternStratifiedSampleService.resume(); }

    @PostMapping("/pattern/sample/retry")
    @Operation(summary = "重试行业均衡形态样本失败成员")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<String> retryPatternSample() { return patternStratifiedSampleService.retryFailed(); }

    @GetMapping("/pattern/sample/status")
    @Operation(summary = "查询行业均衡形态样本任务状态")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<QuantPatternSampleTaskStatusVO> patternSampleStatus() {
        return ResponseDTO.ok(patternStratifiedSampleService.status());
    }

    @GetMapping("/pattern/sample/tasks")
    @Operation(summary = "查询行业均衡形态样本任务历史")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<List<net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternSampleTaskEntity>> patternSampleTasks(
            @RequestParam(defaultValue = "20") Integer limit) {
        return ResponseDTO.ok(patternStratifiedSampleService.tasks(limit));
    }

    @GetMapping("/pattern/sample/tasks/{taskId}/members")
    @Operation(summary = "查询行业均衡形态样本成员")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<List<net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternSampleMemberEntity>> patternSampleMembers(
            @PathVariable Long taskId) {
        return ResponseDTO.ok(patternStratifiedSampleService.members(taskId));
    }
    @GetMapping("/realtime/{securityId}")
    @Operation(summary = "查询AKShare单标的盘中行情", description = "按需返回现价、当天动态日K和指定周期分钟K；未收盘数据不写入正式日K表。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<RealtimeMarketSnapshotVO> realtime(@PathVariable Long securityId,
            @RequestParam(defaultValue = "1") String period,
            @RequestParam(defaultValue = "false") boolean forceRefresh) {
        return quantRealtimeMarketService.getSnapshot(securityId, period, forceRefresh);
    }

    @GetMapping("/zhitu/{securityId}")
    @Operation(summary = "查询知兔补充数据", description = "读取已缓存的实时行情、盘中日K、公司详情、财务指标和历史涨跌停价格，不消耗远端额度。")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<ZhituStockDataVO> zhituData(@PathVariable Long securityId) {
        return quantZhituDataService.getStockData(securityId, false);
    }

    @PostMapping("/zhitu/{securityId}/refresh")
    @Operation(summary = "刷新知兔补充数据", description = "按需调用实时行情、盘中日K、公司详情、财务指标和历史涨跌停五个接口，并持久化缓存。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<ZhituStockDataVO> refreshZhituData(@PathVariable Long securityId) {
        return quantZhituDataService.getStockData(securityId, true);
    }

    @PostMapping("/zhitu/{securityId}/intradayDailyK/refresh")
    @Operation(summary = "刷新知兔盘中日K", description = "只请求一次最新日线接口并更新60秒缓存；未收盘K线不写入正式日K表。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<ZhituStockDataVO> refreshIntradayDailyK(@PathVariable Long securityId) {
        return quantZhituDataService.refreshIntradayDailyK(securityId);
    }

    @PostMapping("/zhitu/syncSecurities")
    @Operation(summary = "从知兔同步沪深A股清单", description = "一次请求补充或校验沪深A股代码和名称，不替换ETF数据源。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> syncZhituSecurities() {
        return quantZhituDataService.syncStockList();
    }

    @PostMapping("/zhitu/batch/start")
    @Operation(summary = "使用今日剩余额度补全知兔资料", description = "后台更新缺失或过期的公司详情、财务指标和历史涨跌停；分钟级行情不参与批量更新。")
    @SaCheckPermission("quant:security:sync")
    public ResponseDTO<String> startZhituBatchRefresh() {
        if (!quantZhituBatchRefreshService.startAsync()) {
            return ResponseDTO.userErrorParam("知兔资料批量补全正在执行中，请勿重复启动");
        }
        return ResponseDTO.okMsg("已启动知兔资料后台补全，将按缺失优先使用今日剩余额度");
    }

    @GetMapping("/zhitu/batch/status")
    @Operation(summary = "查询知兔资料批量补全进度")
    @SaCheckPermission("quant:security:query")
    public ResponseDTO<ZhituBatchRefreshStatusVO> zhituBatchRefreshStatus() {
        return ResponseDTO.ok(quantZhituBatchRefreshService.getStatus());
    }
}

