package net.lab1024.sa.admin.module.business.quant.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_monitor_report")
public class QuantMonitorReportEntity {
    @TableId(type = IdType.AUTO) private Long reportId;
    private Long employeeId;
    private String reportType;
    private LocalDate periodStart;
    private LocalDate periodEnd;
    private String overallStatus;
    private String summary;
    private String snapshotJson;
    private LocalDateTime createTime;
}
