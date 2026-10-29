package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityConceptEntity;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface QuantSecurityConceptDao extends BaseMapper<QuantSecurityConceptEntity> {

    @Insert({"<script>",
            "INSERT INTO t_quant_security_concept (security_id,symbol,concept_code,concept_name,concept_type,source,snapshot_date,effective_flag,fetched_at,create_time,update_time)",
            "VALUES <foreach collection='items' item='item' separator=','>",
            "(#{item.securityId},#{item.symbol},#{item.conceptCode},#{item.conceptName},#{item.conceptType},#{item.source},#{item.snapshotDate},#{item.effectiveFlag},#{item.fetchedAt},#{item.createTime},#{item.updateTime})",
            "</foreach>",
            "ON DUPLICATE KEY UPDATE concept_name=VALUES(concept_name), effective_flag=VALUES(effective_flag), fetched_at=VALUES(fetched_at), update_time=VALUES(update_time)",
            "</script>"})
    int upsertBatch(@Param("items") List<QuantSecurityConceptEntity> items);

    @Update("UPDATE t_quant_security_concept SET effective_flag = 0, update_time = NOW() WHERE source = #{source}")
    int clearEffective(@Param("source") String source);

    @Update("UPDATE t_quant_security_concept SET effective_flag = 0, update_time = NOW() WHERE source = #{source} AND snapshot_date = #{snapshotDate}")
    int clearSnapshotEffective(@Param("source") String source, @Param("snapshotDate") LocalDate snapshotDate);

    @Update("UPDATE t_quant_security s LEFT JOIN (SELECT security_id, LEFT(GROUP_CONCAT(DISTINCT concept_name ORDER BY concept_name SEPARATOR ','), 2000) AS names FROM t_quant_security_concept WHERE source = #{source} AND snapshot_date = #{snapshotDate} AND effective_flag = 1 GROUP BY security_id) c ON c.security_id = s.security_id SET s.concept_names = CASE WHEN c.names IS NOT NULL THEN c.names ELSE s.concept_names END, s.update_time = CASE WHEN c.names IS NOT NULL THEN NOW() ELSE s.update_time END WHERE s.deleted_flag = 0")
    int aggregateToSecurity(@Param("source") String source, @Param("snapshotDate") LocalDate snapshotDate);

    @Select("SELECT * FROM t_quant_security_concept_sync_task ORDER BY task_id DESC LIMIT 1")
    net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityConceptSyncTaskEntity selectLatestTask();

    @Select("SELECT * FROM t_quant_security_concept_sync_task ORDER BY task_id DESC LIMIT #{limit}")
    List<net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityConceptSyncTaskEntity> selectRecentTasks(
            @Param("limit") int limit);

    @Insert("INSERT INTO t_quant_security_concept_sync_task (task_status,snapshot_date,total_concept_count,processed_concept_count,success_concept_count,failed_concept_count,constituent_count,processed_concept_codes,failed_concept_codes,active_slot,message,start_time,create_time,update_time) VALUES (#{taskStatus},#{snapshotDate},#{totalConceptCount},#{processedConceptCount},#{successConceptCount},#{failedConceptCount},#{constituentCount},#{processedConceptCodes},#{failedConceptCodes},#{activeSlot},#{message},#{startTime},NOW(),NOW())")
    @Options(useGeneratedKeys = true, keyProperty = "taskId")
    int insertTask(net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityConceptSyncTaskEntity task);

    @Update("UPDATE t_quant_security_concept_sync_task SET task_status=#{taskStatus}, total_concept_count=#{totalConceptCount}, processed_concept_count=#{processedConceptCount}, success_concept_count=#{successConceptCount}, failed_concept_count=#{failedConceptCount}, constituent_count=#{constituentCount}, processed_concept_codes=#{processedConceptCodes}, failed_concept_codes=#{failedConceptCodes}, active_slot=#{activeSlot}, current_concept=#{currentConcept}, last_error=#{lastError}, message=#{message}, start_time=#{startTime}, finish_time=#{finishTime}, update_time=NOW() WHERE task_id=#{taskId}")
    int updateTask(net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityConceptSyncTaskEntity task);

    @Update("UPDATE t_quant_security_concept_sync_task SET task_status='PAUSED', active_slot=NULL, current_concept=NULL, message=#{message}, finish_time=NULL, update_time=NOW() WHERE task_status='RUNNING' AND (active_slot IS NULL OR update_time < #{staleBefore})")
    int markInterruptedTasksRecoverable(@Param("staleBefore") LocalDateTime staleBefore,
                                        @Param("message") String message);

    @Update("UPDATE t_quant_security_concept_sync_task SET task_status='RUNNING', active_slot=#{activeSlot}, finish_time=NULL, update_time=NOW() WHERE task_id=#{taskId} AND task_status IN ('PAUSED','FAILED','PARTIAL_SUCCESS') AND active_slot IS NULL")
    int claimTask(@Param("taskId") Long taskId, @Param("activeSlot") String activeSlot);

    @Select("SELECT COUNT(*) FROM t_quant_security_concept WHERE source=#{source} AND snapshot_date=#{snapshotDate} AND effective_flag=1")
    int countSnapshotRows(@Param("source") String source, @Param("snapshotDate") LocalDate snapshotDate);
}
