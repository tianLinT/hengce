package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.client.QuantSecurityDataClient;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecuritySyncDetailDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecuritySyncTaskDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowInstrumentDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecuritySyncDetailEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecuritySyncTaskEntity;
import net.lab1024.sa.admin.module.business.quant.notification.service.QuantOpsNotificationService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 标的主数据增量同步服务。
 *
 * <p>和日K同步不同，主数据同步更关注“新增/变更/跳过/失败”的可追踪性。
 * 因此每次同步都会写任务和明细，后续排查 127114 这类标的缺失时能直接看到原因。</p>
 */
@Slf4j
@Service
public class QuantSecuritySyncService {

    private final AtomicBoolean asyncRunning = new AtomicBoolean(false);
    private final ExecutorService asyncExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "quant-security-master-sync");
        thread.setDaemon(true);
        return thread;
    });

    @Resource
    private QuantSecurityDao securityDao;
    @Resource
    private QuantSecurityDataClient securityDataClient;
    @Resource
    private QuantSecurityMasterDataService securityMasterDataService;
    @Resource
    private QuantSecuritySyncTaskDao taskDao;
    @Resource
    private QuantSecuritySyncDetailDao detailDao;
    @Resource
    private QuantOpsNotificationService opsNotificationService;
    @Resource
    private QuantSecurityStatusHistoryService securityStatusHistoryService;
    @Resource
    private QuantIndustrySyncService industrySyncService;

    @PostConstruct
    public void markInterruptedTasksAfterRestart() {
        List<QuantSecuritySyncTaskEntity> interrupted = taskDao.selectList(
                new LambdaQueryWrapper<QuantSecuritySyncTaskEntity>()
                        .eq(QuantSecuritySyncTaskEntity::getTaskStatus, "RUNNING"));
        for (QuantSecuritySyncTaskEntity task : interrupted) {
            task.setTaskStatus("FAILED");
            task.setFinishTime(LocalDateTime.now());
            task.setMessage("服务重启，原主数据同步任务已中断；请重新启动同步");
            taskDao.updateById(task);
        }
        if (CollectionUtils.isNotEmpty(interrupted)) {
            log.warn("服务启动时关闭{}个遗留的主数据同步任务", interrupted.size());
        }
    }

    @PreDestroy
    public void shutdownAsyncExecutor() {
        asyncExecutor.shutdownNow();
    }

    public ResponseDTO<String> startIncrementalAsync() {
        if (!asyncRunning.compareAndSet(false, true)) {
            return ResponseDTO.okMsg("主数据同步任务正在后台执行，请勿重复启动");
        }
        final QuantSecuritySyncTaskEntity task;
        try {
            task = createTask("INCREMENTAL");
        } catch (RuntimeException exception) {
            asyncRunning.set(false);
            throw exception;
        }
        asyncExecutor.submit(() -> {
            try {
                executeIncremental(task);
            } catch (Exception exception) {
                markUnexpectedFailure(task, exception);
            } finally {
                asyncRunning.set(false);
            }
        });
        return ResponseDTO.okMsg("主数据同步任务#" + task.getTaskId() + "已在后台启动，可在同步记录中查看进度");
    }

    public ResponseDTO<String> syncIncremental() {
        return executeIncremental(createTask("INCREMENTAL"));
    }

    private ResponseDTO<String> executeIncremental(QuantSecuritySyncTaskEntity task) {
        List<TickFlowInstrumentDTO> instruments;
        try {
            instruments = loadRemoteInstruments();
        } catch (Exception ex) {
            task.setTaskStatus("FAILED");
            task.setFinishTime(LocalDateTime.now());
            task.setMessage("数据源返回异常：" + truncate(ex.getMessage(), 800));
            taskDao.updateById(task);
            log.error("标的主数据同步拉取数据源失败", ex);
            return ResponseDTO.userErrorParam(task.getMessage());
        }

        if (CollectionUtils.isEmpty(instruments)) {
            task.setTaskStatus("FAILED");
            task.setFinishTime(LocalDateTime.now());
            task.setMessage("AKShare和TickFlow均未返回A股、ETF、可转债或指数标的");
            taskDao.updateById(task);
            return ResponseDTO.userErrorParam(task.getMessage());
        }

        task.setTotalCount(instruments.size());
        task.setSourceSummary("AKShare优先：A股/ETF + 可转债 + 主要指数");
        task.setMessage("标的主数据增量同步进行中");
        taskDao.updateById(task);

        Map<String, QuantSecurityEntity> existingMap = securityDao.selectList(null).stream()
                .filter(item -> StringUtils.isNotBlank(item.getSymbol()))
                .collect(Collectors.toMap(QuantSecurityEntity::getSymbol, Function.identity(), (a, b) -> a));

        for (TickFlowInstrumentDTO dto : instruments) {
            QuantSecuritySyncDetailEntity detail = newDetail(task, dto);
            detailDao.insert(detail);
            try {
                handleOneInstrument(task, detail, dto, existingMap);
            } catch (Exception ex) {
                detail.setSyncAction("FAILED");
                detail.setErrorMessage(truncate(ex.getMessage(), 1000));
                task.setFailedCount(value(task.getFailedCount()) + 1);
                log.warn("标的主数据同步失败: {} {}", dto == null ? null : dto.getSymbol(), ex.getMessage());
            } finally {
                detail.setFinishTime(LocalDateTime.now());
                detailDao.updateById(detail);
                task.setCompletedCount(value(task.getCompletedCount()) + 1);
                taskDao.updateById(task);
            }
        }

        int retiredLegacyBseDuplicates = securityDao.retireLegacyBseMarketDuplicates();

        String masterDataMessage = securityMasterDataService.refreshIndustryStyleFromExistingData();
        String industryMessage;
        boolean industryFailed = false;
        try {
            industryMessage = industrySyncService.syncCurrentSnapshot(true);
        } catch (RuntimeException exception) {
            industryFailed = true;
            industryMessage = "行业快照同步失败（证券清单已保留）：" + truncate(exception.getMessage(), 500);
            log.warn("证券清单同步成功，但行业快照同步失败", exception);
        }
        task.setTaskStatus(value(task.getFailedCount()) > 0 || industryFailed ? "PARTIAL_SUCCESS" : "SUCCESS");
        task.setFinishTime(LocalDateTime.now());
        task.setMessage("主数据增量同步完成：新增" + value(task.getInsertedCount())
                + "，更新" + value(task.getUpdatedCount())
                + "，跳过未变化" + value(task.getSkippedCount())
                + "，失败" + value(task.getFailedCount())
                + "，退出历史错误北交所重复记录" + retiredLegacyBseDuplicates
                + "；" + masterDataMessage
                + "；" + industryMessage);
        taskDao.updateById(task);
        notifyIfFailed(task, industryFailed);

        return ResponseDTO.okMsg("已完成主数据增量同步，任务#" + task.getTaskId()
                + "：新增" + value(task.getInsertedCount())
                + "，更新" + value(task.getUpdatedCount())
                + "，跳过" + value(task.getSkippedCount())
                + "，失败" + value(task.getFailedCount()));
    }

    private void markUnexpectedFailure(QuantSecuritySyncTaskEntity task, Exception exception) {
        log.error("标的主数据后台同步异常，任务#{}", task == null ? null : task.getTaskId(), exception);
        if (task == null) {
            return;
        }
        try {
            task.setTaskStatus("FAILED");
            task.setFinishTime(LocalDateTime.now());
            task.setMessage("后台同步异常：" + truncate(exception.getMessage(), 800));
            taskDao.updateById(task);
        } catch (Exception updateException) {
            log.error("更新主数据同步失败状态异常，任务#{}", task.getTaskId(), updateException);
        }
    }

    public List<QuantSecuritySyncTaskEntity> listTasks(int limit) {
        return taskDao.selectList(new LambdaQueryWrapper<QuantSecuritySyncTaskEntity>()
                .orderByDesc(QuantSecuritySyncTaskEntity::getTaskId)
                .last("LIMIT " + Math.max(1, Math.min(100, limit))));
    }

    public List<QuantSecuritySyncDetailEntity> listDetails(Long taskId) {
        return detailDao.selectList(new LambdaQueryWrapper<QuantSecuritySyncDetailEntity>()
                .eq(QuantSecuritySyncDetailEntity::getTaskId, taskId)
                .orderByAsc(QuantSecuritySyncDetailEntity::getDetailId));
    }

    private List<TickFlowInstrumentDTO> loadRemoteInstruments() {
        List<TickFlowInstrumentDTO> instruments = new ArrayList<>(securityDataClient.getAllInstruments());
        List<TickFlowInstrumentDTO> convertibleBonds = securityDataClient.getConvertibleBonds();
        if (CollectionUtils.isNotEmpty(convertibleBonds)) {
            instruments.addAll(convertibleBonds);
        }
        List<TickFlowInstrumentDTO> indexes = securityDataClient.getIndexInstruments();
        if (CollectionUtils.isNotEmpty(indexes)) {
            instruments.addAll(indexes);
        }
        return instruments;
    }

    private void handleOneInstrument(QuantSecuritySyncTaskEntity task, QuantSecuritySyncDetailEntity detail,
                                     TickFlowInstrumentDTO dto, Map<String, QuantSecurityEntity> existingMap) {
        if (dto == null || StringUtils.isBlank(dto.getSymbol())) {
            detail.setSyncAction("FAILED");
            detail.setErrorMessage("数据源返回空代码，无法写入 t_quant_security");
            task.setFailedCount(value(task.getFailedCount()) + 1);
            return;
        }
        QuantSecurityEntity existing = existingMap.get(dto.getSymbol());
        boolean insertFlag = existing == null;
        QuantSecurityEntity entity = insertFlag ? new QuantSecurityEntity() : existing;
        if (insertFlag) {
            entity.setSymbol(dto.getSymbol());
            entity.setDeletedFlag(false);
            entity.setCreateTime(LocalDateTime.now());
        }

        List<String> changedFields = calculateChangedFields(existing, dto, insertFlag);
        if (!insertFlag && changedFields.isEmpty()) {
            detail.setSecurityId(existing.getSecurityId());
            detail.setSyncAction("SKIP");
            detail.setErrorMessage("数据源字段与本地一致，未写库");
            task.setSkippedCount(value(task.getSkippedCount()) + 1);
            recordStatusHistory(existing, dto);
            return;
        }

        applyInstrument(entity, dto, insertFlag || !changedFields.isEmpty());
        if (insertFlag) {
            securityDao.insert(entity);
            existingMap.put(entity.getSymbol(), entity);
            detail.setSecurityId(entity.getSecurityId());
            detail.setSyncAction("INSERT");
            detail.setChangeFields("全部字段");
            task.setInsertedCount(value(task.getInsertedCount()) + 1);
        } else {
            securityDao.updateById(entity);
            detail.setSecurityId(entity.getSecurityId());
            detail.setSyncAction("UPDATE");
            detail.setChangeFields(StringUtils.abbreviate(String.join(",", changedFields), 500));
            task.setUpdatedCount(value(task.getUpdatedCount()) + 1);
        }
        recordStatusHistory(entity, dto);
    }

    private void recordStatusHistory(QuantSecurityEntity security, TickFlowInstrumentDTO source) {
        if (securityStatusHistoryService == null || security == null || security.getSecurityId() == null) return;
        try {
            securityStatusHistoryService.recordCurrentStatus(security, java.time.LocalDate.now(), "MASTER_SYNC", true);
            if (source != null && Boolean.FALSE.equals(source.getListedFlag())
                    && source.getDelistingDate() != null) {
                securityStatusHistoryService.recordExchangeExitStatus(
                        security, source.getDelistingDate(), source.getDelistingStatus());
            }
        } catch (RuntimeException exception) {
            log.warn("证券{}历史状态留痕失败，不中断主数据同步: {}", security.getSymbol(), exception.getMessage());
        }
    }

    private List<String> calculateChangedFields(QuantSecurityEntity existing, TickFlowInstrumentDTO dto, boolean insertFlag) {
        List<String> fields = new ArrayList<>();
        if (insertFlag || existing == null) {
            fields.add("ALL");
            return fields;
        }
        compare(fields, "code", existing.getCode(), dto.getCode());
        compare(fields, "securityName", existing.getSecurityName(), dto.getName());
        compare(fields, "securityType", normalizeSecurityType(existing.getSecurityType()), normalizeSecurityType(dto.getType()));
        compare(fields, "market", existing.getMarket(), dto.getExchange());
        compare(fields, "region", existing.getRegion(), StringUtils.defaultIfBlank(dto.getRegion(), "CN"));
        compare(fields, "listingDate", existing.getListingDate(), dto.getListingDate());
        compare(fields, "listedFlag", existing.getListedFlag(),
                dto.getListedFlag() == null ? Boolean.TRUE : dto.getListedFlag());
        if (!isProtectedIndustry(existing) && StringUtils.isNotBlank(dto.getIndustryName())) {
            compare(fields, "industryCode", existing.getIndustryCode(), dto.getIndustryCode());
            compare(fields, "industryName", existing.getIndustryName(), dto.getIndustryName());
            compare(fields, "industrySource", existing.getIndustrySource(),
                    StringUtils.defaultIfBlank(dto.getIndustrySource(), "EXCHANGE"));
        }
        compare(fields, "underlyingCode", existing.getUnderlyingCode(), dto.getUnderlyingCode());
        compare(fields, "underlyingName", existing.getUnderlyingName(), dto.getUnderlyingName());
        compare(fields, "conversionPrice", normalizeDecimal(existing.getConversionPrice()), normalizeDecimal(dto.getConversionPrice()));
        compare(fields, "maturityDate", existing.getMaturityDate(), dto.getMaturityDate());
        if (Boolean.TRUE.equals(dto.getRedemptionStatusUpdated())) {
            compare(fields, "redemptionStatus", existing.getRedemptionStatus(), dto.getRedemptionStatus());
            compare(fields, "redemptionStatusUpdateTime", existing.getRedemptionStatusUpdateTime(), dto.getRedemptionStatusUpdateTime());
        }
        String targetType = normalizeSecurityType(dto.getType());
        String targetStatus;
        String targetMessage;
        if ("CONVERTIBLE_BOND".equals(targetType)) {
            targetStatus = StringUtils.defaultIfBlank(dto.getMasterDataStatus(), "PENDING");
            targetMessage = StringUtils.defaultIfBlank(dto.getMasterDataMessage(), "可转债主数据和日K已接入；分时与强赎状态按数据源覆盖展示");
        } else if ("INDEX".equals(targetType)) {
            targetStatus = StringUtils.defaultIfBlank(dto.getMasterDataStatus(), "AVAILABLE");
            targetMessage = StringUtils.defaultIfBlank(dto.getMasterDataMessage(), "指数主数据已同步；实时/分时/历史走势使用指数行情链路");
        } else if ("STOCK".equals(targetType)) {
            boolean listingCovered = dto.getListingDate() != null || existing.getListingDate() != null;
            boolean industryCovered = StringUtils.isNotBlank(dto.getIndustryName())
                    || isValidIndustry(existing.getIndustryName());
            targetStatus = listingCovered && industryCovered ? "AVAILABLE" : "PARTIAL";
            targetMessage = listingCovered && industryCovered
                    ? "交易所基础主数据和行业已覆盖"
                    : !listingCovered ? "证券清单已同步，上市日期待官方资料补全"
                    : "交易所基础主数据已同步，统一行业待巨潮资料补全";
        } else {
            targetStatus = "AVAILABLE";
            targetMessage = "基础主数据已同步";
        }
        compare(fields, "masterDataStatus", existing.getMasterDataStatus(), targetStatus);
        compare(fields, "masterDataMessage", existing.getMasterDataMessage(), targetMessage);
        return fields;
    }

    private void applyInstrument(QuantSecurityEntity entity, TickFlowInstrumentDTO dto, boolean masterUpdated) {
        String type = normalizeSecurityType(dto.getType());
        entity.setCode(dto.getCode());
        entity.setSecurityName(dto.getName());
        entity.setSecurityType(type);
        entity.setMarket(dto.getExchange());
        entity.setRegion(StringUtils.defaultIfBlank(dto.getRegion(), "CN"));
        if (dto.getListingDate() != null) {
            entity.setListingDate(dto.getListingDate());
        }
        entity.setListedFlag(dto.getListedFlag() == null ? true : dto.getListedFlag());
        entity.setDeletedFlag(false);
        if (!isProtectedIndustry(entity) && StringUtils.isNotBlank(dto.getIndustryName())) {
            entity.setIndustryCode(StringUtils.trimToNull(dto.getIndustryCode()));
            entity.setIndustryName(dto.getIndustryName().trim());
            entity.setIndustrySource(StringUtils.defaultIfBlank(dto.getIndustrySource(), "EXCHANGE").toUpperCase(Locale.ROOT));
            entity.setIndustryUpdateTime(LocalDateTime.now());
        }
        if ("CONVERTIBLE_BOND".equals(type)) {
            entity.setUnderlyingCode(dto.getUnderlyingCode());
            entity.setUnderlyingName(dto.getUnderlyingName());
            entity.setConversionPrice(dto.getConversionPrice());
            entity.setMaturityDate(dto.getMaturityDate());
            if (Boolean.TRUE.equals(dto.getRedemptionStatusUpdated())) {
                entity.setRedemptionStatus(dto.getRedemptionStatus());
                entity.setRedemptionStatusUpdateTime(dto.getRedemptionStatusUpdateTime() == null ? LocalDateTime.now() : dto.getRedemptionStatusUpdateTime());
            }
            entity.setMasterDataStatus(StringUtils.defaultIfBlank(dto.getMasterDataStatus(), "PENDING"));
            entity.setMasterDataMessage(StringUtils.defaultIfBlank(dto.getMasterDataMessage(), "可转债主数据和日K已接入；分时与强赎状态按数据源覆盖展示"));
            entity.setStyleTag("CONVERTIBLE_BOND");
        } else if ("INDEX".equals(type)) {
            entity.setUnderlyingCode(null);
            entity.setUnderlyingName(null);
            entity.setConversionPrice(null);
            entity.setMaturityDate(null);
            entity.setRedemptionStatus(null);
            entity.setRedemptionStatusUpdateTime(null);
            entity.setMasterDataStatus(StringUtils.defaultIfBlank(dto.getMasterDataStatus(), "AVAILABLE"));
            entity.setMasterDataMessage(StringUtils.defaultIfBlank(dto.getMasterDataMessage(), "指数主数据已同步；实时/分时/历史走势使用指数行情链路"));
            entity.setStyleTag("INDEX");
        } else if ("STOCK".equals(type)) {
            boolean listingCovered = entity.getListingDate() != null;
            boolean industryCovered = isValidIndustry(entity.getIndustryName());
            entity.setMasterDataStatus(listingCovered && industryCovered ? "AVAILABLE" : "PARTIAL");
            entity.setMasterDataMessage(listingCovered && industryCovered
                    ? "交易所基础主数据和行业已覆盖"
                    : !listingCovered ? "证券清单已同步，上市日期待官方资料补全"
                    : "交易所基础主数据已同步，统一行业待巨潮资料补全");
        } else {
            entity.setMasterDataStatus("AVAILABLE");
            entity.setMasterDataMessage("基础主数据已同步");
        }
        if (masterUpdated || entity.getMasterDataUpdateTime() == null) {
            entity.setMasterDataUpdateTime(dto.getMasterDataUpdateTime() == null ? LocalDateTime.now() : dto.getMasterDataUpdateTime());
        }
        securityMasterDataService.fillDefaultMasterData(entity);
        entity.setUpdateTime(LocalDateTime.now());
    }

    private boolean isProtectedIndustry(QuantSecurityEntity entity) {
        if (entity == null || StringUtils.isBlank(entity.getIndustrySource())) return false;
        return "MANUAL".equalsIgnoreCase(entity.getIndustrySource())
                || "ZHITU".equalsIgnoreCase(entity.getIndustrySource());
    }

    private boolean isValidIndustry(String industryName) {
        String value = StringUtils.trimToEmpty(industryName);
        return StringUtils.isNotBlank(value) && !java.util.Arrays.asList(
                "其他", "其它", "未知", "待补充", "行业待补充", "未分类", "暂无"
        ).contains(value);
    }

    private QuantSecuritySyncTaskEntity createTask(String taskType) {
        QuantSecuritySyncTaskEntity task = new QuantSecuritySyncTaskEntity();
        task.setTaskType(taskType);
        task.setTaskStatus("RUNNING");
        task.setTotalCount(0);
        task.setCompletedCount(0);
        task.setInsertedCount(0);
        task.setUpdatedCount(0);
        task.setSkippedCount(0);
        task.setFailedCount(0);
        task.setMessage("标的主数据同步任务已创建");
        task.setStartTime(LocalDateTime.now());
        task.setCreateTime(LocalDateTime.now());
        task.setUpdateTime(LocalDateTime.now());
        taskDao.insert(task);
        return task;
    }

    private QuantSecuritySyncDetailEntity newDetail(QuantSecuritySyncTaskEntity task, TickFlowInstrumentDTO dto) {
        QuantSecuritySyncDetailEntity detail = new QuantSecuritySyncDetailEntity();
        detail.setTaskId(task.getTaskId());
        if (dto != null) {
            detail.setSymbol(dto.getSymbol());
            detail.setSecurityName(dto.getName());
            detail.setSecurityType(normalizeSecurityType(dto.getType()));
            detail.setMarket(dto.getExchange());
        }
        detail.setSyncAction("RUNNING");
        detail.setStartTime(LocalDateTime.now());
        detail.setCreateTime(LocalDateTime.now());
        return detail;
    }

    private void compare(List<String> fields, String field, Object before, Object after) {
        if (!Objects.equals(normalizeString(before), normalizeString(after))) {
            fields.add(field);
        }
    }

    private String normalizeString(Object value) {
        if (value == null) {
            return null;
        }
        String text = StringUtils.trimToNull(String.valueOf(value));
        return text == null ? null : text;
    }

    private BigDecimal normalizeDecimal(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros();
    }

    private String normalizeSecurityType(String sourceType) {
        String type = StringUtils.defaultIfBlank(sourceType, "OTHER").toUpperCase(Locale.ROOT);
        if ("CBOND".equals(type) || "BOND".equals(type)) {
            return "CONVERTIBLE_BOND";
        }
        return type;
    }

    private int value(Integer value) {
        return value == null ? 0 : value;
    }

    private String truncate(String text, int maxLength) {
        return StringUtils.abbreviate(StringUtils.defaultString(text), maxLength);
    }

    private void notifyIfFailed(QuantSecuritySyncTaskEntity task, boolean relatedDataFailed) {
        if (value(task.getFailedCount()) <= 0 && !relatedDataFailed) {
            return;
        }
        try {
            String content = opsNotificationService.htmlLine("任务ID", task.getTaskId())
                    + opsNotificationService.htmlLine("任务状态", task.getTaskStatus())
                    + opsNotificationService.htmlLine("数据源", task.getSourceSummary())
                    + opsNotificationService.htmlLine("新增/更新/跳过/失败", value(task.getInsertedCount()) + "/"
                    + value(task.getUpdatedCount()) + "/" + value(task.getSkippedCount()) + "/" + value(task.getFailedCount()))
                    + opsNotificationService.htmlLine("说明", task.getMessage());
            opsNotificationService.notifyAdmin("SECURITY_SYNC_FAILED", "WARN",
                    "衡策量化：标的主数据同步存在失败", content,
                    "security-sync-failed:" + task.getTaskId());
        } catch (RuntimeException exception) {
            log.warn("标的主数据同步失败通知发送异常：{}", exception.getMessage());
        }
    }}
