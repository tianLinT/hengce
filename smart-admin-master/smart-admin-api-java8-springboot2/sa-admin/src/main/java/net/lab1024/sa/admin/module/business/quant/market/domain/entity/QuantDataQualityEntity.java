package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_data_quality")
public class QuantDataQualityEntity {
    @TableId(type = IdType.AUTO)
    private Long qualityId;
    private Long securityId;
    private String adjustType;
    private Integer actualCount;
    private Integer expectedCount;
    private LocalDate earliestDate;
    private LocalDate latestDate;
    private LocalDate expectedLatestDate;
    private Integer missingCount;
    private Integer duplicateCount;
    private Integer abnormalPriceCount;
    private Integer abnormalVolumeCount;
    private Integer maxContinuousGap;
    private String qualityStatus;
    private String problemReason;
    private String calendarSource;
    private LocalDateTime checkTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
