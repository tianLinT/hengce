package net.lab1024.sa.admin.module.business.quant.monitor.service;

import net.lab1024.sa.admin.module.business.quant.monitor.dao.QuantSyncRecordDao;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantSyncRecordEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class QuantTaskRunRecorderTest {

    private QuantTaskRunRecorder recorder;
    private QuantSyncRecordDao dao;

    @BeforeEach
    void setUp() {
        recorder = new QuantTaskRunRecorder();
        dao = mock(QuantSyncRecordDao.class);
        ReflectionTestUtils.setField(recorder, "syncRecordDao", dao);
    }

    @Test
    void shouldPersistRunningAndFinalStatus() {
        doAnswer(invocation -> {
            QuantSyncRecordEntity entity = invocation.getArgument(0);
            entity.setSyncRecordId(7L);
            return 1;
        }).when(dao).insert(any());

        Long recordId = recorder.begin("CLOSE_CONFIRMATION", "开始");
        recorder.finish(recordId, "SUCCESS", 3, 3, 0, "完成");

        assertEquals(7L, recordId);
        ArgumentCaptor<QuantSyncRecordEntity> captor = ArgumentCaptor.forClass(QuantSyncRecordEntity.class);
        verify(dao).updateById(captor.capture());
        assertEquals("SUCCESS", captor.getValue().getSyncStatus());
        assertEquals(3, captor.getValue().getSuccessCount());
        assertEquals("完成", captor.getValue().getMessage());
    }

    @Test
    void storageFailureMustNotInterruptBusinessTask() {
        doThrow(new RuntimeException("table unavailable")).when(dao).insert(any());

        Long recordId = assertDoesNotThrow(() -> recorder.begin("CANDIDATE_FORWARD_FILL", "开始"));

        assertNull(recordId);
        assertDoesNotThrow(() -> recorder.finish(recordId, "FAILED", 0, 0, 1, "失败"));
    }

    @Test
    void finalStatusStorageFailureMustNotInterruptBusinessTask() {
        doThrow(new RuntimeException("table unavailable")).when(dao).updateById(any());

        assertDoesNotThrow(() -> recorder.finish(7L, "PARTIAL_SUCCESS", 10, 8, 2, "部分完成"));
    }
}
