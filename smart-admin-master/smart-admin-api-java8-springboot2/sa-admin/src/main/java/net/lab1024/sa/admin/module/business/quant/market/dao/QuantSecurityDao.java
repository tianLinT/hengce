package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 证券标的主数据持久化接口。 */
@Mapper
public interface QuantSecurityDao extends BaseMapper<QuantSecurityEntity> {

    @Insert({"<script>",
            "INSERT INTO t_quant_security",
            "(symbol, code, security_name, security_type, market, region, listed_flag, deleted_flag, t0_allowed_flag, create_time, update_time)",
            "VALUES",
            "<foreach collection='items' item='item' separator=','>",
            "(#{item.symbol}, #{item.code}, #{item.securityName}, #{item.securityType}, #{item.market}, #{item.region},",
            "#{item.listedFlag}, #{item.deletedFlag}, #{item.t0AllowedFlag}, #{item.createTime}, #{item.updateTime})",
            "</foreach>",
            "ON DUPLICATE KEY UPDATE security_name=VALUES(security_name), update_time=VALUES(update_time)",
            "</script>"})
    int upsertZhituBatch(@Param("items") List<QuantSecurityEntity> items);

    @Select("SELECT s.* FROM t_quant_security s " +
            "INNER JOIN t_quant_daily_quote q ON q.security_id = s.security_id AND q.adjust_type = 'forward' " +
            "INNER JOIN t_quant_data_quality dq ON dq.security_id = s.security_id AND dq.adjust_type = 'forward' AND dq.quality_status = 'COMPLETE' " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 " +
            "AND (#{securityType} = 'ALL' OR s.security_type = #{securityType}) " +
            "GROUP BY s.security_id HAVING COUNT(q.daily_quote_id) >= 61 " +
            "ORDER BY s.security_id LIMIT #{limit}")
    List<QuantSecurityEntity> selectBacktestSecurities(@Param("securityType") String securityType,
                                                       @Param("limit") Integer limit);

    /**
     * 查询全部满足批量回测基础要求的标的，具体数量限制由业务层执行分层抽样。
     */
    @Select("SELECT s.* FROM t_quant_security s " +
            "INNER JOIN (SELECT security_id FROM t_quant_daily_quote WHERE adjust_type = 'forward' " +
            "GROUP BY security_id HAVING COUNT(daily_quote_id) >= 61) q ON q.security_id = s.security_id " +
            "INNER JOIN t_quant_data_quality dq ON dq.security_id = s.security_id " +
            "AND dq.adjust_type = 'forward' AND dq.quality_status = 'COMPLETE' " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 " +
            "AND (#{securityType} = 'ALL' OR s.security_type = #{securityType}) " +
            "ORDER BY s.security_type, s.market, s.symbol")
    List<QuantSecurityEntity> selectBacktestUniverse(@Param("securityType") String securityType);

    /** 查询行业范围统计所需的全部在市标的。 */
    @Select("SELECT s.* FROM t_quant_security s WHERE s.deleted_flag = 0 AND s.listed_flag = 1 " +
            "AND (#{securityType} = 'ALL' OR s.security_type = #{securityType}) " +
            "ORDER BY s.security_type, s.market, s.symbol")
    List<QuantSecurityEntity> selectListedSecurities(@Param("securityType") String securityType);

    @Select("SELECT COUNT(*) FROM t_quant_security s LEFT JOIN t_quant_data_quality q " +
            "ON q.security_id = s.security_id AND q.adjust_type = 'forward' " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 " +
            "AND (#{securityType} = 'ALL' OR s.security_type = #{securityType}) " +
            "AND (q.quality_id IS NULL OR q.quality_status <> 'COMPLETE')")
    int countBacktestQualityExcluded(@Param("securityType") String securityType);

    @Select({"<script>",
            "SELECT s.* FROM t_quant_security s",
            "INNER JOIN t_quant_daily_quote q ON q.security_id = s.security_id AND q.adjust_type = 'forward'",
            "INNER JOIN t_quant_data_quality dq ON dq.security_id = s.security_id AND dq.adjust_type = 'forward' AND dq.quality_status = 'COMPLETE'",
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1",
            "AND s.security_id IN <foreach collection='securityIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>",
            "GROUP BY s.security_id HAVING COUNT(q.daily_quote_id) &gt;= 61",
            "ORDER BY s.security_id LIMIT #{limit}",
            "</script>"})
    List<QuantSecurityEntity> selectBacktestSecuritiesByIds(@Param("securityIds") List<Long> securityIds,
                                                            @Param("limit") Integer limit);
}
