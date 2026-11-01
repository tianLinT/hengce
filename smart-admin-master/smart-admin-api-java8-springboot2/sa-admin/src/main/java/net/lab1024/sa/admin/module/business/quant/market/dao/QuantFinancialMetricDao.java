package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.dto.SecurityIndustryDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantFinancialIndustryCoverageDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantFinancialMetricBackfillTargetDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantFinancialMetricEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Delete;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface QuantFinancialMetricDao extends BaseMapper<QuantFinancialMetricEntity> {

    /** 查询已有巨潮披露日、但指定报告期尚无至少两项标准指标的在市股票。 */
    @Select("SELECT s.security_id, s.symbol, s.code, s.security_name, s.industry_name, " +
            "d.disclosure_date FROM t_quant_security s " +
            "INNER JOIN t_quant_financial_disclosure d ON d.security_id=s.security_id " +
            "AND d.report_date=#{reportDate} AND d.provider='CNINFO' " +
            "LEFT JOIN (SELECT security_id FROM t_quant_financial_metric " +
            "WHERE report_date=#{reportDate} AND ((roe_pct IS NOT NULL) + " +
            "(revenue_growth_pct IS NOT NULL) + (net_profit_growth_pct IS NOT NULL) + " +
            "(gross_margin_pct IS NOT NULL) + (net_margin_pct IS NOT NULL) + " +
            "(debt_ratio_pct IS NOT NULL) + (operating_cash_revenue_ratio IS NOT NULL)) >= 2 " +
            "GROUP BY security_id) usable ON usable.security_id=s.security_id " +
            "WHERE s.deleted_flag=0 AND s.listed_flag=1 AND s.security_type='STOCK' " +
            "AND usable.security_id IS NULL ORDER BY s.market, s.symbol")
    List<QuantFinancialMetricBackfillTargetDTO> selectReportPeriodBackfillTargets(
            @Param("reportDate") LocalDate reportDate);

    /** 批量保存同一报告期的标准指标；调用方控制单批大小，避免超出SQL包限制。 */
    @Insert({"<script>",
            "INSERT INTO t_quant_financial_metric (security_id, report_date, disclosure_date, " +
                    "roe_pct, revenue_growth_pct, net_profit_growth_pct, gross_margin_pct, net_margin_pct, " +
                    "debt_ratio_pct, operating_cash_revenue_ratio, industry_name, provider, source_fetched_at, update_time) VALUES",
            "<foreach collection='items' item='item' separator=','>",
            "(#{item.securityId}, #{item.reportDate}, #{item.disclosureDate}, #{item.roePct}, " +
                    "#{item.revenueGrowthPct}, #{item.netProfitGrowthPct}, #{item.grossMarginPct}, " +
                    "#{item.netMarginPct}, #{item.debtRatioPct}, #{item.operatingCashRevenueRatio}, " +
                    "#{item.industryName}, #{item.provider}, #{item.sourceFetchedAt}, #{item.updateTime})",
            "</foreach>",
            "ON DUPLICATE KEY UPDATE roe_pct=VALUES(roe_pct), revenue_growth_pct=VALUES(revenue_growth_pct), " +
                    "net_profit_growth_pct=VALUES(net_profit_growth_pct), gross_margin_pct=VALUES(gross_margin_pct), " +
                    "net_margin_pct=VALUES(net_margin_pct), debt_ratio_pct=VALUES(debt_ratio_pct), " +
                    "operating_cash_revenue_ratio=VALUES(operating_cash_revenue_ratio), " +
                    "industry_name=VALUES(industry_name), source_fetched_at=VALUES(source_fetched_at), " +
                    "update_time=VALUES(update_time)",
            "</script>"})
    int upsertBatch(@Param("items") List<QuantFinancialMetricEntity> items);

    @Insert("INSERT INTO t_quant_financial_metric " +
            "(security_id, report_date, disclosure_date, roe_pct, revenue_growth_pct, net_profit_growth_pct, " +
            "gross_margin_pct, net_margin_pct, debt_ratio_pct, operating_cash_revenue_ratio, industry_name, provider, source_fetched_at, update_time) " +
            "VALUES (#{item.securityId}, #{item.reportDate}, #{item.disclosureDate}, #{item.roePct}, #{item.revenueGrowthPct}, " +
            "#{item.netProfitGrowthPct}, #{item.grossMarginPct}, #{item.netMarginPct}, #{item.debtRatioPct}, " +
            "#{item.operatingCashRevenueRatio}, #{item.industryName}, #{item.provider}, #{item.sourceFetchedAt}, #{item.updateTime}) " +
            "ON DUPLICATE KEY UPDATE roe_pct=VALUES(roe_pct), revenue_growth_pct=VALUES(revenue_growth_pct), " +
            "net_profit_growth_pct=VALUES(net_profit_growth_pct), gross_margin_pct=VALUES(gross_margin_pct), " +
            "net_margin_pct=VALUES(net_margin_pct), debt_ratio_pct=VALUES(debt_ratio_pct), " +
            "operating_cash_revenue_ratio=VALUES(operating_cash_revenue_ratio), industry_name=VALUES(industry_name), " +
            "source_fetched_at=VALUES(source_fetched_at), update_time=VALUES(update_time)")
    int upsert(@Param("item") QuantFinancialMetricEntity item);

    @Delete("DELETE FROM t_quant_financial_metric WHERE security_id=#{securityId} " +
            "AND report_date=#{reportDate} AND provider=#{provider} AND disclosure_date<>#{disclosureDate}")
    int deleteSupersededDisclosureRows(@Param("securityId") Long securityId,
                                       @Param("reportDate") LocalDate reportDate,
                                       @Param("provider") String provider,
                                       @Param("disclosureDate") LocalDate disclosureDate);

    @Insert("INSERT IGNORE INTO t_quant_financial_metric " +
            "(security_id, report_date, disclosure_date, roe_pct, revenue_growth_pct, net_profit_growth_pct, " +
            "gross_margin_pct, net_margin_pct, debt_ratio_pct, operating_cash_revenue_ratio, industry_name, " +
            "provider, source_fetched_at, update_time) SELECT f.security_id, f.report_date, d.disclosure_date, " +
            "f.roe_pct, f.revenue_growth_pct, f.net_profit_growth_pct, f.gross_margin_pct, f.net_margin_pct, " +
            "f.debt_ratio_pct, f.operating_cash_revenue_ratio, f.industry_name, f.provider, f.source_fetched_at, NOW() " +
            "FROM t_quant_financial_metric f INNER JOIN t_quant_financial_disclosure d " +
            "ON d.security_id=f.security_id AND d.report_date=f.report_date AND d.provider='CNINFO' " +
            "WHERE f.provider='AKSHARE' AND f.disclosure_date<>d.disclosure_date")
    int insertMetricsWithActualDisclosure();

    @Delete("DELETE f FROM t_quant_financial_metric f INNER JOIN t_quant_financial_disclosure d " +
            "ON d.security_id=f.security_id AND d.report_date=f.report_date AND d.provider='CNINFO' " +
            "WHERE f.provider='AKSHARE' AND f.disclosure_date<>d.disclosure_date")
    int deleteMetricsWithPlaceholderDisclosure();

    /**
     * 查询每只标的最新披露财务记录中的行业，用于批量回测分层；行业缺失时由业务层归入“未分类”。
     */
    @Select("SELECT f.security_id, MAX(f.industry_name) AS industry_name " +
            "FROM t_quant_financial_metric f INNER JOIN (" +
            "SELECT security_id, MAX(disclosure_date) AS disclosure_date FROM t_quant_financial_metric " +
            "WHERE industry_name IS NOT NULL AND industry_name <> '' GROUP BY security_id" +
            ") latest ON latest.security_id = f.security_id AND latest.disclosure_date = f.disclosure_date " +
            "WHERE f.industry_name IS NOT NULL AND f.industry_name <> '' GROUP BY f.security_id")
    List<SecurityIndustryDTO> selectLatestIndustries();

    /**
     * 统计截止日已披露且最新财报至少具有两项有效指标的在市股票数。
     */
    @Select("SELECT COUNT(DISTINCT f.security_id) FROM t_quant_financial_metric f " +
            "INNER JOIN (SELECT security_id, MAX(disclosure_date) AS disclosure_date " +
            "FROM t_quant_financial_metric WHERE disclosure_date <= #{cutoffDate} GROUP BY security_id) latest " +
            "ON latest.security_id = f.security_id AND latest.disclosure_date = f.disclosure_date " +
            "INNER JOIN t_quant_security s ON s.security_id = f.security_id " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 AND s.security_type = 'STOCK' " +
            "AND f.disclosure_date <= #{cutoffDate} AND ((f.roe_pct IS NOT NULL) + " +
            "(f.revenue_growth_pct IS NOT NULL) + (f.net_profit_growth_pct IS NOT NULL) + " +
            "(f.gross_margin_pct IS NOT NULL) + (f.net_margin_pct IS NOT NULL) + " +
            "(f.debt_ratio_pct IS NOT NULL) + (f.operating_cash_revenue_ratio IS NOT NULL)) >= 2")
    int countUsableStockSecurities(@Param("cutoffDate") LocalDate cutoffDate);
    /** 统计截止日最新可用财报中，报告期距截止日不超过指定日期的股票数。 */
    @Select("SELECT COUNT(DISTINCT f.security_id) FROM t_quant_financial_metric f " +
            "INNER JOIN (SELECT security_id, MAX(disclosure_date) AS disclosure_date " +
            "FROM t_quant_financial_metric WHERE disclosure_date <= #{cutoffDate} GROUP BY security_id) latest " +
            "ON latest.security_id = f.security_id AND latest.disclosure_date = f.disclosure_date " +
            "INNER JOIN t_quant_security s ON s.security_id = f.security_id " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 AND s.security_type = 'STOCK' " +
            "AND f.report_date >= #{freshnessCutoffDate} AND ((f.roe_pct IS NOT NULL) + " +
            "(f.revenue_growth_pct IS NOT NULL) + (f.net_profit_growth_pct IS NOT NULL) + " +
            "(f.gross_margin_pct IS NOT NULL) + (f.net_margin_pct IS NOT NULL) + " +
            "(f.debt_ratio_pct IS NOT NULL) + (f.operating_cash_revenue_ratio IS NOT NULL)) >= 2")
    int countFreshUsableStockSecurities(@Param("cutoffDate") LocalDate cutoffDate,
                                        @Param("freshnessCutoffDate") LocalDate freshnessCutoffDate);

    /** 统计截止日最新财报至少具有五项有效指标的股票数。 */
    @Select("SELECT COUNT(DISTINCT f.security_id) FROM t_quant_financial_metric f " +
            "INNER JOIN (SELECT security_id, MAX(disclosure_date) AS disclosure_date " +
            "FROM t_quant_financial_metric WHERE disclosure_date <= #{cutoffDate} GROUP BY security_id) latest " +
            "ON latest.security_id = f.security_id AND latest.disclosure_date = f.disclosure_date " +
            "INNER JOIN t_quant_security s ON s.security_id = f.security_id " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 AND s.security_type = 'STOCK' " +
            "AND ((f.roe_pct IS NOT NULL) + (f.revenue_growth_pct IS NOT NULL) + " +
            "(f.net_profit_growth_pct IS NOT NULL) + (f.gross_margin_pct IS NOT NULL) + " +
            "(f.net_margin_pct IS NOT NULL) + (f.debt_ratio_pct IS NOT NULL) + " +
            "(f.operating_cash_revenue_ratio IS NOT NULL)) >= 5")
    int countCompleteStockSecurities(@Param("cutoffDate") LocalDate cutoffDate);

    /** 汇总每只在市股票最新财报的有效字段数；无财报股票按零项处理。 */
    @Select("SELECT COALESCE(SUM(x.field_count), 0) FROM (SELECT s.security_id, " +
            "COALESCE(MAX((f.roe_pct IS NOT NULL) + (f.revenue_growth_pct IS NOT NULL) + " +
            "(f.net_profit_growth_pct IS NOT NULL) + (f.gross_margin_pct IS NOT NULL) + " +
            "(f.net_margin_pct IS NOT NULL) + (f.debt_ratio_pct IS NOT NULL) + " +
            "(f.operating_cash_revenue_ratio IS NOT NULL)), 0) AS field_count " +
            "FROM t_quant_security s LEFT JOIN (SELECT fm.* FROM t_quant_financial_metric fm " +
            "INNER JOIN (SELECT security_id, MAX(disclosure_date) AS disclosure_date " +
            "FROM t_quant_financial_metric WHERE disclosure_date <= #{cutoffDate} GROUP BY security_id) latest " +
            "ON latest.security_id = fm.security_id AND latest.disclosure_date = fm.disclosure_date) f " +
            "ON f.security_id = s.security_id WHERE s.deleted_flag = 0 AND s.listed_flag = 1 " +
            "AND s.security_type = 'STOCK' GROUP BY s.security_id) x")
    int sumLatestPopulatedFields(@Param("cutoffDate") LocalDate cutoffDate);

    /** 按当前主数据行业统计在市股票的最新可用财务覆盖。 */
    @Select("SELECT s.industry_name AS industry_name, COUNT(DISTINCT s.security_id) AS listed_stock_count, " +
            "COUNT(DISTINCT CASE WHEN ((f.roe_pct IS NOT NULL) + (f.revenue_growth_pct IS NOT NULL) + " +
            "(f.net_profit_growth_pct IS NOT NULL) + (f.gross_margin_pct IS NOT NULL) + " +
            "(f.net_margin_pct IS NOT NULL) + (f.debt_ratio_pct IS NOT NULL) + " +
            "(f.operating_cash_revenue_ratio IS NOT NULL)) >= 2 THEN s.security_id END) AS usable_stock_count " +
            "FROM t_quant_security s LEFT JOIN (SELECT fm.* FROM t_quant_financial_metric fm " +
            "INNER JOIN (SELECT security_id, MAX(disclosure_date) AS disclosure_date " +
            "FROM t_quant_financial_metric WHERE disclosure_date <= #{cutoffDate} GROUP BY security_id) latest " +
            "ON latest.security_id = fm.security_id AND latest.disclosure_date = fm.disclosure_date) f " +
            "ON f.security_id = s.security_id WHERE s.deleted_flag = 0 AND s.listed_flag = 1 " +
            "AND s.security_type = 'STOCK' AND s.industry_name IS NOT NULL AND TRIM(s.industry_name) <> '' " +
            "AND s.industry_name NOT IN ('其他', '未分类', '未知', '--') GROUP BY s.industry_name " +
            "ORDER BY s.industry_name")
    List<QuantFinancialIndustryCoverageDTO> selectIndustryFinancialCoverage(@Param("cutoffDate") LocalDate cutoffDate);


    /** 返回截止日最新财报至少具有两项有效指标的在市股票ID。 */
    @Select("SELECT DISTINCT f.security_id FROM t_quant_financial_metric f " +
            "INNER JOIN (SELECT security_id, MAX(disclosure_date) AS disclosure_date " +
            "FROM t_quant_financial_metric WHERE disclosure_date <= #{cutoffDate} GROUP BY security_id) latest " +
            "ON latest.security_id = f.security_id AND latest.disclosure_date = f.disclosure_date " +
            "INNER JOIN t_quant_security s ON s.security_id = f.security_id " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 AND s.security_type = 'STOCK' " +
            "AND ((f.roe_pct IS NOT NULL) + (f.revenue_growth_pct IS NOT NULL) + " +
            "(f.net_profit_growth_pct IS NOT NULL) + (f.gross_margin_pct IS NOT NULL) + " +
            "(f.net_margin_pct IS NOT NULL) + (f.debt_ratio_pct IS NOT NULL) + " +
            "(f.operating_cash_revenue_ratio IS NOT NULL)) >= 2")
    List<Long> selectUsableStockSecurityIds(@Param("cutoffDate") LocalDate cutoffDate);

    /** 校验单只股票在截止日是否达到基本面可用口径。 */
    @Select("SELECT COUNT(*) FROM t_quant_financial_metric f WHERE f.security_id = #{securityId} " +
            "AND f.disclosure_date = (SELECT MAX(x.disclosure_date) FROM t_quant_financial_metric x " +
            "WHERE x.security_id = #{securityId} AND x.disclosure_date <= #{cutoffDate}) " +
            "AND ((f.roe_pct IS NOT NULL) + (f.revenue_growth_pct IS NOT NULL) + " +
            "(f.net_profit_growth_pct IS NOT NULL) + (f.gross_margin_pct IS NOT NULL) + " +
            "(f.net_margin_pct IS NOT NULL) + (f.debt_ratio_pct IS NOT NULL) + " +
            "(f.operating_cash_revenue_ratio IS NOT NULL)) >= 2")
    int countUsableSecurity(@Param("securityId") Long securityId,
                            @Param("cutoffDate") LocalDate cutoffDate);

    @Select("SELECT COUNT(DISTINCT report_date) FROM t_quant_financial_metric WHERE security_id=#{securityId} " +
            "AND disclosure_date<=#{cutoffDate} AND ((roe_pct IS NOT NULL) + (revenue_growth_pct IS NOT NULL) + " +
            "(net_profit_growth_pct IS NOT NULL) + (gross_margin_pct IS NOT NULL) + (net_margin_pct IS NOT NULL) + " +
            "(debt_ratio_pct IS NOT NULL) + (operating_cash_revenue_ratio IS NOT NULL)) >= 2")
    int countUsableReportPeriods(@Param("securityId") Long securityId,
                                 @Param("cutoffDate") LocalDate cutoffDate);
}
