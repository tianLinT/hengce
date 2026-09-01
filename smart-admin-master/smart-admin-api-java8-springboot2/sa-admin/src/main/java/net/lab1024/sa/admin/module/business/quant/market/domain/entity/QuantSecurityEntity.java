package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.math.BigDecimal;

@Data
@TableName("t_quant_security")
/**
 * 量化标的主数据，对应一只可研究或交易的股票、ETF等证券。
 *
 * <p>行情、策略、自选和持仓均通过 {@code securityId} 关联本表；
 * {@code symbol} 使用数据源统一代码，例如 {@code 600000.SH}。</p>
 */
public class QuantSecurityEntity {
    /** 标的主键。 */
    @TableId(type = IdType.AUTO)
    private Long securityId;
    /** 数据源统一证券代码，例如600000.SH。 */
    private String symbol;
    /** 不含交易所后缀的证券代码。 */
    private String code;
    /** 证券简称。 */
    private String securityName;
    /** 标的类型，例如STOCK、ETF。 */
    private String securityType;
    /** 所属交易所或市场，例如SH、SZ。 */
    private String market;
    /** 国家或地区代码。 */
    private String region;
    /** 行业代码或板块代码，来源可能是第三方行业分类或后续人工映射。 */
    private String industryCode;
    /** 所属行业名称，用于行业仓位、行业内分位和行业基准匹配。 */
    private String industryName;
    /** 相关概念，多个概念用逗号分隔。 */
    private String conceptNames;
    /** 风格标签，例如MAIN_BOARD、CHINEXT、STAR、BSE、ETF、CONVERTIBLE_BOND。 */
    private String styleTag;
    /** 行业来源，例如ZHITU、AKSHARE、EASTMONEY、FINANCIAL、MANUAL、RULE。 */
    private String industrySource;
    /** 行业/风格最近补齐时间。 */
    private LocalDateTime industryUpdateTime;
    /** 上市日期。 */
    private LocalDate listingDate;
    /** 是否仍处于上市状态。 */
    private Boolean listedFlag;
    /** 软删除标记，true表示业务不可见。 */
    private Boolean deletedFlag;
    /** 是否已成功执行过完整前复权日K同步。 */
    private Boolean fullKlineSyncedFlag;
    /** 最近一次完整日K同步完成时间。 */
    private LocalDateTime fullKlineSyncTime;
    /** 最近一次成功完整同步所请求的日K根数。 */
    private Integer fullKlineSyncCount;
    /** 可转债正股代码，例如000422.SZ。 */
    private String underlyingCode;
    /** 可转债正股简称。 */
    private String underlyingName;
    /** 可转债转股价。 */
    private BigDecimal conversionPrice;
    /** 可转债到期日。 */
    private LocalDate maturityDate;
    /** 强赎/赎回状态等可转债特殊状态。 */
    private String redemptionStatus;
    /** 可转债强赎状态最近一次成功同步时间。 */
    private LocalDateTime redemptionStatusUpdateTime;
    /** 主数据覆盖状态：AVAILABLE/PARTIAL/NO_COVERAGE/PENDING。 */
    private String masterDataStatus;
    /** 主数据覆盖说明或最近异常原因。 */
    private String masterDataMessage;
    /** 主数据最近补齐/同步时间。 */
    private LocalDateTime masterDataUpdateTime;
    /** 是否允许当日回转；股票固定为false，ETF按产品能力配置。 */
    private Boolean t0AllowedFlag;
    /** 记录创建时间。 */
    private LocalDateTime createTime;
    /** 记录最后更新时间。 */
    private LocalDateTime updateTime;
}
