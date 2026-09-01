package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 证券上市/ST状态的有效期历史，用于按历史交易日恢复可选股票池。 */
@Data
@TableName("t_quant_security_status_history")
public class QuantSecurityStatusHistoryEntity {
    @TableId(type = IdType.AUTO)
    private Long statusId;
    private Long securityId;
    private LocalDate effectiveStartDate;
    private LocalDate effectiveEndDate;
    private Boolean listedFlag;
    private Boolean stFlag;
    private String securityName;
    private String statusSource;
    private Boolean reliableFlag;
    private String statusNote;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
