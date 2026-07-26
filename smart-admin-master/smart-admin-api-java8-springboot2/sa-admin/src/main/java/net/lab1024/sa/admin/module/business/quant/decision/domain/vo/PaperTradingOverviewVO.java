package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperAccountEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperFillEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperLedgerEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperNavEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperOrderEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperPlanEntity;

import java.util.ArrayList;
import java.util.List;

@Data
public class PaperTradingOverviewVO {
    private QuantPaperAccountEntity account;
    private List<PaperPositionVO> positions = new ArrayList<>();
    private List<QuantPaperPlanEntity> plans = new ArrayList<>();
    private List<QuantPaperOrderEntity> orders = new ArrayList<>();
    private List<QuantPaperFillEntity> fills = new ArrayList<>();
    private List<QuantPaperLedgerEntity> ledger = new ArrayList<>();
    private List<QuantPaperNavEntity> nav = new ArrayList<>();
    private PaperDeviationVO deviation;
}
