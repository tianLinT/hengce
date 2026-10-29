package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.config.QuantMlLocalTrainingConfig;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantMlTrainingStatusVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.io.FileSystemResource;
import org.springframework.stereotype.Service;

import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

/** 只在本地开发环境执行项目内固定训练脚本。 */
@Slf4j
@Service
public class QuantMlLocalTrainingService {

    public static final String MODE_RIDGE = "RIDGE";
    public static final String MODE_LIGHT_GBM_COMPARE = "LIGHTGBM_COMPARE";
    private static final String TRAINING_SCRIPT = "tools/quant-ml/run-local-training.ps1";

    @Resource
    private QuantMlLocalTrainingConfig config;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicReference<StopReason> stopReason = new AtomicReference<>(StopReason.NONE);
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "quant-ml-local-training");
        thread.setDaemon(true);
        return thread;
    });
    private final Deque<String> logs = new ArrayDeque<>();

    private volatile boolean success;
    private volatile String taskStatus = "IDLE";
    private volatile String mode;
    private volatile LocalDate startDate;
    private volatile LocalDate endDate;
    private volatile LocalDateTime startTime;
    private volatile LocalDateTime finishTime;
    private volatile Integer exitCode;
    private volatile String message = "尚未执行本地训练";
    private volatile Path artifactPath;
    private volatile String artifactType;
    private volatile boolean artifactImportable;
    private volatile String validationSummary;
    private volatile Process activeProcess;

    public QuantMlTrainingStatusVO status() {
        Availability availability = availability();
        QuantMlTrainingStatusVO result = new QuantMlTrainingStatusVO();
        result.setEnabled(config.isEnabled());
        result.setAvailable(availability.available);
        result.setUnavailableReason(availability.reason);
        result.setRunning(running.get());
        result.setSuccess(success);
        result.setStatus(taskStatus);
        result.setMaxRunMinutes(safeMaxRunMinutes());
        result.setMode(mode);
        result.setStartDate(startDate);
        result.setEndDate(endDate);
        result.setStartTime(startTime);
        result.setFinishTime(finishTime);
        result.setExitCode(exitCode);
        result.setMessage(message);
        result.setArtifactType(artifactType);
        result.setArtifactFileName(artifactPath == null ? null : artifactPath.getFileName().toString());
        result.setArtifactDownloadable(artifactPath != null && Files.isRegularFile(artifactPath));
        result.setArtifactImportable(artifactImportable);
        result.setValidationSummary(validationSummary);
        synchronized (logs) {
            result.setLogs(new ArrayList<>(logs));
        }
        return result;
    }

    public synchronized void start(String requestedMode, LocalDate requestedStart, LocalDate requestedEnd) {
        Availability availability = availability();
        if (!availability.available) throw new BusinessException(availability.reason);
        String normalizedMode = StringUtils.upperCase(StringUtils.trimToEmpty(requestedMode));
        if (!MODE_RIDGE.equals(normalizedMode) && !MODE_LIGHT_GBM_COMPARE.equals(normalizedMode)) {
            throw new BusinessException("训练模式只支持RIDGE或LIGHTGBM_COMPARE");
        }
        LocalDate safeStart = requestedStart == null ? LocalDate.of(2022, 1, 1) : requestedStart;
        LocalDate safeEnd = requestedEnd;
        if (safeEnd != null && safeStart.isAfter(safeEnd)) throw new BusinessException("训练开始日期不能晚于结束日期");
        if (safeEnd != null && safeEnd.isAfter(LocalDate.now())) throw new BusinessException("训练结束日期不能晚于今天");
        if (!running.compareAndSet(false, true)) throw new BusinessException("已有挑战者模型训练任务正在执行");

        mode = normalizedMode;
        startDate = safeStart;
        endDate = safeEnd;
        startTime = LocalDateTime.now();
        finishTime = null;
        exitCode = null;
        success = false;
        taskStatus = "RUNNING";
        stopReason.set(StopReason.NONE);
        message = "训练任务已启动";
        artifactPath = null;
        artifactType = null;
        artifactImportable = false;
        validationSummary = null;
        synchronized (logs) {
            logs.clear();
        }
        executor.submit(() -> execute(availability.projectRoot, normalizedMode, safeStart, safeEnd));
    }

    public synchronized void stop() {
        if (!running.get()) throw new BusinessException("当前没有正在执行的训练任务");
        stopReason.compareAndSet(StopReason.NONE, StopReason.MANUAL);
        taskStatus = "PAUSED";
        message = "正在停止训练任务";
        terminateProcess(activeProcess);
    }

    public FileSystemResource artifactResource() {
        Path current = artifactPath;
        if (current == null || !Files.isRegularFile(current)) throw new BusinessException("当前任务没有可下载制品");
        Path root = resolveProjectRoot();
        Path artifactRoot = root.resolve("artifacts/quant-ml").normalize();
        if (!current.toAbsolutePath().normalize().startsWith(artifactRoot.toAbsolutePath())) {
            throw new BusinessException("模型制品路径超出允许目录");
        }
        return new FileSystemResource(current.toFile());
    }

    private void execute(Path projectRoot, String trainingMode, LocalDate from, LocalDate to) {
        long startedMillis = System.currentTimeMillis();
        long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(maximumRuntimeMillis());
        try {
            throwIfStopped();
            String python = resolvePython(projectRoot);
            preflightPython(python, MODE_LIGHT_GBM_COMPARE.equals(trainingMode), deadlineNanos);
            throwIfStopped();
            Path script = projectRoot.resolve(TRAINING_SCRIPT).normalize();
            List<String> command = new ArrayList<>();
            command.add(resolvePowerShell());
            command.add("-NoProfile");
            command.add("-ExecutionPolicy");
            command.add("Bypass");
            command.add("-File");
            command.add(script.toString());
            command.add("-Mode");
            command.add(MODE_RIDGE.equals(trainingMode) ? "Ridge" : "LightGBMCompare");
            command.add("-StartDate");
            command.add(from.toString());
            if (to != null) {
                command.add("-EndDate");
                command.add(to.toString());
            }
            command.add("-PythonCommand");
            command.add(python);

            appendLog("启动固定训练脚本：" + trainingMode + "，区间 " + from + " 至 " + (to == null ? "最新可用交易日" : to));
            Process process = launchTrainingProcess(command, projectRoot);
            activeProcess = process;
            throwIfStopped();
            Thread outputReader = startOutputReader(process, null);
            if (!waitForProcess(process, deadlineNanos)) {
                stopReason.compareAndSet(StopReason.NONE, StopReason.TIMEOUT);
                taskStatus = "TIMEOUT";
                message = "训练超过最长运行时间" + safeMaxRunMinutes() + "分钟，已自动终止";
                appendLog(message);
                terminateProcess(process);
                joinOutputReader(outputReader);
                return;
            }
            joinOutputReader(outputReader);
            exitCode = safeExitCode(process);
            StopReason reason = stopReason.get();
            if (reason != StopReason.NONE) {
                markStopped(reason);
                return;
            }
            success = exitCode != null && exitCode == 0;
            if (success) {
                artifactPath = findLatestArtifact(projectRoot, trainingMode, startedMillis);
                inspectArtifact(trainingMode, artifactPath);
                taskStatus = "SUCCESS";
                message = artifactPath == null
                        ? "训练完成，但未发现本次生成的JSON文件"
                        : "训练完成：" + artifactPath.getFileName();
            } else {
                taskStatus = "FAILED";
                message = "训练失败，退出码：" + exitCode;
            }
        } catch (TrainingStoppedException ignored) {
            markStopped(stopReason.get());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            stopReason.compareAndSet(StopReason.NONE, StopReason.SHUTDOWN);
            markStopped(stopReason.get());
        } catch (Exception exception) {
            if (stopReason.get() != StopReason.NONE) {
                markStopped(stopReason.get());
            } else {
                success = false;
                taskStatus = "FAILED";
                message = "训练失败：" + StringUtils.defaultIfBlank(exception.getMessage(), exception.getClass().getSimpleName());
                appendLog(message);
                log.warn("local quant ml training failed", exception);
            }
        } finally {
            terminateProcess(activeProcess);
            activeProcess = null;
            finishTime = LocalDateTime.now();
            running.set(false);
        }
    }

    void preflightPython(String python, boolean lightGbm, long deadlineNanos) throws Exception {
        String imports = lightGbm ? "import numpy,pymysql,lightgbm" : "import numpy,pymysql";
        Process process = new ProcessBuilder(python, "-c", imports).redirectErrorStream(true).start();
        activeProcess = process;
        StringBuilder output = new StringBuilder();
        Thread outputReader = startOutputReader(process, output);
        if (!waitForProcess(process, deadlineNanos)) {
            stopReason.compareAndSet(StopReason.NONE, StopReason.TIMEOUT);
            terminateProcess(process);
            joinOutputReader(outputReader);
            throw new TrainingStoppedException();
        }
        joinOutputReader(outputReader);
        throwIfStopped();
        Integer code = safeExitCode(process);
        activeProcess = null;
        if (code == null || code != 0) {
            throw new BusinessException("本地Python训练依赖未安装，请先在tools/quant-ml执行pip install -r requirements.txt"
                    + (output.length() == 0 ? "" : "（" + StringUtils.abbreviate(output.toString().trim(), 180) + "）"));
        }
    }

    Process launchTrainingProcess(List<String> command, Path projectRoot) throws Exception {
        return new ProcessBuilder(command)
                .directory(projectRoot.toFile())
                .redirectErrorStream(true)
                .start();
    }

    long maximumRuntimeMillis() {
        return TimeUnit.MINUTES.toMillis(safeMaxRunMinutes());
    }

    private int safeMaxRunMinutes() {
        return Math.max(1, Math.min(config.getMaxRunMinutes(), 24 * 60));
    }

    private long remainingMillis(long deadlineNanos) {
        long remainingNanos = deadlineNanos - System.nanoTime();
        return Math.max(0L, TimeUnit.NANOSECONDS.toMillis(remainingNanos));
    }

    private boolean waitForProcess(Process process, long deadlineNanos) throws InterruptedException {
        long remaining = remainingMillis(deadlineNanos);
        return remaining > 0L && process.waitFor(remaining, TimeUnit.MILLISECONDS);
    }

    private Thread startOutputReader(Process process, StringBuilder capturedOutput) {
        Thread reader = new Thread(() -> {
            try (BufferedReader bufferedReader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = bufferedReader.readLine()) != null) {
                    if (capturedOutput == null) appendLog(line);
                    else capturedOutput.append(line).append(' ');
                }
            } catch (Exception exception) {
                if (stopReason.get() == StopReason.NONE) {
                    appendLog("训练日志读取中断：" + exception.getClass().getSimpleName());
                }
            }
        }, "quant-ml-process-output");
        reader.setDaemon(true);
        reader.start();
        return reader;
    }

    private void joinOutputReader(Thread reader) throws InterruptedException {
        if (reader == null) return;
        reader.join(TimeUnit.SECONDS.toMillis(Math.max(1, Math.min(config.getTerminationGraceSeconds(), 30))));
    }

    private Integer safeExitCode(Process process) {
        if (process == null || process.isAlive()) return null;
        try {
            return process.exitValue();
        } catch (IllegalThreadStateException ignored) {
            return null;
        }
    }

    private void throwIfStopped() {
        if (stopReason.get() != StopReason.NONE) throw new TrainingStoppedException();
    }

    private void markStopped(StopReason reason) {
        success = false;
        if (reason == StopReason.TIMEOUT) {
            taskStatus = "TIMEOUT";
            message = "训练超过最长运行时间" + safeMaxRunMinutes() + "分钟，已自动终止";
        } else {
            taskStatus = "PAUSED";
            message = reason == StopReason.SHUTDOWN ? "服务关闭，训练任务已暂停" : "训练任务已手动停止";
        }
        appendLog(message);
    }

    private void terminateProcess(Process process) {
        if (process == null || !process.isAlive()) return;
        process.destroy();
        try {
            long graceMillis = TimeUnit.SECONDS.toMillis(Math.max(1, Math.min(config.getTerminationGraceSeconds(), 30)));
            if (!process.waitFor(graceMillis, TimeUnit.MILLISECONDS) && process.isAlive()) process.destroyForcibly();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    private Path findLatestArtifact(Path projectRoot, String trainingMode, long startedMillis) throws Exception {
        Path outputDir = projectRoot.resolve("artifacts/quant-ml").normalize();
        if (!Files.isDirectory(outputDir)) return null;
        String prefix = MODE_RIDGE.equals(trainingMode) ? "ridge20_" : "ridge_lightgbm_";
        try (Stream<Path> stream = Files.list(outputDir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().startsWith(prefix))
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
                    .filter(path -> {
                        try {
                            return Files.getLastModifiedTime(path).toMillis() >= startedMillis - 1000L;
                        } catch (Exception ignored) {
                            return false;
                        }
                    })
                    .max(Comparator.comparingLong(path -> {
                        try {
                            return Files.getLastModifiedTime(path).toMillis();
                        } catch (Exception ignored) {
                            return 0L;
                        }
                    })).orElse(null);
        }
    }

    private void inspectArtifact(String trainingMode, Path path) {
        if (path == null) return;
        try {
            JSONObject root = JSON.parseObject(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
            if (MODE_RIDGE.equals(trainingMode)) {
                artifactType = "RIDGE_MODEL";
                JSONObject payload = JSON.parseObject(root.getString("payload"));
                JSONObject validation = payload == null ? null : payload.getJSONObject("validation");
                artifactImportable = validation != null && Boolean.TRUE.equals(validation.getBoolean("passed"));
                validationSummary = validation == null ? "制品缺少验证摘要"
                        : "窗口" + validation.getInteger("passed_window_count") + "/"
                        + validation.getInteger("complete_window_count")
                        + "，RankIC " + validation.getString("rank_ic")
                        + "，Top10%行业超额 " + validation.getString("top_decile_return")
                        + "，方向准确率 " + validation.getString("directional_accuracy")
                        + "，" + (artifactImportable ? "允许人工导入观察" : "未通过，禁止导入");
            } else {
                artifactType = "LIGHTGBM_REPORT";
                artifactImportable = false;
                JSONObject decision = root.getJSONObject("decision");
                validationSummary = decision == null ? "对照报告已生成"
                        : StringUtils.defaultIfBlank(decision.getString("status"), "对照报告已生成")
                        + "；该报告不能导入线上";
            }
        } catch (Exception exception) {
            artifactImportable = false;
            validationSummary = "结果文件解析失败：" + exception.getClass().getSimpleName();
        }
    }

    private Availability availability() {
        if (!config.isEnabled()) return Availability.unavailable("当前环境仅支持导入模型制品，线上训练已关闭");
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            return Availability.unavailable("本地训练控制台当前只支持Windows开发环境");
        }
        Path root;
        try {
            root = resolveProjectRoot();
        } catch (BusinessException exception) {
            return Availability.unavailable(exception.getMessage());
        }
        if (!Files.isRegularFile(root.resolve(TRAINING_SCRIPT))) {
            return Availability.unavailable("未找到固定训练脚本：" + TRAINING_SCRIPT);
        }
        try {
            resolvePowerShell();
        } catch (BusinessException exception) {
            return Availability.unavailable(exception.getMessage());
        }
        return Availability.available(root);
    }

    /**
     * Java进程可能由IDE、服务包装器或精简PATH启动，因此不能只依赖powershell.exe命令名。
     * 优先使用显式绝对路径，其次从Windows系统目录定位，最后才保留PATH命令作为兼容兜底。
     */
    String resolvePowerShell() {
        String configured = StringUtils.trimToEmpty(config.getPowershellCommand());
        if (looksLikePath(configured)) {
            Path configuredPath;
            try {
                configuredPath = Paths.get(configured).toAbsolutePath().normalize();
            } catch (Exception exception) {
                throw new BusinessException("PowerShell配置路径无效：" + configured);
            }
            if (!Files.isRegularFile(configuredPath)) {
                throw new BusinessException("未找到PowerShell，请检查quant.ml-local-training.powershell-command：" + configuredPath);
            }
            return configuredPath.toString();
        }

        Set<String> windowsRoots = new LinkedHashSet<>();
        addWindowsRoot(windowsRoots, System.getenv("SystemRoot"));
        addWindowsRoot(windowsRoots, System.getenv("WINDIR"));
        addWindowsRoot(windowsRoots, "C:/Windows");
        for (String root : windowsRoots) {
            Path candidate = Paths.get(root, "System32", "WindowsPowerShell", "v1.0", "powershell.exe")
                    .toAbsolutePath().normalize();
            if (Files.isRegularFile(candidate)) return candidate.toString();
        }

        if (StringUtils.isNotBlank(configured)) return configured;
        return "powershell.exe";
    }

    private boolean looksLikePath(String command) {
        if (StringUtils.isBlank(command)) return false;
        try {
            return Paths.get(command).isAbsolute() || command.contains("/") || command.indexOf(92) >= 0;
        } catch (Exception ignored) {
            return true;
        }
    }

    private void addWindowsRoot(Set<String> roots, String root) {
        if (StringUtils.isNotBlank(root)) roots.add(root.trim());
    }

    private Path resolveProjectRoot() {
        if (StringUtils.isNotBlank(config.getProjectRoot())) {
            Path configured = Paths.get(config.getProjectRoot());
            if (!configured.isAbsolute()) configured = Paths.get(System.getProperty("user.dir")).resolve(configured);
            return configured.toAbsolutePath().normalize();
        }
        Path current = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
        for (int depth = 0; depth < 7 && current != null; depth++, current = current.getParent()) {
            if (Files.isRegularFile(current.resolve(TRAINING_SCRIPT))) return current;
        }
        throw new BusinessException("无法定位项目根目录，可配置quant.ml-local-training.project-root");
    }

    private String resolvePython(Path projectRoot) {
        if (StringUtils.isNotBlank(config.getPythonCommand())) return config.getPythonCommand().trim();
        Path venvPython = projectRoot.resolve("tools/quant-ml/.venv/Scripts/python.exe").normalize();
        return Files.isRegularFile(venvPython) ? venvPython.toString() : "python";
    }

    private void appendLog(String line) {
        if (StringUtils.isBlank(line)) return;
        synchronized (logs) {
            logs.addLast(StringUtils.abbreviate(line, 1000));
            int maximum = Math.max(50, Math.min(config.getMaxLogLines(), 1000));
            while (logs.size() > maximum) logs.removeFirst();
        }
    }

    @PreDestroy
    public void shutdown() {
        if (running.get()) {
            stopReason.compareAndSet(StopReason.NONE, StopReason.SHUTDOWN);
            taskStatus = "PAUSED";
            message = "服务关闭，正在停止训练任务";
        }
        terminateProcess(activeProcess);
        executor.shutdownNow();
    }

    private enum StopReason {
        NONE,
        MANUAL,
        TIMEOUT,
        SHUTDOWN
    }

    private static class TrainingStoppedException extends RuntimeException {
    }

    private static class Availability {
        private final boolean available;
        private final String reason;
        private final Path projectRoot;

        private Availability(boolean available, String reason, Path projectRoot) {
            this.available = available;
            this.reason = reason;
            this.projectRoot = projectRoot;
        }

        private static Availability available(Path root) {
            return new Availability(true, "", root);
        }

        private static Availability unavailable(String reason) {
            return new Availability(false, reason, null);
        }
    }
}
