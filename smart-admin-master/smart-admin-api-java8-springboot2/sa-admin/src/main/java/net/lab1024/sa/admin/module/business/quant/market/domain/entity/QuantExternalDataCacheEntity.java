package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 外部数据缓存实体，保存第三方接口原始响应、有效期和最近错误。
 */
@Data
@TableName("t_quant_external_data_cache")
public class QuantExternalDataCacheEntity {

    /**
     * 外部数据缓存主键。
     */
    @TableId(type = IdType.AUTO)
    private Long cacheId;
    /**
     * 外部数据提供方代码。
     */
    private String provider;
    /**
     * 缓存的数据类型。
     */
    private String dataType;
    /**
     * 证券主键。
     */
    private Long securityId;
    /**
     * 证券标准代码。
     */
    private String symbol;
    /**
     * 第三方接口原始响应JSON。
     */
    private String payloadJson;
    /**
     * 缓存数据获取时间。
     */
    private LocalDateTime fetchedAt;
    /**
     * 缓存失效时间。
     */
    private LocalDateTime expiresAt;
    /**
     * 最近一次刷新缓存时的错误信息。
     */
    private String lastError;
    /**
     * 记录最后更新时间。
     */
    private LocalDateTime updateTime;
}
