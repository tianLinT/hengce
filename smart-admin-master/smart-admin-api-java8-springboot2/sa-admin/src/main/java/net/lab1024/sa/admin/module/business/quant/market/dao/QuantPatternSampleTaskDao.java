package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternSampleTaskEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface QuantPatternSampleTaskDao extends BaseMapper<QuantPatternSampleTaskEntity> {
    @Select("SELECT * FROM t_quant_pattern_sample_task WHERE employee_id=#{employeeId} ORDER BY create_time DESC LIMIT #{limit}")
    List<QuantPatternSampleTaskEntity> selectByEmployee(@Param("employeeId") Long employeeId, @Param("limit") int limit);

    @Select("SELECT * FROM t_quant_pattern_sample_task ORDER BY task_id DESC LIMIT #{limit}")
    List<QuantPatternSampleTaskEntity> selectRecentTasks(@Param("limit") int limit);

    @Update("UPDATE t_quant_pattern_sample_task SET total_count=#{item.totalCount}, processed_count=#{item.processedCount}, " +
            "success_count=#{item.successCount}, failed_count=#{item.failedCount}, skipped_count=#{item.skippedCount}, " +
            "task_status=#{item.taskStatus}, current_symbol=#{item.currentSymbol}, message=#{item.message}, " +
            "last_error=#{item.lastError}, start_time=#{item.startTime}, finish_time=#{item.finishTime}, update_time=#{item.updateTime} " +
            "WHERE task_id=#{item.taskId}")
    int updateProgress(@Param("item") QuantPatternSampleTaskEntity item);

    @Update("UPDATE t_quant_pattern_sample_task SET task_status='PAUSED', current_symbol=NULL, " +
            "message=#{message}, finish_time=NULL, update_time=NOW() WHERE task_status IN ('RUNNING','RETRYING')")
    int markInterruptedTasksPaused(@Param("message") String message);
}
