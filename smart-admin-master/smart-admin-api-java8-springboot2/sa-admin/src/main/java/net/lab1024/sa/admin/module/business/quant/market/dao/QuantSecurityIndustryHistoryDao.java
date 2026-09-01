package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityIndustryHistoryEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface QuantSecurityIndustryHistoryDao extends BaseMapper<QuantSecurityIndustryHistoryEntity> {

    @Select("SELECT * FROM t_quant_security_industry_history WHERE effective_end_date IS NULL " +
            "ORDER BY security_id, effective_start_date DESC, industry_history_id DESC")
    List<QuantSecurityIndustryHistoryEntity> selectOpenCurrent();

    @Select("SELECT DISTINCT security_id FROM t_quant_security_industry_history " +
            "WHERE industry_source = 'CNINFO' AND reliable_flag = 1")
    List<Long> selectCninfoCoveredSecurityIds();

    @Select({"<script>",
            "SELECT * FROM t_quant_security_industry_history",
            "WHERE security_id IN <foreach collection='securityIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>",
            "AND effective_start_date &lt;= #{endDate}",
            "AND (effective_end_date IS NULL OR effective_end_date &gt;= #{startDate})",
            "ORDER BY security_id, effective_start_date, industry_history_id",
            "</script>"})
    List<QuantSecurityIndustryHistoryEntity> selectEffectiveRange(@Param("securityIds") List<Long> securityIds,
                                                                   @Param("startDate") LocalDate startDate,
                                                                   @Param("endDate") LocalDate endDate);

    @Insert({"<script>",
            "INSERT INTO t_quant_security_industry_history",
            "(security_id, effective_start_date, effective_end_date, industry_code, industry_name, classification,",
            "industry_source, source_update_date, reliable_flag, industry_note, create_time, update_time) VALUES",
            "<foreach collection='items' item='item' separator=','>",
            "(#{item.securityId}, #{item.effectiveStartDate}, #{item.effectiveEndDate}, #{item.industryCode},",
            "#{item.industryName}, #{item.classification}, #{item.industrySource}, #{item.sourceUpdateDate},",
            "#{item.reliableFlag}, #{item.industryNote}, #{item.createTime}, #{item.updateTime})",
            "</foreach>",
            "ON DUPLICATE KEY UPDATE industry_code=VALUES(industry_code), industry_name=VALUES(industry_name),",
            "classification=VALUES(classification), industry_source=VALUES(industry_source),",
            "source_update_date=VALUES(source_update_date), reliable_flag=VALUES(reliable_flag),",
            "industry_note=VALUES(industry_note), update_time=VALUES(update_time)",
            "</script>"})
    int upsertHistoricalBatch(@Param("items") List<QuantSecurityIndustryHistoryEntity> items);

    /** 按每只股票下一条记录重建闭区间；使用关联聚合兼容 MySQL 5.7/8.0。 */
    @Update("UPDATE t_quant_security_industry_history h LEFT JOIN (" +
            "SELECT current_row.industry_history_id, " +
            "DATE_SUB(MIN(next_row.effective_start_date), INTERVAL 1 DAY) AS calculated_end " +
            "FROM t_quant_security_industry_history current_row " +
            "LEFT JOIN t_quant_security_industry_history next_row " +
            "ON next_row.security_id = current_row.security_id " +
            "AND next_row.effective_start_date > current_row.effective_start_date " +
            "GROUP BY current_row.industry_history_id) timeline " +
            "ON timeline.industry_history_id = h.industry_history_id " +
            "SET h.effective_end_date = timeline.calculated_end, h.update_time = NOW()")
    int rebuildAllEffectiveRanges();
}
