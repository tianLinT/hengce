package net.lab1024.sa.admin.module.business.quant.market.service;

import com.alibaba.fastjson.JSON;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantPatternSampleMemberDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantPatternSampleTaskDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternSampleMemberEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternSampleTaskEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternAnalysisForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternManualReviewSaveForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternSamplePreviewVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternSampleTaskStatusVO;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.PreDestroy;
import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/** 行业均衡形态研判验证任务，自动样本与人工留痕分开。 */
@Slf4j
@Service
public class QuantPatternStratifiedSampleService {
    public static final String REVIEW_SOURCE = "AUTO_STRATIFIED_SAMPLE";
    private static final String DEFAULT_RULE_VERSION = "INDUSTRY_BALANCE_V1";
    private static final int DEFAULT_TARGET = 30;

    @Resource private QuantSecurityDao securityDao;
    @Resource private QuantPatternSampleTaskDao taskDao;
    @Resource private QuantPatternSampleMemberDao memberDao;
    @Resource private QuantPatternAnalysisService patternAnalysisService;
    @Resource private QuantPatternManualReviewService manualReviewService;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "quant-pattern-stratified-sample");
        thread.setDaemon(true);
        return thread;
    });
    private final List<QuantPatternSampleMemberEntity> queue = new ArrayList<>();
    private volatile QuantPatternSampleTaskEntity currentTask;
    private volatile boolean pauseRequested;
    private volatile boolean paused;

    @PostConstruct
    public void recoverInterruptedTasks() {
        try {
            int recovered = taskDao.markInterruptedTasksPaused("服务重启，任务已暂停；可从未处理标的继续执行");
            if (recovered > 0) log.warn("服务启动时将{}个行业均衡样本任务恢复为可继续状态", recovered);
        } catch (RuntimeException exception) {
            log.warn("恢复行业均衡样本中断任务失败：{}", exception.getMessage());
        }
    }

    public ResponseDTO<QuantPatternSamplePreviewVO> preview(Integer targetCount, LocalDate sampleDate, String ruleVersion) {
        int target = safeTarget(targetCount);
        String rule = StringUtils.defaultIfBlank(ruleVersion, DEFAULT_RULE_VERSION);
        LocalDate date = sampleDate == null ? LocalDate.now() : sampleDate;
        long seed = seed(date, rule);
        List<QuantSecurityEntity> candidates = candidates();
        Map<String, List<QuantSecurityEntity>> groups = group(candidates);
        List<QuantPatternSampleMemberEntity> selected = selectMembers(groups, target, seed, null);
        QuantPatternSamplePreviewVO vo = new QuantPatternSamplePreviewVO();
        vo.setCandidateCount(candidates.size());
        vo.setIndustryCount(groups.size());
        vo.setTargetCount(selected.size());
        vo.setRuleVersion(rule);
        vo.setRandomSeed(seed);
        for (Map.Entry<String, List<QuantSecurityEntity>> entry : groups.entrySet()) {
            QuantPatternSamplePreviewVO.IndustryCount item = new QuantPatternSamplePreviewVO.IndustryCount();
            item.setIndustryName(entry.getKey());
            item.setCandidateCount(entry.getValue().size());
            int selectedCount = 0;
            for (QuantPatternSampleMemberEntity member : selected) {
                if (StringUtils.equals(entry.getKey(), member.getIndustryName())) selectedCount++;
            }
            item.setSelectedCount(selectedCount);
            vo.getIndustries().add(item);
        }
        return ResponseDTO.ok(vo);
    }

    public synchronized ResponseDTO<String> start(Integer targetCount, LocalDate sampleDate, String ruleVersion) {
        if (running.get()) return ResponseDTO.userErrorParam("行业均衡样本任务正在执行中，请勿重复启动");
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) return ResponseDTO.userErrorParam("未获取到登录用户，无法启动样本任务");
        int target = safeTarget(targetCount);
        String rule = StringUtils.defaultIfBlank(ruleVersion, DEFAULT_RULE_VERSION);
        LocalDate date = sampleDate == null ? LocalDate.now() : sampleDate;
        long seed = seed(date, rule);
        List<QuantSecurityEntity> candidates = candidates();
        List<QuantPatternSampleMemberEntity> selected = selectMembers(group(candidates), target, seed, null);
        if (selected.isEmpty()) return ResponseDTO.userErrorParam("没有可用于形态验证的行业均衡样本，请先补齐行业和日K数据");
        LocalDateTime now = LocalDateTime.now();
        QuantPatternSampleTaskEntity task = new QuantPatternSampleTaskEntity();
        task.setEmployeeId(employeeId);
        task.setSampleDate(date);
        task.setRuleVersion(rule);
        task.setRandomSeed(seed);
        task.setTargetCount(target);
        task.setTotalCount(selected.size());
        task.setProcessedCount(0);
        task.setSuccessCount(0);
        task.setFailedCount(0);
        task.setSkippedCount(0);
        task.setTaskStatus("CREATED");
        task.setConfigJson(JSON.toJSONString(Collections.singletonMap("securityType", "STOCK")));
        task.setCreateTime(now);
        task.setUpdateTime(now);
        try {
            taskDao.insert(task);
            for (QuantPatternSampleMemberEntity member : selected) {
                member.setTaskId(task.getTaskId());
                member.setMemberStatus("PENDING");
                member.setCreateTime(now);
                member.setUpdateTime(now);
            }
            memberDao.insertBatch(selected);
        } catch (RuntimeException exception) {
            return ResponseDTO.userErrorParam("样本任务表不可用，请先执行20261010_quant_pattern_sample_task.sql：" + exception.getMessage());
        }
        currentTask = task;
        queue.clear();
        queue.addAll(selected);
        pauseRequested = false;
        paused = false;
        submit(false);
        return ResponseDTO.ok("已启动行业均衡形态样本任务，共" + selected.size() + "只，单线程执行并自动保存T+5/T+10/T+20留痕");
    }

    public synchronized ResponseDTO<String> pause() {
        if (!running.get()) return ResponseDTO.userErrorParam("当前没有正在执行的行业均衡样本任务");
        pauseRequested = true;
        if (currentTask != null) currentTask.setMessage("正在完成当前标的，随后暂停");
        return ResponseDTO.ok("已请求暂停，当前标的完成后生效");
    }

    public synchronized ResponseDTO<String> resume() {
        if (running.get() || currentTask == null
                || !(paused || "PAUSED".equalsIgnoreCase(currentTask.getTaskStatus()))) {
            return ResponseDTO.userErrorParam("当前没有可继续的暂停任务");
        }
        List<QuantPatternSampleMemberEntity> pending = memberDao.selectPendingByTask(currentTask.getTaskId());
        if (pending == null || pending.isEmpty()) return ResponseDTO.userErrorParam("暂停任务没有待处理标的");
        queue.clear();
        queue.addAll(pending);
        paused = true;
        submit(true);
        return ResponseDTO.ok("行业均衡样本任务已继续");
    }

    public synchronized ResponseDTO<String> retryFailed() {
        if (running.get() || currentTask == null) return ResponseDTO.userErrorParam("当前没有可重试的样本任务");
        List<QuantPatternSampleMemberEntity> failed = memberDao.selectFailedByTask(currentTask.getTaskId());
        if (failed.isEmpty()) return ResponseDTO.userErrorParam("当前没有失败样本可重试");
        for (QuantPatternSampleMemberEntity member : failed) {
            member.setMemberStatus("PENDING");
            member.setFailureReason(null);
            member.setUpdateTime(LocalDateTime.now());
            memberDao.updateResult(member);
        }
        queue.clear();
        queue.addAll(failed);
        currentTask.setProcessedCount(Math.max(0, currentTask.getTotalCount() - currentTask.getSuccessCount()));
        currentTask.setFailedCount(0);
        currentTask.setTaskStatus("RETRYING");
        currentTask.setFinishTime(null);
        submit(false);
        return ResponseDTO.ok("已重新加入" + failed.size() + "只失败样本");
    }

    public QuantPatternSampleTaskStatusVO status() {
        QuantPatternSampleTaskStatusVO vo = new QuantPatternSampleTaskStatusVO();
        QuantPatternSampleTaskEntity task = currentTask;
        if (task == null) {
            Long employeeId = AdminRequestUtil.getRequestUserId();
            if (employeeId != null) {
                try {
                    List<QuantPatternSampleTaskEntity> history = taskDao.selectByEmployee(employeeId, 1);
                    if (!history.isEmpty()) {
                        task = history.get(0);
                        currentTask = task;
                    }
                } catch (RuntimeException exception) {
                    log.debug("读取行业均衡样本历史状态失败：{}", exception.getMessage());
                }
            }
        }
        if (task == null) {
            vo.setRunning(false);
            vo.setPaused(false);
            vo.setTaskStatus("IDLE");
            vo.setMessage("尚未执行行业均衡样本任务");
            return vo;
        }
        copyStatus(vo, task);
        boolean persistedPaused = "PAUSED".equalsIgnoreCase(task.getTaskStatus());
        if (persistedPaused) paused = true;
        vo.setRunning(running.get());
        vo.setPaused(paused || persistedPaused);
        vo.setCanResume((paused || persistedPaused) && !running.get());
        vo.setCanRetry(!running.get() && task.getFailedCount() != null && task.getFailedCount() > 0);
        return vo;
    }

    public List<QuantPatternSampleTaskEntity> tasks(int limit) {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        return employeeId == null ? Collections.emptyList() : taskDao.selectByEmployee(employeeId, Math.max(1, Math.min(limit, 100)));
    }

    public List<QuantPatternSampleMemberEntity> members(Long taskId) {
        return taskId == null ? Collections.emptyList() : memberDao.selectByTask(taskId);
    }

    private void submit(boolean resuming) {
        if (!running.compareAndSet(false, true)) return;
        pauseRequested = false;
        paused = false;
        if (currentTask != null) {
            currentTask.setTaskStatus(resuming ? "RUNNING" : "RUNNING");
            currentTask.setStartTime(currentTask.getStartTime() == null ? LocalDateTime.now() : currentTask.getStartTime());
            currentTask.setMessage(resuming ? "任务已继续" : "任务已启动");
            persistTask();
        }
        executor.submit(this::execute);
    }

    private void execute() {
        try {
            for (QuantPatternSampleMemberEntity member : queue) {
                if (pauseRequested) break;
                if (!"PENDING".equals(member.getMemberStatus())) continue;
                if (currentTask != null) {
                    currentTask.setCurrentSymbol(member.getSymbol());
                    currentTask.setMessage("正在研判 " + member.getSymbol());
                }
                try {
                    processOne(member);
                    member.setMemberStatus("SUCCESS");
                    if (currentTask != null) currentTask.setSuccessCount(currentTask.getSuccessCount() + 1);
                } catch (RuntimeException exception) {
                    String error = StringUtils.abbreviate(StringUtils.defaultIfBlank(exception.getMessage(), exception.getClass().getSimpleName()), 900);
                    member.setMemberStatus("FAILED");
                    member.setFailureReason(error);
                    if (currentTask != null) {
                        currentTask.setFailedCount(currentTask.getFailedCount() + 1);
                        currentTask.setLastError(error);
                    }
                    log.warn("行业均衡样本研判失败 {}：{}", member.getSymbol(), error);
                } finally {
                    member.setUpdateTime(LocalDateTime.now());
                    try {
                        memberDao.updateResult(member);
                    } catch (RuntimeException persistException) {
                        // 单个成员状态写回失败也不能中断后续样本；任务状态会保留最后错误。
                        log.warn("写回行业均衡样本状态失败 {}：{}", member.getSymbol(), persistException.getMessage());
                        if (currentTask != null) currentTask.setLastError(StringUtils.abbreviate(persistException.getMessage(), 900));
                    }
                    if (currentTask != null) {
                        currentTask.setProcessedCount(currentTask.getProcessedCount() + 1);
                        currentTask.setUpdateTime(LocalDateTime.now());
                        persistTask();
                    }
                }
            }
            if (currentTask != null) {
                currentTask.setCurrentSymbol(null);
                if (pauseRequested && currentTask.getProcessedCount() < currentTask.getTotalCount()) {
                    paused = true;
                    currentTask.setTaskStatus("PAUSED");
                    currentTask.setMessage("任务已暂停，可继续执行");
                } else {
                    currentTask.setTaskStatus(currentTask.getFailedCount() > 0 ? "PARTIAL_SUCCESS" : "SUCCESS");
                    currentTask.setMessage("行业均衡样本任务完成：成功" + currentTask.getSuccessCount() + "，失败" + currentTask.getFailedCount());
                    currentTask.setFinishTime(LocalDateTime.now());
                }
                persistTask();
            }
        } finally {
            running.set(false);
        }
    }

    private void processOne(QuantPatternSampleMemberEntity member) {
        QuantPatternAnalysisForm analysisForm = new QuantPatternAnalysisForm();
        analysisForm.setSecurityId(member.getSecurityId());
        analysisForm.setAdjustType("forward");
        analysisForm.setPeriod("day");
        analysisForm.setCount(600);
        Long employeeId = currentTask.getEmployeeId();
        QuantPatternAnalysisVO analysis = patternAnalysisService.analyze(analysisForm, employeeId).getData();
        if (analysis == null) throw new IllegalStateException("形态研判结果为空");
        QuantPatternManualReviewSaveForm saveForm = new QuantPatternManualReviewSaveForm();
        saveForm.setSecurityId(member.getSecurityId());
        saveForm.setSymbol(member.getSymbol());
        saveForm.setSecurityName(member.getSecurityName());
        saveForm.setSecurityType("STOCK");
        saveForm.setPeriod("day");
        saveForm.setAdjustType("forward");
        saveForm.setAnalysisDate(analysis.getLatestTradeDate());
        saveForm.setReviewAction("TRACK");
        saveForm.setReviewNote("行业均衡自动样本：" + member.getIndustryName());
        saveForm.setAnalysis(analysis);
        net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternManualReviewVO saved =
                manualReviewService.saveForEmployee(employeeId, saveForm, REVIEW_SOURCE,
                        currentTask.getTaskId(), member.getStrataKey()).getData();
        if (saved == null || !Boolean.TRUE.equals(saved.getStorageAvailable())) {
            throw new IllegalStateException("自动样本留痕保存失败");
        }
        member.setReviewId(saved.getReviewId());
    }

    private List<QuantSecurityEntity> candidates() {
        return securityDao.selectBacktestUniverse("STOCK").stream()
                .filter(item -> item != null && StringUtils.isNotBlank(item.getIndustryName()))
                .filter(item -> !StringUtils.containsIgnoreCase(StringUtils.defaultString(item.getSecurityName()), "ST"))
                .filter(item -> !isUnknownIndustry(item.getIndustryName()))
                .collect(Collectors.toList());
    }

    private Map<String, List<QuantSecurityEntity>> group(List<QuantSecurityEntity> candidates) {
        return candidates.stream().collect(Collectors.groupingBy(item -> item.getIndustryName().trim(), LinkedHashMap::new, Collectors.toList()));
    }

    private List<QuantPatternSampleMemberEntity> selectMembers(Map<String, List<QuantSecurityEntity>> groups,
            int target, long seed, List<QuantPatternSampleMemberEntity> ignored) {
        List<String> industries = new ArrayList<>(groups.keySet());
        industries.sort(String::compareTo);
        Map<String, List<QuantSecurityEntity>> shuffled = new LinkedHashMap<>();
        for (String industry : industries) {
            List<QuantSecurityEntity> values = new ArrayList<>(groups.get(industry));
            Collections.shuffle(values, new Random(seed ^ industry.hashCode()));
            shuffled.put(industry, values);
        }
        List<QuantPatternSampleMemberEntity> selected = new ArrayList<>();
        int round = 0;
        while (selected.size() < target) {
            boolean added = false;
            for (String industry : industries) {
                List<QuantSecurityEntity> values = shuffled.get(industry);
                if (round < values.size() && selected.size() < target) {
                    QuantSecurityEntity security = values.get(round);
                    QuantPatternSampleMemberEntity member = new QuantPatternSampleMemberEntity();
                    member.setSecurityId(security.getSecurityId());
                    member.setSymbol(security.getSymbol());
                    member.setSecurityName(security.getSecurityName());
                    member.setIndustryCode(security.getIndustryCode());
                    member.setIndustryName(industry);
                    member.setStrataKey(industry);
                    selected.add(member);
                    added = true;
                }
            }
            if (!added) break;
            round++;
        }
        return selected;
    }

    private void persistTask() {
        try {
            if (currentTask != null) taskDao.updateProgress(currentTask);
        } catch (RuntimeException exception) {
            log.warn("更新行业均衡样本任务进度失败：{}", exception.getMessage());
        }
    }

    private void copyStatus(QuantPatternSampleTaskStatusVO vo, QuantPatternSampleTaskEntity task) {
        vo.setTaskId(task.getTaskId()); vo.setTotalCount(task.getTotalCount()); vo.setProcessedCount(task.getProcessedCount());
        vo.setSuccessCount(task.getSuccessCount()); vo.setFailedCount(task.getFailedCount()); vo.setSkippedCount(task.getSkippedCount());
        vo.setTaskStatus(task.getTaskStatus()); vo.setCurrentSymbol(task.getCurrentSymbol()); vo.setMessage(task.getMessage());
        vo.setLastError(task.getLastError()); vo.setStartTime(task.getStartTime()); vo.setFinishTime(task.getFinishTime()); vo.setUpdateTime(task.getUpdateTime());
    }

    private int safeTarget(Integer target) { return Math.max(5, Math.min(target == null ? DEFAULT_TARGET : target, 200)); }
    private long seed(LocalDate date, String rule) { return (((long) date.toString().hashCode()) << 32) ^ rule.hashCode(); }
    private boolean isUnknownIndustry(String value) { String s = StringUtils.trimToEmpty(value); return s.isEmpty() || "其他".equals(s) || "其它".equals(s) || "未知".equals(s) || "未分类".equals(s) || "待补充".equals(s); }

    @PreDestroy
    public void shutdown() {
        if (running.get() && currentTask != null) {
            pauseRequested = true;
            paused = true;
            currentTask.setTaskStatus("PAUSED");
            currentTask.setCurrentSymbol(null);
            currentTask.setMessage("服务关闭，任务已暂停；重启后可继续执行");
            currentTask.setFinishTime(null);
            currentTask.setUpdateTime(LocalDateTime.now());
            persistTask();
        }
        executor.shutdownNow();
    }
}
