package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 日K同步任务明细实体，记录单个证券在批量任务中的请求和写入结果。
 */
@Data
@TableName("t_quant_kline_sync_detail")
public class QuantKlineSyncDetailEntity {
    /**
     * 同步明细主键。
     */
    @TableId(type = IdType.AUTO)
    private Long detailId;
    /**
     * 同步任务主键。
     */
    private Long taskId;
    /**
     * 证券主键。
     */
    private Long securityId;
    /**
     * 证券标准代码。
     */
    private String symbol;
    /**
     * 向数据源请求的K线数量或接口调用次数。
     */
    private Integer requestCount;
    /**
     * 数据源实际返回的K线数量。
     */
    private Integer returnCount;
    /**
     * 成功写入数据库的K线数量。
     */
    private Integer writeCount;
    /**
     * 单个标的同步结果，例如SUCCESS或FAILED。
     */
    private String syncResult;
    /**
     * 同步失败时的错误信息。
     */
    private String errorMessage;
    /** 根据失败类型生成的下一步处理建议，不落库，避免改变既有升级结构。 */
    @TableField(exist = false)
    private String retrySuggestion;
    /**
     * 任务或明细开始时间。
     */
    private LocalDateTime startTime;
    /**
     * 任务或明细结束时间。
     */
    private LocalDateTime finishTime;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
}
