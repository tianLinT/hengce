package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户K线画线快照。
 *
 * <p>同一用户、标的、图表模式、周期和复权方式仅保留一份最新快照。</p>
 */
@Data
@TableName("t_quant_kline_drawing")
public class QuantKlineDrawingEntity {

    @TableId(type = IdType.AUTO)
    private Long drawingId;

    private Long employeeId;

    private Long securityId;

    /** history/minute。 */
    private String chartMode;

    /** day/week/month/1/5/15/30/60 等。 */
    private String period;

    /** history 使用 forward/backward/none；minute 固定 realtime。 */
    private String adjustType;

    private Integer drawingCount;

    private Boolean lockedFlag;

    private Boolean hiddenFlag;

    /** 前端画线快照 JSON，包含 version、drawings、locked、hidden、updateTime。 */
    private String payloadJson;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}