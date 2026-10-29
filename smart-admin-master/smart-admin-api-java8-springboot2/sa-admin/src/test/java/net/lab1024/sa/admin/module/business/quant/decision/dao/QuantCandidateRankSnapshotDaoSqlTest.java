package net.lab1024.sa.admin.module.business.quant.decision.dao;

import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantCandidateRankSnapshotDaoSqlTest {

    @Test
    void pendingOutcomeQueryMustFollowDedicatedIndexOrder() throws Exception {
        Method method = QuantCandidateRankSnapshotDao.class.getMethod(
                "selectPendingOutcomes", java.time.LocalDate.class, int.class);
        String sql = String.join(" ", Arrays.asList(method.getAnnotation(Select.class).value()));

        assertTrue(sql.contains("outcome_status IN ('PENDING', 'PARTIAL')"));
        assertTrue(sql.contains("ORDER BY outcome_status, outcome_update_time, quote_date, snapshot_id"));
        assertFalse(sql.contains("COALESCE(outcome_update_time"));
        assertFalse(sql.contains("forward_5_return_pct IS NULL OR"));
    }
}
