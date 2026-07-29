package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.dto.SecurityIndustryDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantFinancialMetricEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface QuantFinancialMetricDao extends BaseMapper<QuantFinancialMetricEntity> {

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
}
