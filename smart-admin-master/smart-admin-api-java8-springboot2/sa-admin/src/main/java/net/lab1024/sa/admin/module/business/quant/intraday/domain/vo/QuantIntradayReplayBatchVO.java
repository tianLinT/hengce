package net.lab1024.sa.admin.module.business.quant.intraday.domain.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 分钟回放批量执行结果。 */
@Data
public class QuantIntradayReplayBatchVO {
    private Integer requestedCount;
    private Integer successCount;
    private Integer failedCount;
    private Integer skippedCount;
    private List<QuantIntradayReplayVO> successList = new ArrayList<>();
    private List<String> failureMessages = new ArrayList<>();
    private QuantIntradayReplayStatsVO stats;
}