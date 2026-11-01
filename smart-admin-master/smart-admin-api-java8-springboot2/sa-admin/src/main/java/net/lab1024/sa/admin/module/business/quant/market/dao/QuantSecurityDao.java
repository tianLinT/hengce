package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.time.LocalDate;

/** 证券标的主数据持久化接口。 */
@Mapper
public interface QuantSecurityDao extends BaseMapper<QuantSecurityEntity> {

    @Insert({"<script>",
            "INSERT INTO t_quant_security",
            "(symbol, code, security_name, security_type, market, region, style_tag, industry_update_time, listed_flag, deleted_flag, t0_allowed_flag, create_time, update_time)",
            "VALUES",
            "<foreach collection='items' item='item' separator=','>",
            "(#{item.symbol}, #{item.code}, #{item.securityName}, #{item.securityType}, #{item.market}, #{item.region}, #{item.styleTag}, #{item.industryUpdateTime},",
            "#{item.listedFlag}, #{item.deletedFlag}, #{item.t0AllowedFlag}, #{item.createTime}, #{item.updateTime})",
            "</foreach>",
            "ON DUPLICATE KEY UPDATE security_name=VALUES(security_name), update_time=VALUES(update_time)",
            "</script>"})
    int upsertZhituBatch(@Param("items") List<QuantSecurityEntity> items);

    /** 独立概念板块标的使用 CONCEPT.BKxxxx 作为统一代码，不参与股票/ETF主数据同步。 */
    @Insert({"<script>",
            "INSERT INTO t_quant_security",
            "(symbol, code, security_name, security_type, market, region, concept_names, style_tag, listed_flag, deleted_flag, t0_allowed_flag, master_data_status, master_data_message, master_data_update_time, create_time, update_time)",
            "VALUES",
            "<foreach collection='items' item='item' separator=','>",
            "(#{item.symbol}, #{item.code}, #{item.securityName}, 'CONCEPT', 'CONCEPT', 'CN', #{item.conceptNames}, 'CONCEPT', 1, 0, 0, 'AVAILABLE', '概念板块目录、代码、市场和独立日K已覆盖', NOW(), #{item.createTime}, #{item.updateTime})",
            "</foreach>",
            "ON DUPLICATE KEY UPDATE security_name=VALUES(security_name), security_type='CONCEPT', market='CONCEPT', concept_names=VALUES(concept_names), style_tag='CONCEPT', listed_flag=1, deleted_flag=0, master_data_status='AVAILABLE', master_data_message='概念板块目录、代码、市场和独立日K已覆盖', master_data_update_time=NOW(), update_time=NOW()",
            "</script>"})
    int upsertConceptBatch(@Param("items") List<QuantSecurityEntity> items);

    @Select({"<script>",
            "SELECT * FROM t_quant_security WHERE symbol IN",
            "<foreach collection='symbols' item='symbol' open='(' separator=',' close=')'>#{symbol}</foreach>",
            "</script>"})
    List<QuantSecurityEntity> selectBySymbols(@Param("symbols") List<String> symbols);

    @Select("SELECT s.* FROM t_quant_security s " +
            "INNER JOIN t_quant_data_quality dq ON dq.security_id = s.security_id " +
            "AND dq.adjust_type = 'forward' AND dq.quality_status = 'COMPLETE' AND dq.actual_count >= 61 " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 " +
            "AND (#{securityType} = 'ALL' OR s.security_type = #{securityType}) " +
            "ORDER BY s.security_id LIMIT #{limit}")
    List<QuantSecurityEntity> selectBacktestSecurities(@Param("securityType") String securityType,
                                                       @Param("limit") Integer limit);

    /**
     * 查询全部满足批量回测基础要求的标的，具体数量限制由业务层执行分层抽样。
     */
    @Select("SELECT s.* FROM t_quant_security s " +
            "INNER JOIN t_quant_data_quality dq ON dq.security_id = s.security_id " +
            "AND dq.adjust_type = 'forward' AND dq.quality_status = 'COMPLETE' AND dq.actual_count >= 61 " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 " +
            "AND (#{securityType} = 'ALL' OR s.security_type = #{securityType}) " +
            "ORDER BY s.security_type, s.market, s.symbol")
    List<QuantSecurityEntity> selectBacktestUniverse(@Param("securityType") String securityType);

