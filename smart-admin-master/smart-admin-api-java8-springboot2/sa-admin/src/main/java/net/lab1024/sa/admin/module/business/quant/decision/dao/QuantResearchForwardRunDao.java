package net.lab1024.sa.admin.module.business.quant.decision.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantResearchForwardRunEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface QuantResearchForwardRunDao extends BaseMapper<QuantResearchForwardRunEntity> {

    @Select("SELECT * FROM t_quant_research_forward_run WHERE employee_id=#{employeeId} " +
            "ORDER BY update_time DESC, forward_run_id DESC LIMIT 1")
    QuantResearchForwardRunEntity selectLatest(@Param("employeeId") Long employeeId);

    @Insert("INSERT INTO t_quant_research_forward_run " +
            "(employee_id,baseline_validation_run_id,protocol_version,baseline_method_version,security_type," +
            "baseline_end_date,observation_end_date,sample_security_count,available_date_count,retained_date_count," +
            "checkpoint_status,conclusion,result_json,create_time,update_time) VALUES " +
            "(#{item.employeeId},#{item.baselineValidationRunId},#{item.protocolVersion},#{item.baselineMethodVersion}," +
            "#{item.securityType},#{item.baselineEndDate},#{item.observationEndDate},#{item.sampleSecurityCount}," +
            "#{item.availableDateCount},#{item.retainedDateCount},#{item.checkpointStatus},#{item.conclusion}," +
            "#{item.resultJson},#{item.createTime},#{item.updateTime}) " +
            "ON DUPLICATE KEY UPDATE protocol_version=VALUES(protocol_version)," +
            "baseline_method_version=VALUES(baseline_method_version),security_type=VALUES(security_type)," +
            "sample_security_count=VALUES(sample_security_count),available_date_count=VALUES(available_date_count)," +
            "retained_date_count=VALUES(retained_date_count),checkpoint_status=VALUES(checkpoint_status)," +
            "conclusion=VALUES(conclusion),result_json=VALUES(result_json),update_time=VALUES(update_time)")
    int upsert(@Param("item") QuantResearchForwardRunEntity item);
}
