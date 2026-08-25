package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** K线画线快照返回值。 */
@Data
public class QuantKlineDrawingVO {

    private Long drawingId;

    private Long securityId;

    private String chartMode;

    private String period;

    private String adjustType;

    private Integer drawingCount;

    private Boolean lockedFlag;

    private Boolean hiddenFlag;

    private String payloadJson;

    private LocalDateTime updateTime;
}