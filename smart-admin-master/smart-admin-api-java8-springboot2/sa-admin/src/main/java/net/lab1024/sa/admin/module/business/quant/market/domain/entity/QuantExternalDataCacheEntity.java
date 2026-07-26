package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_quant_external_data_cache")
public class QuantExternalDataCacheEntity {

    @TableId(type = IdType.AUTO)
    private Long cacheId;
    private String provider;
    private String dataType;
    private Long securityId;
    private String symbol;
    private String payloadJson;
    private LocalDateTime fetchedAt;
    private LocalDateTime expiresAt;
    private String lastError;
    private LocalDateTime updateTime;
}
