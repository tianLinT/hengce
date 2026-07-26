package net.lab1024.sa.admin.module.business.quant.validation.service;

import cn.hutool.core.text.csv.CsvData;
import cn.hutool.core.text.csv.CsvReadConfig;
import cn.hutool.core.text.csv.CsvRow;
import cn.hutool.core.text.csv.CsvUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPaperAccountDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPaperFillDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperAccountEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperFillEntity;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.validation.dao.QuantLiveTradeDao;
import net.lab1024.sa.admin.module.business.quant.validation.dao.QuantLiveValidationAccountDao;
import net.lab1024.sa.admin.module.business.quant.validation.dao.QuantLiveValidationAuditDao;
import net.lab1024.sa.admin.module.business.quant.validation.domain.entity.QuantLiveTradeEntity;
import net.lab1024.sa.admin.module.business.quant.validation.domain.entity.QuantLiveValidationAccountEntity;
import net.lab1024.sa.admin.module.business.quant.validation.domain.entity.QuantLiveValidationAuditEntity;
import net.lab1024.sa.admin.module.business.quant.validation.domain.form.LiveTradeSaveForm;
import net.lab1024.sa.admin.module.business.quant.validation.domain.form.LiveTradeVoidForm;
import net.lab1024.sa.admin.module.business.quant.validation.domain.form.LiveValidationAccountSaveForm;
import net.lab1024.sa.admin.module.business.quant.validation.domain.vo.LiveTradeComparisonVO;
import net.lab1024.sa.admin.module.business.quant.validation.domain.vo.LiveTradeImportResultVO;
import net.lab1024.sa.admin.module.business.quant.validation.domain.vo.LiveValidationOverviewVO;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.annotation.Resource;
import java.io.StringReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class QuantLiveValidationService {

    private static final int MAX_IMPORT_ROWS = 1000;
    private static final long MAX_IMPORT_BYTES = 2 * 1024 * 1024L;
    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Resource private QuantLiveValidationAccountDao validationAccountDao;
    @Resource private QuantLiveTradeDao liveTradeDao;
    @Resource private QuantLiveValidationAuditDao auditDao;
    @Resource private QuantPaperAccountDao paperAccountDao;
    @Resource private QuantPaperFillDao paperFillDao;
    @Resource private QuantSecurityDao securityDao;
    @Resource private QuantLiveReconciliationEngine reconciliationEngine;

    public ResponseDTO<LiveValidationOverviewVO> overview() {
        Long employeeId = currentEmployeeId();
        QuantLiveValidationAccountEntity account = ownedValidationAccount(null, false);
        QuantPaperAccountEntity paperAccount = account == null
                ? ownedPaperAccount(null, false) : ownedPaperAccount(account.getPaperAccountId(), false);
        return ResponseDTO.ok(buildOverview(employeeId, account, paperAccount));
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<LiveValidationOverviewVO> saveAccount(LiveValidationAccountSaveForm form) {
        Long employeeId = currentEmployeeId();
        QuantPaperAccountEntity paperAccount = ownedPaperAccount(form.getPaperAccountId(), true);
        QuantLiveValidationAccountEntity account = ownedValidationAccount(null, false);
        boolean insert = account == null;
        if (insert && form.getCapitalStagePct() > 10) {
            return ResponseDTO.userErrorParam("首次小资金验证阶段不能高于10%");
        }
        if (!insert && "COMPLETED".equals(account.getAccountStatus()) && !"COMPLETED".equals(form.getAccountStatus())) {
            return ResponseDTO.userErrorParam("已完成的验证账户不能重新启用，请保留记录并另行评审");
        }
        if (!insert && !account.getPaperAccountId().equals(form.getPaperAccountId()) && countTrades(account.getValidationAccountId()) > 0) {
            return ResponseDTO.userErrorParam("已有真实成交后不能更换模拟对照账户");
        }
        if (!insert && form.getCapitalStagePct() > account.getCapitalStagePct()) {
            long stageDays = ChronoUnit.DAYS.between(account.getStageStartDate(), LocalDate.now()) + 1;
            if (stageDays < 30) return ResponseDTO.userErrorParam("当前资金阶段尚未连续运行30天，不能提高资金比例");
        }
        Integer oldStage = insert ? null : account.getCapitalStagePct();
        String oldStatus = insert ? null : account.getAccountStatus();
        if (insert) {
            account = new QuantLiveValidationAccountEntity();
            account.setEmployeeId(employeeId);
            account.setCreateTime(LocalDateTime.now());
            account.setStageStartDate(LocalDate.now());
        } else if (!form.getCapitalStagePct().equals(account.getCapitalStagePct())) {
            account.setStageStartDate(LocalDate.now());
        }
        account.setPaperAccountId(paperAccount.getAccountId());
        account.setAccountName(form.getAccountName().trim());
        account.setBrokerAlias(StringUtils.trimToNull(form.getBrokerAlias()));
        account.setInitialCapital(money(form.getInitialCapital()));
        account.setCapitalStagePct(form.getCapitalStagePct());
        account.setAccountStatus(form.getAccountStatus());
        account.setNote(StringUtils.trimToNull(form.getNote()));
        account.setUpdateTime(LocalDateTime.now());
        if (insert) validationAccountDao.insert(account); else validationAccountDao.updateById(account);
        audit(account, insert ? "CREATE_ACCOUNT" : "UPDATE_ACCOUNT", "ACCOUNT", account.getValidationAccountId(),
                "资金阶段" + valueLabel(oldStage) + "→" + form.getCapitalStagePct() + "%；状态"
                        + valueLabel(oldStatus) + "→" + form.getAccountStatus(), form.getOperationReason());
        return ResponseDTO.ok(buildOverview(employeeId, account, paperAccount));
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<LiveValidationOverviewVO> saveTrade(LiveTradeSaveForm form) {
        QuantLiveValidationAccountEntity account = ownedValidationAccount(form.getValidationAccountId(), true);
        saveTradeInternal(account, form, "MANUAL", null, false);
        QuantPaperAccountEntity paperAccount = ownedPaperAccount(account.getPaperAccountId(), true);
        return ResponseDTO.ok(buildOverview(account.getEmployeeId(), account, paperAccount));
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> voidTrade(LiveTradeVoidForm form) {
        QuantLiveTradeEntity trade = liveTradeDao.selectById(form.getLiveTradeId());
        QuantLiveValidationAccountEntity account = trade == null ? null : ownedValidationAccount(trade.getValidationAccountId(), false);
        if (trade == null || account == null || !trade.getEmployeeId().equals(currentEmployeeId())) {
            return ResponseDTO.userErrorParam("真实成交不存在或无权访问");
        }
        if ("VOIDED".equals(trade.getTradeStatus())) return ResponseDTO.userErrorParam("该真实成交已经作废");
        trade.setTradeStatus("VOIDED");
        trade.setVoidReason(form.getReason().trim());
        trade.setVoidTime(LocalDateTime.now());
        trade.setUpdateTime(LocalDateTime.now());
        liveTradeDao.updateById(trade);
        audit(account, "VOID_TRADE", "LIVE_TRADE", trade.getLiveTradeId(),
                trade.getSymbol() + " " + trade.getSide() + " " + trade.getQuantity() + "股", form.getReason());
        return ResponseDTO.ok();
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<LiveTradeImportResultVO> importCsv(Long validationAccountId, MultipartFile file) {
        QuantLiveValidationAccountEntity account = ownedValidationAccount(validationAccountId, true);
        if (file == null || file.isEmpty()) return ResponseDTO.userErrorParam("请选择CSV文件");
        if (file.getSize() > MAX_IMPORT_BYTES) return ResponseDTO.userErrorParam("CSV文件不能超过2MB");
        CsvData data;
        try {
            String content = new String(file.getBytes(), StandardCharsets.UTF_8);
            if (content.startsWith("\uFEFF")) content = content.substring(1);
            CsvReadConfig config = CsvReadConfig.defaultConfig().setContainsHeader(true)
                    .setSkipEmptyRows(true).setTrimField(true).setErrorOnDifferentFieldCount(true);
            data = CsvUtil.getReader(new StringReader(content), config).read();
        } catch (Exception ex) {
            throw new BusinessException("CSV读取失败，请使用系统模板并保存为UTF-8编码");
        }
        if (data.getRowCount() == 0) return ResponseDTO.userErrorParam("CSV没有成交数据");
        if (data.getRowCount() > MAX_IMPORT_ROWS) return ResponseDTO.userErrorParam("单次最多导入1000笔成交");
        String batchNo = "LIVE-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
        LiveTradeImportResultVO result = new LiveTradeImportResultVO();
        result.setImportBatchNo(batchNo);
        for (CsvRow row : data.getRows()) {
            try {
                LiveTradeSaveForm form = fromCsv(data, row, validationAccountId);
                if (StringUtils.isNotBlank(form.getExternalTradeId()) && existsExternalTrade(account.getEmployeeId(), form.getExternalTradeId())) {
                    result.setDuplicateCount(result.getDuplicateCount() + 1);
                    continue;
                }
                saveTradeInternal(account, form, "CSV", batchNo, true);
                result.setImportedCount(result.getImportedCount() + 1);
            } catch (RuntimeException ex) {
                throw new BusinessException("CSV第" + row.getOriginalLineNumber() + "行错误：" + ex.getMessage());
            }
        }
        result.getNotes().add("重复成交编号已跳过，其他任一行错误会回滚本批次全部新增记录");
        audit(account, "IMPORT_TRADES", "IMPORT_BATCH", null,
                "批次" + batchNo + "，导入" + result.getImportedCount() + "笔，跳过重复" + result.getDuplicateCount() + "笔", "用户上传真实成交CSV");
        return ResponseDTO.ok(result);
    }

    public byte[] csvTemplate() {
        String csv = "\uFEFF成交编号,模拟成交ID,证券代码,成交时间,方向,数量,价格,佣金,印花税,过户费,其他费用,备注\r\n"
                + "BROKER-20260727-001,,600000.SH,2026-07-27 09:35:00,买入,1000,10.020000,5.00,0,0.10,0,浦发银行示例\r\n";
        return csv.getBytes(StandardCharsets.UTF_8);
    }

    public byte[] exportCsv() {
        LiveValidationOverviewVO overview = overview().getData();
        StringBuilder csv = new StringBuilder("\uFEFF成交编号,证券代码,证券名称,成交时间,方向,数量,真实价格,真实费用,状态,模拟成交ID,模拟日期,模拟价格,价格偏差%,数量完成%,费率偏差%,日期偏差天数,备注\r\n");
        for (LiveTradeComparisonVO item : overview.getTrades()) {
            csv.append(cell(item.getExternalTradeId())).append(',').append(cell(item.getSymbol())).append(',')
                    .append(cell(item.getSecurityName())).append(',').append(cell(item.getTradeTime())).append(',')
                    .append(cell(item.getSide())).append(',').append(cell(item.getQuantity())).append(',')
                    .append(cell(item.getPrice())).append(',').append(cell(item.getTotalFee())).append(',')
                    .append(cell(item.getTradeStatus())).append(',').append(cell(item.getPaperFillId())).append(',')
                    .append(cell(item.getPaperTradeDate())).append(',').append(cell(item.getPaperPrice())).append(',')
                    .append(cell(item.getExecutionDeviationPct())).append(',').append(cell(item.getQuantityCompletionPct())).append(',')
                    .append(cell(item.getFeeRateDeviationPct())).append(',').append(cell(item.getTradeDateDeviationDays())).append(',')
                    .append(cell(item.getRemark())).append("\r\n");
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private QuantLiveTradeEntity saveTradeInternal(QuantLiveValidationAccountEntity account, LiveTradeSaveForm form,
                                                    String sourceType, String batchNo, boolean importing) {
        if (!"RUNNING".equals(account.getAccountStatus())) throw new BusinessException("验证账户不是运行中状态，不能录入真实成交");
        validateTrade(form);
        String externalTradeId = StringUtils.trimToNull(form.getExternalTradeId());
        if (!importing && externalTradeId != null && existsExternalTrade(account.getEmployeeId(), externalTradeId)) {
            throw new BusinessException("成交编号已存在，请勿重复录入");
        }
        QuantSecurityEntity security = findSecurity(form.getSymbol());
        QuantPaperFillEntity paperFill = resolvePaperFill(account, form.getPaperFillId(), security.getSymbol(), form.getSide(), form.getTradeTime().toLocalDate());
        QuantLiveTradeEntity trade = new QuantLiveTradeEntity();
        trade.setValidationAccountId(account.getValidationAccountId());
        trade.setEmployeeId(account.getEmployeeId());
        trade.setPaperFillId(paperFill == null ? null : paperFill.getFillId());
        trade.setSecurityId(security.getSecurityId());
        trade.setSymbol(security.getSymbol());
        trade.setSecurityName(security.getSecurityName());
        trade.setExternalTradeId(externalTradeId);
        trade.setTradeTime(form.getTradeTime());
        trade.setSide(form.getSide());
        trade.setQuantity(form.getQuantity().setScale(4, RoundingMode.HALF_UP));
        trade.setPrice(form.getPrice().setScale(6, RoundingMode.HALF_UP));
        trade.setAmount(money(form.getQuantity().multiply(form.getPrice())));
        trade.setCommission(money(form.getCommission()));
        trade.setStampDuty(money(form.getStampDuty()));
        trade.setTransferFee(money(form.getTransferFee()));
        trade.setOtherFee(money(form.getOtherFee()));
        trade.setTotalFee(money(value(form.getCommission()).add(value(form.getStampDuty()))
                .add(value(form.getTransferFee())).add(value(form.getOtherFee()))));
        trade.setSourceType(sourceType);
        trade.setImportBatchNo(batchNo);
        trade.setTradeStatus("ACTIVE");
        trade.setRemark(StringUtils.trimToNull(form.getRemark()));
        trade.setCreateTime(LocalDateTime.now());
        trade.setUpdateTime(LocalDateTime.now());
        liveTradeDao.insert(trade);
        if (!importing) audit(account, "ADD_TRADE", "LIVE_TRADE", trade.getLiveTradeId(),
                security.getSymbol() + " " + form.getSide() + " " + form.getQuantity() + "股", "手工录入真实成交");
        return trade;
    }

    private LiveValidationOverviewVO buildOverview(Long employeeId, QuantLiveValidationAccountEntity account,
                                                   QuantPaperAccountEntity paperAccount) {
        LiveValidationOverviewVO result = new LiveValidationOverviewVO();
        result.setAccount(account);
        result.setPaperAccount(paperAccount);
        if (paperAccount != null) {
            result.setPaperFills(paperFillDao.selectList(new LambdaQueryWrapper<QuantPaperFillEntity>()
                    .eq(QuantPaperFillEntity::getAccountId, paperAccount.getAccountId())
                    .orderByDesc(QuantPaperFillEntity::getTradeDate).orderByDesc(QuantPaperFillEntity::getFillId)));
        }
        if (account == null) return result;
        List<QuantLiveTradeEntity> trades = liveTradeDao.selectList(new LambdaQueryWrapper<QuantLiveTradeEntity>()
                .eq(QuantLiveTradeEntity::getEmployeeId, employeeId)
                .eq(QuantLiveTradeEntity::getValidationAccountId, account.getValidationAccountId())
                .orderByDesc(QuantLiveTradeEntity::getTradeTime).orderByDesc(QuantLiveTradeEntity::getLiveTradeId));
        Map<Long, QuantPaperFillEntity> paperMap = result.getPaperFills().stream()
                .collect(Collectors.toMap(QuantPaperFillEntity::getFillId, item -> item));
        List<LiveTradeComparisonVO> comparisons = trades.stream()
                .map(item -> reconciliationEngine.compare(item, paperMap.get(item.getPaperFillId()))).collect(Collectors.toList());
        result.setTrades(comparisons);
        result.setSummary(reconciliationEngine.summarize(account, comparisons));
        result.setWeeklyComparisons(reconciliationEngine.weekly(comparisons));
        result.setAudits(auditDao.selectList(new LambdaQueryWrapper<QuantLiveValidationAuditEntity>()
                .eq(QuantLiveValidationAuditEntity::getEmployeeId, employeeId)
                .eq(QuantLiveValidationAuditEntity::getValidationAccountId, account.getValidationAccountId())
                .orderByDesc(QuantLiveValidationAuditEntity::getAuditId).last("LIMIT 100")));
        return result;
    }

    private QuantPaperFillEntity resolvePaperFill(QuantLiveValidationAccountEntity account, Long requestedId,
                                                   String symbol, String side, LocalDate actualDate) {
        if (requestedId != null) {
            QuantPaperFillEntity fill = paperFillDao.selectById(requestedId);
            if (fill == null || !fill.getAccountId().equals(account.getPaperAccountId())) throw new BusinessException("模拟成交不存在或不属于对照账户");
            if (!symbol.equals(fill.getSymbol()) || !side.equals(fill.getSide())) throw new BusinessException("真实成交与模拟成交的证券或方向不一致");
            if (paperFillUsed(requestedId)) throw new BusinessException("该模拟成交已关联其他有效真实成交；多笔券商成交请先合并后录入");
            return fill;
        }
        List<QuantPaperFillEntity> candidates = paperFillDao.selectList(new LambdaQueryWrapper<QuantPaperFillEntity>()
                .eq(QuantPaperFillEntity::getAccountId, account.getPaperAccountId())
                .eq(QuantPaperFillEntity::getSymbol, symbol).eq(QuantPaperFillEntity::getSide, side));
        return candidates.stream().filter(item -> !paperFillUsed(item.getFillId()))
                .filter(item -> Math.abs(ChronoUnit.DAYS.between(item.getTradeDate(), actualDate)) <= 5)
                .min(Comparator.comparingLong(item -> Math.abs(ChronoUnit.DAYS.between(item.getTradeDate(), actualDate))))
                .orElse(null);
    }

    private LiveTradeSaveForm fromCsv(CsvData data, CsvRow row, Long accountId) {
        LiveTradeSaveForm form = new LiveTradeSaveForm();
        form.setValidationAccountId(accountId);
        form.setExternalTradeId(required(field(data, row, "成交编号", "externalTradeId"), "成交编号不能为空"));
        form.setPaperFillId(longValue(field(data, row, "模拟成交ID", "paperFillId")));
        form.setSymbol(required(field(data, row, "证券代码", "symbol"), "证券代码不能为空"));
        form.setTradeTime(parseDateTime(required(field(data, row, "成交时间", "tradeTime"), "成交时间不能为空")));
        form.setSide(parseSide(required(field(data, row, "方向", "side"), "方向不能为空")));
        form.setQuantity(decimal(field(data, row, "数量", "quantity"), "数量"));
        form.setPrice(decimal(field(data, row, "价格", "price"), "价格"));
        form.setCommission(optionalDecimal(field(data, row, "佣金", "commission")));
        form.setStampDuty(optionalDecimal(field(data, row, "印花税", "stampDuty")));
        form.setTransferFee(optionalDecimal(field(data, row, "过户费", "transferFee")));
        form.setOtherFee(optionalDecimal(field(data, row, "其他费用", "otherFee")));
        form.setRemark(field(data, row, "备注", "remark"));
        return form;
    }

    private String field(CsvData data, CsvRow row, String... aliases) {
        List<String> headers = data.getHeader();
        for (int i = 0; i < headers.size(); i++) {
            for (String alias : aliases) if (alias.equalsIgnoreCase(headers.get(i).trim())) return i < row.size() ? StringUtils.trimToNull(row.get(i)) : null;
        }
        return null;
    }

    private void validateTrade(LiveTradeSaveForm form) {
        if (form.getTradeTime() == null || form.getTradeTime().isAfter(LocalDateTime.now().plusMinutes(5))) throw new BusinessException("成交时间不能为空且不能晚于当前时间");
        if (!"BUY".equals(form.getSide()) && !"SELL".equals(form.getSide())) throw new BusinessException("方向只能为买入或卖出");
        if (form.getQuantity() == null || form.getQuantity().signum() <= 0) throw new BusinessException("成交数量必须大于0");
        if (form.getPrice() == null || form.getPrice().signum() <= 0) throw new BusinessException("成交价格必须大于0");
        if (value(form.getCommission()).signum() < 0 || value(form.getStampDuty()).signum() < 0
                || value(form.getTransferFee()).signum() < 0 || value(form.getOtherFee()).signum() < 0) throw new BusinessException("成交费用不能为负数");
    }

    private QuantSecurityEntity findSecurity(String input) {
        String symbol = input.trim().toUpperCase(Locale.ROOT);
        QuantSecurityEntity security = securityDao.selectOne(new LambdaQueryWrapper<QuantSecurityEntity>()
                .eq(QuantSecurityEntity::getDeletedFlag, false)
                .and(wrapper -> wrapper.eq(QuantSecurityEntity::getSymbol, symbol).or().eq(QuantSecurityEntity::getCode, symbol))
                .last("LIMIT 1"));
        if (security == null) throw new BusinessException("证券代码不存在，请先在标的中心同步证券");
        return security;
    }

    private QuantLiveValidationAccountEntity ownedValidationAccount(Long accountId, boolean required) {
        LambdaQueryWrapper<QuantLiveValidationAccountEntity> wrapper = new LambdaQueryWrapper<QuantLiveValidationAccountEntity>()
                .eq(QuantLiveValidationAccountEntity::getEmployeeId, currentEmployeeId());
        if (accountId != null) wrapper.eq(QuantLiveValidationAccountEntity::getValidationAccountId, accountId);
        QuantLiveValidationAccountEntity account = validationAccountDao.selectOne(wrapper.last("LIMIT 1"));
        if (account == null && required) throw new BusinessException("小资金验证账户不存在或无权访问");
        return account;
    }

    private QuantPaperAccountEntity ownedPaperAccount(Long accountId, boolean required) {
        LambdaQueryWrapper<QuantPaperAccountEntity> wrapper = new LambdaQueryWrapper<QuantPaperAccountEntity>()
                .eq(QuantPaperAccountEntity::getEmployeeId, currentEmployeeId());
        if (accountId != null) wrapper.eq(QuantPaperAccountEntity::getAccountId, accountId);
        QuantPaperAccountEntity account = paperAccountDao.selectOne(wrapper.last("LIMIT 1"));
        if (account == null && required) throw new BusinessException("请先创建当前用户的模拟账户");
        return account;
    }

    private boolean existsExternalTrade(Long employeeId, String externalTradeId) {
        return liveTradeDao.selectCount(new LambdaQueryWrapper<QuantLiveTradeEntity>()
                .eq(QuantLiveTradeEntity::getEmployeeId, employeeId)
                .eq(QuantLiveTradeEntity::getExternalTradeId, externalTradeId)) > 0;
    }

    private boolean paperFillUsed(Long paperFillId) {
        return liveTradeDao.selectCount(new LambdaQueryWrapper<QuantLiveTradeEntity>()
                .eq(QuantLiveTradeEntity::getEmployeeId, currentEmployeeId())
                .eq(QuantLiveTradeEntity::getPaperFillId, paperFillId)
                .eq(QuantLiveTradeEntity::getTradeStatus, "ACTIVE")) > 0;
    }

    private int countTrades(Long validationAccountId) {
        return liveTradeDao.selectCount(new LambdaQueryWrapper<QuantLiveTradeEntity>()
                .eq(QuantLiveTradeEntity::getValidationAccountId, validationAccountId)).intValue();
    }

    private void audit(QuantLiveValidationAccountEntity account, String operationType, String targetType,
                       Long targetId, String summary, String reason) {
        QuantLiveValidationAuditEntity audit = new QuantLiveValidationAuditEntity();
        audit.setEmployeeId(account.getEmployeeId());
        audit.setValidationAccountId(account.getValidationAccountId());
        audit.setOperationType(operationType);
        audit.setTargetType(targetType);
        audit.setTargetId(targetId);
        audit.setOperationSummary(summary);
        audit.setReason(reason);
        audit.setCreateTime(LocalDateTime.now());
        auditDao.insert(audit);
    }

    private LocalDateTime parseDateTime(String value) {
        String normalized = value.replace('/', '-').trim();
        if (normalized.length() == 10) normalized += " 15:00:00";
        try { return LocalDateTime.parse(normalized, DATE_TIME_FORMATTER); }
        catch (DateTimeParseException ex) { throw new BusinessException("成交时间格式应为yyyy-MM-dd HH:mm:ss"); }
    }

    private String parseSide(String value) {
        String side = value.trim().toUpperCase(Locale.ROOT);
        if ("买入".equals(value.trim())) return "BUY";
        if ("卖出".equals(value.trim())) return "SELL";
        if (!"BUY".equals(side) && !"SELL".equals(side)) throw new BusinessException("方向应为买入、卖出、BUY或SELL");
        return side;
    }

    private BigDecimal decimal(String value, String name) {
        if (StringUtils.isBlank(value)) throw new BusinessException(name + "不能为空");
        try { return new BigDecimal(value.replace(",", "")); }
        catch (NumberFormatException ex) { throw new BusinessException(name + "格式不正确"); }
    }

    private BigDecimal optionalDecimal(String value) {
        return StringUtils.isBlank(value) ? BigDecimal.ZERO : decimal(value, "费用");
    }

    private Long longValue(String value) {
        if (StringUtils.isBlank(value)) return null;
        try { return Long.valueOf(value); }
        catch (NumberFormatException ex) { throw new BusinessException("模拟成交ID格式不正确"); }
    }

    private String required(String value, String message) {
        if (StringUtils.isBlank(value)) throw new BusinessException(message);
        return value;
    }

    private String cell(Object value) {
        if (value == null) return "";
        String text = String.valueOf(value).replace("\"", "\"\"");
        return text.contains(",") || text.contains("\n") || text.contains("\"") ? "\"" + text + "\"" : text;
    }

    private BigDecimal value(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }
    private BigDecimal money(BigDecimal value) { return value(value).setScale(2, RoundingMode.HALF_UP); }
    private String valueLabel(Object value) { return value == null ? "--" : String.valueOf(value); }
    private Long currentEmployeeId() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) throw new BusinessException("无法获取当前登录用户");
        return employeeId;
    }
}
