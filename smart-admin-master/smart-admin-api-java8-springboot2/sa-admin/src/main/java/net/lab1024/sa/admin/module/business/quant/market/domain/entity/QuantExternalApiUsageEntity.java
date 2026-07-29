package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 外部数据接口用量实体，按数据提供方和日期统计请求次数。
 */
@Data
@TableName("t_quant_external_api_usage")
public class QuantExternalApiUsageEntity {

    /**
     * 接口用量记录主键。
     */
    @TableId(type = IdType.AUTO)
    private Long usageId;
    /**
     * 外部数据提供方代码。
     */
    private String provider;
    /**
     * 接口用量统计日期。
     */
    private LocalDate usageDate;
    /**
     * 向数据源请求的K线数量或接口调用次数。
     */
    private Integer requestCount;
    /**
     * 记录最后更新时间。
     */
    private LocalDateTime updateTime;
}
