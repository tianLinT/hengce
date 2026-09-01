package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantMlModelVersionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantMlInferenceServiceTest {

    @Mock
    private QuantMlModelVersionDao modelVersionDao;

    @InjectMocks
    private QuantMlInferenceService service;

    @Test
    void missingUpgradeTableMustNotBlockExistingCandidatePool() {
        when(modelVersionDao.selectLatestObserving()).thenThrow(new IllegalStateException("table does not exist"));
        QuantCandidateVO candidate = new QuantCandidateVO();
        candidate.setSecurityId(1L);
        candidate.setSecurityType("STOCK");

        QuantMlInferenceService.Result result = service.enrich(
                Collections.singletonList(candidate), Collections.emptyMap());

        assertFalse(result.isModelAvailable());
        assertFalse(result.isStorageAvailable());
        assertTrue(result.getNote().contains("P2增量SQL"));
    }

    @Test
    void noImportedModelIsAValidNonBlockingState() {
        when(modelVersionDao.selectLatestObserving()).thenReturn(null);
        QuantCandidateVO candidate = new QuantCandidateVO();
        candidate.setSecurityId(1L);
        candidate.setSecurityType("STOCK");

        QuantMlInferenceService.Result result = service.enrich(
                Collections.singletonList(candidate), Collections.emptyMap());

        assertFalse(result.isModelAvailable());
        assertTrue(result.isStorageAvailable());
    }
}
