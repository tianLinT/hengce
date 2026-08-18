package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantCorporateActionEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface QuantCorporateActionDao extends BaseMapper<QuantCorporateActionEntity> {

    @Select({"<script>",
            "SELECT * FROM t_quant_corporate_action WHERE security_id IN ",
            "<foreach collection='securityIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>",
            " AND ex_date BETWEEN #{startDate} AND #{endDate}",
            " ORDER BY ex_date ASC, action_id ASC",
            "</script>"})
    List<QuantCorporateActionEntity> selectBySecurityIdsAndExDateRange(@Param("securityIds") List<Long> securityIds,
                                                                       @Param("startDate") LocalDate startDate,
                                                                       @Param("endDate") LocalDate endDate);
}