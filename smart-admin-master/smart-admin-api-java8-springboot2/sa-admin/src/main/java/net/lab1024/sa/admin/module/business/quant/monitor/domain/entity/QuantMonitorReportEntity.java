package net.lab1024.sa.admin.module.business.quant.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 量化监控报告实体，保存周报或月报的状态摘要和指标快照。
 */
@Data
@TableName("t_quant_monitor_report")
public class QuantMonitorReportEntity {
    /**
     * 监控报告主键。
     */
    @TableId(type = IdType.AUTO)
    private Long reportId;
    /**
     * 记录所属用户ID。
     */
    private Long employeeId;
    /**
     * 报告周期类型，例如WEEKLY或MONTHLY。
     */
    private String reportType;
    /**
     * 报告统计周期开始日期。
     */
    private LocalDate periodStart;
    /**
     * 报告统计周期结束日期。
     */
    private LocalDate periodEnd;
    /**
     * 报告期总体健康状态。
     */
    private String overallStatus;
    /**
     * 报告期监控结论摘要。
     */
    private String summary;
    /**
     * 生成报告时各项监控指标的JSON快照。
     */
    private String snapshotJson;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
}
