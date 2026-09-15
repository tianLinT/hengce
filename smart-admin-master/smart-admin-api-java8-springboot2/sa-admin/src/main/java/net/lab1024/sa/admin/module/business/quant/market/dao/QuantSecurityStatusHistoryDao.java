package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityStatusHistoryEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Insert;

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

    @Insert({"<script>",
            "INSERT INTO t_quant_security_status_history",
            "(security_id, effective_start_date, effective_end_date, listed_flag, st_flag, security_name,",
            "status_source, reliable_flag, status_note, create_time, update_time) VALUES",
            "<foreach collection='items' item='item' separator=','>",
            "(#{item.securityId}, #{item.effectiveStartDate}, #{item.effectiveEndDate}, #{item.listedFlag},",
            "#{item.stFlag}, #{item.securityName}, #{item.statusSource}, #{item.reliableFlag},",
            "#{item.statusNote}, #{item.createTime}, #{item.updateTime})",
            "</foreach>",
            "ON DUPLICATE KEY UPDATE",
            "effective_end_date=IF(status_source='MANUAL', effective_end_date, VALUES(effective_end_date)),",
            "listed_flag=IF(status_source='MANUAL', listed_flag, VALUES(listed_flag)),",
            "st_flag=IF(status_source='MANUAL', st_flag, VALUES(st_flag)),",
            "security_name=IF(status_source='MANUAL', security_name, VALUES(security_name)),",
            "status_source=IF(status_source='MANUAL', status_source, VALUES(status_source)),",
            "reliable_flag=IF(status_source='MANUAL', reliable_flag, VALUES(reliable_flag)),",
            "status_note=IF(status_source='MANUAL', status_note, VALUES(status_note)),",
            "update_time=VALUES(update_time)",
            "</script>"})
    int upsertHistoricalBatch(@Param("items") List<QuantSecurityStatusHistoryEntity> items);
}
