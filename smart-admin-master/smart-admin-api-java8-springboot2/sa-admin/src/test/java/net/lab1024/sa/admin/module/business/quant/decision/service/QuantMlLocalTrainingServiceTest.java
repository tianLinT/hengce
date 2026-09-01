package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.config.QuantMlLocalTrainingConfig;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantMlTrainingStatusVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDate;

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
}
