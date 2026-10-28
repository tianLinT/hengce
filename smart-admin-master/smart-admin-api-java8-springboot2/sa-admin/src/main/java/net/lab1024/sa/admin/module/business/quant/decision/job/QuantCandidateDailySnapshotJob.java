package net.lab1024.sa.admin.module.business.quant.decision.job;

import net.lab1024.sa.admin.module.business.quant.decision.domain.form.CandidateQueryForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidatePoolVO;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantCandidateService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.ZoneId;

/** 日K同步后以系统用户生成A股和ETF正式候选快照。 */
@Service
public class QuantCandidateDailySnapshotJob implements net.lab1024.sa.base.module.support.job.core.SmartJob {

    @Resource
    private QuantCandidateService candidateService;
    @Resource
    private QuantDataQualityService dataQualityService;

    @Override
    public String run(String param) {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        LocalDate completedDate = dataQualityService.latestCompletedTradingDate();
        if (!today.equals(completedDate)) {
            return "今日完整行情尚未就绪，暂停生成新候选并保留上一正式快照；最近完整行情日"
                    + (completedDate == null ? "--" : completedDate);
        }
        CandidatePoolVO stock = scan("STOCK");
        CandidatePoolVO etf = scan("ETF");
        return "每日正式候选快照完成：A股行情日" + date(stock)
                + "、入选" + count(stock) + "只；ETF行情日" + date(etf)
                + "、入选" + count(etf) + "只";
    }

    private CandidatePoolVO scan(String securityType) {
        CandidateQueryForm form = new CandidateQueryForm();
        form.setSecurityType(securityType);
        form.setMode("CLOSE");
        form.setMinScore(50);
        form.setLimit(20);
        ResponseDTO<CandidatePoolVO> response = candidateService.scanForSystem(form);
        if (response == null || !Boolean.TRUE.equals(response.getOk()) || response.getData() == null) {
            throw new IllegalStateException(securityType + "候选快照失败："
                    + (response == null ? "无响应" : response.getMsg()));
        }
        if (!Boolean.TRUE.equals(response.getData().getFullMarketComparable())) {
            throw new IllegalStateException(securityType + "行情覆盖不足90%，暂停正式候选快照");
        }
        if (!"AVAILABLE".equals(response.getData().getMultiHorizonEvidenceStatus())) {
            throw new IllegalStateException(securityType + "验证证据未达到正式排序门槛，暂停正式候选快照："
                    + response.getData().getMultiHorizonEvidenceNote());
        }
        return response.getData();
    }

    private String date(CandidatePoolVO pool) {
        return pool.getQuoteDate() == null ? "--" : pool.getQuoteDate().toString();
    }

    private int count(CandidatePoolVO pool) {
        return pool.getCandidates() == null ? 0 : pool.getCandidates().size();
    }
}
