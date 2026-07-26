package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_quant_kline_sync_detail")
public class QuantKlineSyncDetailEntity {
    @TableId(type = IdType.AUTO)
    private Long detailId;
    private Long taskId;
    private Long securityId;
    private String symbol;
    private Integer requestCount;
    private Integer returnCount;
    private Integer writeCount;
    private String syncResult;
    private String errorMessage;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
    private LocalDateTime createTime;
}
