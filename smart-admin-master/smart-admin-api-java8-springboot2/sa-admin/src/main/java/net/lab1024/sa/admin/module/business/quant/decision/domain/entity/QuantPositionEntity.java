package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_position")
/**
 * 用户当前持仓实体。
 *
 * <p>保存实际持仓数量、成本和首次买入日期；市值与浮动盈亏由最新行情动态计算，不在本表固化。</p>
 */
public class QuantPositionEntity {

    /** 持仓记录主键。 */
    @TableId(type = IdType.AUTO)
    private Long positionId;
    /** 持仓所属用户ID。 */
    private Long employeeId;
    /** 关联的证券标的主键。 */
    private Long securityId;
    /** 当前持仓数量。 */
    private BigDecimal quantity;
    /** 当前可卖数量，用于反映A股T+1等限制。 */
    private BigDecimal availableQuantity;
    /** 持仓单位成本。 */
    private BigDecimal costPrice;
    /** 用户录入或系统计算的持仓本金。 */
    private BigDecimal positionAmount;
    /** 首次买入日期。 */
    private LocalDate firstBuyDate;
    /** 用户备注。 */
    private String remark;
    /** 软删除标记。 */
    private Boolean deletedFlag;
    /** 记录创建时间。 */
    private LocalDateTime createTime;
    /** 记录最后更新时间。 */
    private LocalDateTime updateTime;
}
