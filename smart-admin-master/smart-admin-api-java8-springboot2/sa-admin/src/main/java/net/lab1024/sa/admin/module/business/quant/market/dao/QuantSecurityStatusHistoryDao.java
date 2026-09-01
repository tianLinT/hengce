package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityStatusHistoryEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface QuantSecurityStatusHistoryDao extends BaseMapper<QuantSecurityStatusHistoryEntity> {

    @Select("SELECT * FROM t_quant_security_status_history WHERE security_id = #{securityId} " +
            "ORDER BY effective_start_date DESC, status_id DESC LIMIT 1")
    QuantSecurityStatusHistoryEntity selectLatest(@Param("securityId") Long securityId);

    @Select({"<script>",
            "SELECT * FROM t_quant_security_status_history",
            "WHERE security_id IN <foreach collection='securityIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>",
            "AND effective_start_date &lt;= #{endDate}",
            "AND (effective_end_date IS NULL OR effective_end_date &gt;= #{startDate})",
            "ORDER BY security_id, effective_start_date, status_id",
            "</script>"})
    List<QuantSecurityStatusHistoryEntity> selectEffectiveRange(@Param("securityIds") List<Long> securityIds,
                                                                 @Param("startDate") LocalDate startDate,
                                                                 @Param("endDate") LocalDate endDate);
}
