package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_external_api_usage")
public class QuantExternalApiUsageEntity {

    @TableId(type = IdType.AUTO)
    private Long usageId;
    private String provider;
    private LocalDate usageDate;
    private Integer requestCount;
    private LocalDateTime updateTime;
}
