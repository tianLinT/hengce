package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 证券标的主数据持久化接口。 */
@Mapper
public interface QuantSecurityDao extends BaseMapper<QuantSecurityEntity> {

    @Select("SELECT s.* FROM t_quant_security s " +
            "INNER JOIN t_quant_daily_quote q ON q.security_id = s.security_id AND q.adjust_type = 'forward' " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 " +
            "AND (#{securityType} = 'ALL' OR s.security_type = #{securityType}) " +
            "GROUP BY s.security_id HAVING COUNT(q.daily_quote_id) >= 61 " +
            "ORDER BY s.security_id LIMIT #{limit}")
    List<QuantSecurityEntity> selectBacktestSecurities(@Param("securityType") String securityType,
                                                       @Param("limit") Integer limit);
}
