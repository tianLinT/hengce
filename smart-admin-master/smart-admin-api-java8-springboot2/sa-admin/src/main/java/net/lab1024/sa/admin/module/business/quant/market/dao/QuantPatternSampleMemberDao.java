package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternSampleMemberEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface QuantPatternSampleMemberDao extends BaseMapper<QuantPatternSampleMemberEntity> {
    @Insert({"<script>", "INSERT INTO t_quant_pattern_sample_member",
            "(task_id, security_id, symbol, security_name, industry_code, industry_name, strata_key, member_status, create_time, update_time)",
            "VALUES <foreach collection='items' item='item' separator=','>",
            "(#{item.taskId}, #{item.securityId}, #{item.symbol}, #{item.securityName}, #{item.industryCode}, #{item.industryName}, #{item.strataKey}, #{item.memberStatus}, #{item.createTime}, #{item.updateTime})",
            "</foreach>",
            "ON DUPLICATE KEY UPDATE industry_code=VALUES(industry_code), industry_name=VALUES(industry_name), strata_key=VALUES(strata_key), update_time=VALUES(update_time)",
            "</script>"})
    int insertBatch(@Param("items") List<QuantPatternSampleMemberEntity> items);

    @Update("UPDATE t_quant_pattern_sample_member SET member_status=#{item.memberStatus}, failure_reason=#{item.failureReason}, review_id=#{item.reviewId}, update_time=#{item.updateTime} WHERE member_id=#{item.memberId}")
    int updateResult(@Param("item") QuantPatternSampleMemberEntity item);

    @Select("SELECT * FROM t_quant_pattern_sample_member WHERE task_id=#{taskId} ORDER BY member_id")
    List<QuantPatternSampleMemberEntity> selectByTask(@Param("taskId") Long taskId);

    @Select("SELECT * FROM t_quant_pattern_sample_member WHERE task_id=#{taskId} AND member_status='FAILED' ORDER BY member_id")
    List<QuantPatternSampleMemberEntity> selectFailedByTask(@Param("taskId") Long taskId);

    @Select("SELECT * FROM t_quant_pattern_sample_member WHERE task_id=#{taskId} AND member_status='PENDING' ORDER BY member_id")
    List<QuantPatternSampleMemberEntity> selectPendingByTask(@Param("taskId") Long taskId);
}
