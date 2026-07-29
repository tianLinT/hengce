package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 日K数据质量检查实体，保存完整性、重复值和异常值检测结果。
 */
@Data
@TableName("t_quant_data_quality")
public class QuantDataQualityEntity {
    /**
     * 数据质量检查记录主键。
     */
    @TableId(type = IdType.AUTO)
    private Long qualityId;
    /**
     * 证券主键。
     */
    private Long securityId;
    /**
     * K线复权类型，例如forward。
     */
    private String adjustType;
    /**
     * 实际存在的有效K线数量。
     */
    private Integer actualCount;
    /**
     * 根据交易日历计算的应有K线数量。
     */
    private Integer expectedCount;
    /**
     * 当前数据中的最早交易日期。
     */
    private LocalDate earliestDate;
    /**
     * 当前数据中的最新交易日期。
     */
    private LocalDate latestDate;
    /**
     * 根据交易日历推导的应有最新交易日期。
     */
    private LocalDate expectedLatestDate;
    /**
     * 缺失交易日数量。
     */
    private Integer missingCount;
    /**
     * 重复交易日记录数量。
     */
    private Integer duplicateCount;
    /**
     * 价格字段异常的记录数量。
     */
    private Integer abnormalPriceCount;
    /**
     * 成交量异常的记录数量。
     */
    private Integer abnormalVolumeCount;
    /**
     * 最大连续缺失交易日数量。
     */
    private Integer maxContinuousGap;
    /**
     * 质量状态，例如PASS、WARN或FAIL。
     */
    private String qualityStatus;
    /**
     * 质量问题原因汇总。
     */
    private String problemReason;
    /**
     * 本次检查使用的交易日历来源。
     */
    private String calendarSource;
    /**
     * 执行质量检查的时间。
     */
    private LocalDateTime checkTime;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 记录最后更新时间。
     */
    private LocalDateTime updateTime;
}
