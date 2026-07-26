package net.lab1024.sa.admin.module.business.quant.validation.domain.vo;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperAccountEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperFillEntity;
import net.lab1024.sa.admin.module.business.quant.validation.domain.entity.QuantLiveValidationAccountEntity;
import net.lab1024.sa.admin.module.business.quant.validation.domain.entity.QuantLiveValidationAuditEntity;

import java.util.ArrayList;
import java.util.List;

@Data
public class LiveValidationOverviewVO {
    private QuantLiveValidationAccountEntity account;
    private QuantPaperAccountEntity paperAccount;
    private LiveValidationSummaryVO summary = new LiveValidationSummaryVO();
    private List<LiveTradeComparisonVO> trades = new ArrayList<>();
    private List<LiveWeeklyComparisonVO> weeklyComparisons = new ArrayList<>();
    private List<QuantPaperFillEntity> paperFills = new ArrayList<>();
    private List<QuantLiveValidationAuditEntity> audits = new ArrayList<>();
}
