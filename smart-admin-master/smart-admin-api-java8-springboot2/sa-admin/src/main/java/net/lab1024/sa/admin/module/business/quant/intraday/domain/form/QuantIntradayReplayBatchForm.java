package net.lab1024.sa.admin.module.business.quant.intraday.domain.form;

import lombok.Data;

import javax.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;

/** 多标的/多交易日分钟顺序回放表单，用于扩大样本和比较不同盘中参数版本。 */
@Data
public class QuantIntradayReplayBatchForm {
    @NotNull(message = "标的不能为空")
    private List<Long> securityIds;
    @NotNull(message = "开始日期不能为空")
    private LocalDate startDate;
    @NotNull(message = "结束日期不能为空")
    private LocalDate endDate;
    /** 为空时使用当前启用版本。 */
    private Long configId;
    /** 最大实际回放次数，防止一次请求误扫过大样本；默认20，上限80。 */
    private Integer maxRuns;
}