package net.lab1024.sa.admin.module.business.quant.intraday.domain.vo;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayReplayDecisionEntity;

import java.util.ArrayList;
import java.util.List;

/** 回放批次的逐次决策明细；影子确认状态在查询时按原始分钟数据复算。 */
@Data
public class QuantIntradayReplayDetailVO {
    private QuantIntradayReplayVO summary;
    private List<QuantIntradayReplayDecisionEntity> decisions = new ArrayList<>();
    private Integer confirmedCount;
    private Integer rejectedCount;
    private Integer insufficientCount;
    private Integer unavailableCount;
    /** 明细接口最多返回的逐次记录数，避免异常大批次占满内存。 */
    private Integer totalDecisionCount;
    /** 当前响应实际返回的明细条数。 */
    private Integer returnedDecisionCount;
    private Boolean truncated;
    private Integer offset;
    private Integer limit;
    private Boolean hasMore;
    /** 存在后续数据时可直接用于下一次请求的offset。 */
    private Integer nextOffset;
    private String message;
}