    /**
     * 历史验证不能只取今天仍上市且质量为 COMPLETE 的标的，否则会产生明显幸存者偏差。
     * 这里只按证券主数据恢复候选全集；区间内是否有足够日K由业务层批量读取后判断，避免
     * 对日K表执行逐证券相关子查询，在四年区间上触发数据库通信超时。
     */
    @Select("SELECT s.* FROM t_quant_security s WHERE " +
            "s.deleted_flag = 0 AND (#{securityType} = 'ALL' OR s.security_type = #{securityType}) AND " +
            "NOT (s.security_type = 'STOCK' AND s.market = 'SH' AND s.code LIKE '92%' AND EXISTS (" +
            "SELECT 1 FROM t_quant_security canonical WHERE canonical.deleted_flag = 0 " +
            "AND canonical.security_type = 'STOCK' AND canonical.code = s.code AND canonical.market = 'BJ')) AND " +
            "(s.listing_date IS NULL OR s.listing_date <= #{endDate}) " +
            "ORDER BY s.security_type, s.market, s.symbol")
    List<QuantSecurityEntity> selectHistoricalValidationUniverse(@Param("securityType") String securityType,
                                                                  @Param("startDate") LocalDate startDate,
                                                                  @Param("endDate") LocalDate endDate,
                                                                  @Param("adjustType") String adjustType);

    /**
     * 启动阶段只读取轻量股票主表；历史日K与市值缺口由任务线程逐只按复合索引检查。
     * 避免一次关联数百万行历史表，导致HTTP启动请求超时后SQL仍在MySQL后台运行。
     */
    @Select("SELECT s.* FROM t_quant_security s WHERE s.deleted_flag = 0 " +
            "AND s.security_type = 'STOCK' AND (s.listing_date IS NULL OR s.listing_date <= #{endDate}) " +
            "AND NOT (s.market = 'SH' AND s.code LIKE '92%' AND EXISTS (" +
            "SELECT 1 FROM t_quant_security canonical WHERE canonical.deleted_flag = 0 " +
            "AND canonical.security_type = 'STOCK' AND canonical.code = s.code AND canonical.market = 'BJ')) " +
            "ORDER BY s.market, s.symbol")
    List<QuantSecurityEntity> selectMarketCapBackfillUniverse(@Param("endDate") LocalDate endDate);

    /** 旧版代码规则曾把920xxx北交所股票重复保存为沪股；保留记录和外键，仅退出业务全集。 */
    @Update("UPDATE t_quant_security legacy INNER JOIN t_quant_security canonical " +
            "ON canonical.code = legacy.code AND canonical.security_type = 'STOCK' " +
            "AND canonical.market = 'BJ' AND canonical.deleted_flag = 0 " +
            "SET legacy.listed_flag = 0, legacy.deleted_flag = 1, " +
            "legacy.master_data_status = 'NO_COVERAGE', " +
            "legacy.master_data_message = '历史错误市场归属：已由同代码北交所记录替代', legacy.update_time = NOW() " +
            "WHERE legacy.security_type = 'STOCK' AND legacy.market = 'SH' " +
            "AND legacy.code LIKE '92%' AND legacy.deleted_flag = 0")
    int retireLegacyBseMarketDuplicates();

    /** 查询行业范围统计所需的全部在市标的。 */
    @Select("SELECT s.* FROM t_quant_security s WHERE s.deleted_flag = 0 AND s.listed_flag = 1 " +
            "AND (#{securityType} = 'ALL' OR s.security_type = #{securityType}) " +
            "ORDER BY s.security_type, s.market, s.symbol")
    List<QuantSecurityEntity> selectListedSecurities(@Param("securityType") String securityType);

