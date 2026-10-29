package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.config.QuantMlLocalTrainingConfig;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantMlTrainingStatusVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantMlLocalTrainingServiceTest {

    private final QuantMlLocalTrainingService service = new QuantMlLocalTrainingService();

    @AfterEach
    void shutdown() {
        service.shutdown();
    }

    @Test
    void productionDefaultMustDisableLocalTraining() {
        QuantMlLocalTrainingConfig config = new QuantMlLocalTrainingConfig();
        ReflectionTestUtils.setField(service, "config", config);

        QuantMlTrainingStatusVO status = service.status();

        assertFalse(status.isEnabled());
        assertFalse(status.isAvailable());
        assertTrue(status.getUnavailableReason().contains("线上训练已关闭"));
        assertThrows(BusinessException.class,
                () -> service.start("RIDGE", LocalDate.of(2022, 1, 1), null));
    }

    @Test
    void enabledConsoleMustRejectUnknownModeBeforeStartingProcess() {
        QuantMlLocalTrainingConfig config = new QuantMlLocalTrainingConfig();
        config.setEnabled(true);
        ReflectionTestUtils.setField(service, "config", config);

        QuantMlTrainingStatusVO status = service.status();
        assertTrue(status.isAvailable());
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.start("ARBITRARY_COMMAND", LocalDate.of(2022, 1, 1), null));
        assertTrue(exception.getMessage().contains("只支持RIDGE"));
        assertFalse(service.status().isRunning());
    }

    @Test
    void windowsPowerShellMustResolveToExistingSystemExecutable() {
        QuantMlLocalTrainingConfig config = new QuantMlLocalTrainingConfig();
        config.setEnabled(true);
        ReflectionTestUtils.setField(service, "config", config);

        String executable = service.resolvePowerShell();

        assertTrue(Files.isRegularFile(Paths.get(executable)), executable);
    }

    @Test
    void trainingMustTerminateAndReportTimeoutAtConfiguredBoundary() throws Exception {
        ControlledTrainingService controlled = new ControlledTrainingService(40L);
        try {
            configure(controlled);
            controlled.start("RIDGE", LocalDate.of(2022, 1, 1), null);
            await(() -> controlled.process != null, 1000L);
            await(() -> !controlled.status().isRunning(), 2000L);

            QuantMlTrainingStatusVO status = controlled.status();
            assertEquals("TIMEOUT", status.getStatus());
            assertFalse(status.isSuccess());
            assertTrue(status.getMessage().contains("自动终止"));
            assertTrue(controlled.process.destroyed);
        } finally {
            controlled.shutdown();
        }
    }

    @Test
    void manualStopMustTerminateProcessAndRemainPaused() throws Exception {
        ControlledTrainingService controlled = new ControlledTrainingService(TimeUnit.MINUTES.toMillis(5));
        try {
            configure(controlled);
            controlled.start("RIDGE", LocalDate.of(2022, 1, 1), null);
            await(() -> controlled.process != null, 1000L);
            controlled.stop();
            await(() -> !controlled.status().isRunning(), 2000L);

            QuantMlTrainingStatusVO status = controlled.status();
            assertEquals("PAUSED", status.getStatus());
            assertTrue(status.getMessage().contains("手动停止"));
            assertTrue(controlled.process.destroyed);
        } finally {
            controlled.shutdown();
        }
    }

    @Test
    void serviceShutdownMustTerminateProcessAndRemainPaused() throws Exception {
        ControlledTrainingService controlled = new ControlledTrainingService(TimeUnit.MINUTES.toMillis(5));
        configure(controlled);
        controlled.start("RIDGE", LocalDate.of(2022, 1, 1), null);
        await(() -> controlled.process != null, 1000L);

        controlled.shutdown();
        await(() -> !controlled.status().isRunning(), 2000L);

        QuantMlTrainingStatusVO status = controlled.status();
        assertEquals("PAUSED", status.getStatus());
        assertTrue(status.getMessage().contains("服务关闭"));
        assertTrue(controlled.process.destroyed);
    }

    private void configure(QuantMlLocalTrainingService target) {
        QuantMlLocalTrainingConfig config = new QuantMlLocalTrainingConfig();
        config.setEnabled(true);
        config.setProjectRoot(findProjectRoot().toString());
        config.setTerminationGraceSeconds(1);
        ReflectionTestUtils.setField(target, "config", config);
    }

    private Path findProjectRoot() {
        Path current = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
        for (int depth = 0; depth < 8 && current != null; depth++, current = current.getParent()) {
            if (Files.isRegularFile(current.resolve("tools/quant-ml/run-local-training.ps1"))) return current;
        }
        throw new IllegalStateException("test project root not found");
    }

    private void await(Condition condition, long timeoutMillis) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        while (!condition.matches() && System.nanoTime() < deadline) Thread.sleep(10L);
        assertTrue(condition.matches(), "condition not reached within " + timeoutMillis + "ms");
    }

    private interface Condition {
        boolean matches();
    }

    private static class ControlledTrainingService extends QuantMlLocalTrainingService {
        private final long runtimeMillis;
        private volatile BlockingProcess process;

        private ControlledTrainingService(long runtimeMillis) {
            this.runtimeMillis = runtimeMillis;
        }

        @Override
        void preflightPython(String python, boolean lightGbm, long deadlineNanos) {
            // Process behavior is isolated in these tests; no Python command is executed.
        }

        @Override
        Process launchTrainingProcess(List<String> command, Path projectRoot) {
            process = new BlockingProcess();
            return process;
        }

        @Override
        long maximumRuntimeMillis() {
            return runtimeMillis;
        }
    }

    private static class BlockingProcess extends Process {
        private final CountDownLatch completed = new CountDownLatch(1);
        private volatile boolean alive = true;
        private volatile boolean destroyed;

        @Override
        public OutputStream getOutputStream() {
            return new ByteArrayOutputStream();
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(new byte[0]);
        }

        @Override
        public InputStream getErrorStream() {
            return new ByteArrayInputStream(new byte[0]);
        }

        @Override
        public int waitFor() throws InterruptedException {
            completed.await();
            return 143;
        }

        @Override
        public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException {
            return completed.await(timeout, unit);
        }

        @Override
        public int exitValue() {
            if (alive) throw new IllegalThreadStateException("still running");
            return 143;
        }

        @Override
        public void destroy() {
            destroyed = true;
            alive = false;
            completed.countDown();
        }

        @Override
        public Process destroyForcibly() {
            destroy();
            return this;
        }

        @Override
        public boolean isAlive() {
            return alive;
        }
    }
}
