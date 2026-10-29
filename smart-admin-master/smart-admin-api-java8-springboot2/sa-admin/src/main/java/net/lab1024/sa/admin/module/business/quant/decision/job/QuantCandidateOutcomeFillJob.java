package net.lab1024.sa.admin.module.business.quant.decision.job;

import net.lab1024.sa.admin.module.business.quant.decision.service.QuantCandidateOutcomeService;
import net.lab1024.sa.base.module.support.job.core.SmartJob;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;

/** 日K同步后回填正式候选未来5/10/20个交易日的真实表现。 */
@Service
public class QuantCandidateOutcomeFillJob implements SmartJob {

    @Resource
    private QuantCandidateOutcomeService outcomeService;

    @Override
    public String run(String param) {
        int limit = QuantLongTaskLimits.outcomeFillLimit(param);
        return outcomeService.fillPending(limit).getMessage() + "；本批上限" + limit + "条";
    }
}