    /**
     * 直接查询截至指定日期仍缺少可用财务指标的在市股票，避免在应用层维护大规模已覆盖ID集合。
     */
    @Select("SELECT s.* FROM t_quant_security s LEFT JOIN (SELECT f.security_id " +
            "FROM t_quant_financial_metric f INNER JOIN (SELECT security_id, MAX(disclosure_date) AS disclosure_date " +
            "FROM t_quant_financial_metric WHERE disclosure_date <= #{cutoffDate} GROUP BY security_id) latest " +
            "ON latest.security_id = f.security_id AND latest.disclosure_date = f.disclosure_date WHERE " +
            "((f.roe_pct IS NOT NULL) + " +
            "(f.revenue_growth_pct IS NOT NULL) + (f.net_profit_growth_pct IS NOT NULL) + " +
            "(f.gross_margin_pct IS NOT NULL) + (f.net_margin_pct IS NOT NULL) + " +
            "(f.debt_ratio_pct IS NOT NULL) + (f.operating_cash_revenue_ratio IS NOT NULL)) >= 2 " +
            "GROUP BY f.security_id) usable ON usable.security_id = s.security_id " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 AND s.security_type = 'STOCK' " +
            "AND usable.security_id IS NULL " +
            "ORDER BY CASE WHEN s.industry_name IS NULL OR TRIM(s.industry_name) = '' THEN 1 ELSE 0 END, " +
            "s.industry_name, s.market, s.symbol")
    List<QuantSecurityEntity> selectFinancialBackfillCandidates(@Param("cutoffDate") LocalDate cutoffDate);

    @Select("SELECT COUNT(*) FROM t_quant_security WHERE deleted_flag = 0 AND listed_flag = 1 " +
            "AND (#{securityType} = 'ALL' OR security_type = #{securityType})")
    int countListedSecurities(@Param("securityType") String securityType);

    /** 历史行业快照只与当时已上市且附近确有日K的股票比较，避免拿今天股票池压低历史覆盖率。 */
    @Select("SELECT s.* FROM t_quant_security s WHERE s.security_type = 'STOCK' " +
            "AND (s.listing_date IS NULL OR s.listing_date <= #{snapshotDate}) AND EXISTS (" +
            "SELECT 1 FROM t_quant_daily_quote q WHERE q.security_id = s.security_id " +
            "AND q.adjust_type = 'forward' AND q.trade_date BETWEEN DATE_SUB(#{snapshotDate}, INTERVAL 60 DAY) " +
            "AND DATE_ADD(#{snapshotDate}, INTERVAL 60 DAY)) ORDER BY s.security_id")
    List<QuantSecurityEntity> selectHistoricalIndustryUniverse(@Param("snapshotDate") LocalDate snapshotDate);

    /** 从本地主数据读取可用于回测筛选的行业，作为外部板块服务不可用时的降级选项。 */
    @Select("SELECT DISTINCT s.industry_name FROM t_quant_security s " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 AND s.security_type = 'STOCK' " +
            "AND s.industry_name IS NOT NULL AND s.industry_name <> '' " +
            "ORDER BY s.industry_name")
    List<String> selectLocalStockIndustries();

    @Select("SELECT COUNT(*) FROM t_quant_security s LEFT JOIN t_quant_data_quality q " +
            "ON q.security_id = s.security_id AND q.adjust_type = 'forward' " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 " +
            "AND (#{securityType} = 'ALL' OR s.security_type = #{securityType}) " +
            "AND (q.quality_id IS NULL OR q.quality_status <> 'COMPLETE')")
    int countBacktestQualityExcluded(@Param("securityType") String securityType);


    /**
     * 从已有财务指标表回填行业。保留人工/知兔来源，避免普通批量回填覆盖更可信的行业归属。
     */
    @Update("UPDATE t_quant_security s INNER JOIN (" +
            "SELECT f.security_id, MAX(f.industry_name) AS industry_name FROM t_quant_financial_metric f INNER JOIN (" +
            "SELECT security_id, MAX(disclosure_date) AS disclosure_date FROM t_quant_financial_metric " +
            "WHERE industry_name IS NOT NULL AND industry_name <> '' GROUP BY security_id" +
            ") latest ON latest.security_id = f.security_id AND latest.disclosure_date = f.disclosure_date " +
            "WHERE f.industry_name IS NOT NULL AND f.industry_name <> '' GROUP BY f.security_id" +
            ") latest_industry ON latest_industry.security_id = s.security_id " +
            "SET s.industry_name = latest_industry.industry_name, s.industry_source = 'FINANCIAL', " +
            "s.industry_update_time = NOW(), s.update_time = NOW() " +
            "WHERE (s.industry_name IS NULL OR s.industry_name = '' OR IFNULL(s.industry_source, '') IN ('FINANCIAL','RULE','AKSHARE','EASTMONEY')) " +
            "AND IFNULL(s.industry_source, '') <> 'MANUAL'")
    int updateIndustryFromFinancialMetric();

