package net.lab1024.sa.admin.module.business.quant.decision.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantResearchPromotionReviewEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface QuantResearchPromotionReviewDao extends BaseMapper<QuantResearchPromotionReviewEntity> {

    @Select("SELECT * FROM t_quant_research_promotion_review WHERE employee_id=#{employeeId} " +
            "AND forward_run_id=#{forwardRunId} ORDER BY review_id DESC LIMIT 1")
    QuantResearchPromotionReviewEntity selectLatestForRun(@Param("employeeId") Long employeeId,
                                                            @Param("forwardRunId") Long forwardRunId);

    @Select("SELECT * FROM t_quant_research_promotion_review WHERE employee_id=#{employeeId} " +
            "ORDER BY review_id DESC LIMIT #{limit}")
    List<QuantResearchPromotionReviewEntity> selectRecent(@Param("employeeId") Long employeeId,
                                                           @Param("limit") int limit);
}