    /** 使用通过全市场覆盖率校验的免费行业快照更新当前行业；人工和知兔维护优先。 */
    @Update("UPDATE t_quant_security SET industry_code = #{industryCode}, industry_name = #{industryName}, " +
            "industry_source = #{source}, industry_update_time = NOW(), update_time = NOW() " +
            "WHERE security_id = #{securityId} AND (industry_name IS NULL OR industry_name = '' " +
            "OR TRIM(industry_name) IN ('其他','其它','未知','待补充','行业待补充','未分类','暂无') " +
            "OR IFNULL(industry_source, '') NOT IN ('MANUAL','ZHITU'))")
    int updateIndustryFromSnapshot(@Param("securityId") Long securityId,
                                   @Param("industryCode") String industryCode,
                                   @Param("industryName") String industryName,
                                   @Param("source") String source);

    /** 按代码段和证券类型补齐风格标签，主要用于风格分位、风格基准和页面展示。 */
    @Update("UPDATE t_quant_security SET style_tag = CASE " +
            "WHEN security_type = 'ETF' THEN 'ETF' " +
            "WHEN security_type = 'INDEX' THEN 'INDEX' " +
            "WHEN security_type IN ('CONVERTIBLE_BOND','CBOND','BOND') OR code REGEXP '^(11|12)[0-9]{4}$' THEN 'CONVERTIBLE_BOND' " +
            "WHEN security_type = 'STOCK' AND code REGEXP '^(688|689)[0-9]{3}$' THEN 'STAR' " +
            "WHEN security_type = 'STOCK' AND code REGEXP '^(300|301)[0-9]{3}$' THEN 'CHINEXT' " +
            "WHEN security_type = 'STOCK' AND (market = 'BJ' OR code REGEXP '^(83|87|88|92)[0-9]{4}$') THEN 'BSE' " +
            "WHEN security_type = 'STOCK' THEN 'MAIN_BOARD' ELSE 'OTHER' END, " +
            "industry_update_time = IFNULL(industry_update_time, NOW()), update_time = NOW() " +
            "WHERE style_tag IS NULL OR style_tag = '' OR style_tag IN ('ETF','INDEX','CONVERTIBLE_BOND','STAR','CHINEXT','BSE','MAIN_BOARD','OTHER')")
    int updateStyleTagsByRule();

    /** 从知兔公司详情回写行业和概念；不覆盖人工维护的行业。 */
    @Update({"<script>",
            "UPDATE t_quant_security SET",
            "<if test='industryName != null and industryName != \"\"'>industry_name = #{industryName}, industry_source = #{source}, industry_update_time = NOW(),</if>",
            "<if test='conceptNames != null and conceptNames != \"\"'>concept_names = #{conceptNames},</if>",
            "update_time = NOW()",
            "WHERE security_id = #{securityId} AND IFNULL(industry_source, '') &lt;&gt; 'MANUAL'",
            "</script>"})
    int updateIndustryAndConcepts(@Param("securityId") Long securityId,
                                  @Param("industryName") String industryName,
                                  @Param("conceptNames") String conceptNames,
                                  @Param("source") String source);
    @Select({"<script>",
            "SELECT s.* FROM t_quant_security s",
            "INNER JOIN t_quant_data_quality dq ON dq.security_id = s.security_id AND dq.adjust_type = 'forward'",
            "AND dq.quality_status = 'COMPLETE' AND dq.actual_count &gt;= 61",
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1",
            "AND s.security_id IN <foreach collection='securityIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>",
            "ORDER BY s.security_id LIMIT #{limit}",
            "</script>"})
    List<QuantSecurityEntity> selectBacktestSecuritiesByIds(@Param("securityIds") List<Long> securityIds,
                                                            @Param("limit") Integer limit);
}
