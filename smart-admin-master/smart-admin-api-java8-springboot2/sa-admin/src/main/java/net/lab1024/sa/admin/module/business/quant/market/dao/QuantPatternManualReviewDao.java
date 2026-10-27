package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternManualReviewEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface QuantPatternManualReviewDao extends BaseMapper<QuantPatternManualReviewEntity> {

    @Insert("INSERT INTO t_quant_pattern_manual_review " +
            "(employee_id, review_source, sample_task_id, sample_strata, security_id, symbol, security_name, security_type, period, adjust_type, analysis_date, " +
            "pattern_type, pattern_name, direction, signal_state, confidence, review_conclusion, review_conclusion_label, " +
            "reliability_status, reliability_label, reliability_sample_count, reliability_hit_rate_pct, " +
            "reliability_average_return_pct, reliability_false_breakout_rate_pct, risk_reward_ratio, " +
            "factor_alignment_status, factor_score, higher_period_status, market_regime, review_note, snapshot_json, " +
            "create_time, update_time) VALUES " +
            "(#{item.employeeId}, #{item.reviewSource}, #{item.sampleTaskId}, #{item.sampleStrata}, #{item.securityId}, #{item.symbol}, #{item.securityName}, #{item.securityType}, " +
            "#{item.period}, #{item.adjustType}, #{item.analysisDate}, #{item.patternType}, #{item.patternName}, " +
            "#{item.direction}, #{item.signalState}, #{item.confidence}, #{item.reviewConclusion}, " +
            "#{item.reviewConclusionLabel}, #{item.reliabilityStatus}, #{item.reliabilityLabel}, " +
            "#{item.reliabilitySampleCount}, #{item.reliabilityHitRatePct}, #{item.reliabilityAverageReturnPct}, " +
            "#{item.reliabilityFalseBreakoutRatePct}, #{item.riskRewardRatio}, #{item.factorAlignmentStatus}, " +
            "#{item.factorScore}, #{item.higherPeriodStatus}, #{item.marketRegime}, #{item.reviewNote}, " +
            "#{item.snapshotJson}, #{item.createTime}, #{item.updateTime}) " +
            "ON DUPLICATE KEY UPDATE review_source=VALUES(review_source), sample_task_id=VALUES(sample_task_id), " +
            "sample_strata=VALUES(sample_strata), symbol=VALUES(symbol), security_name=VALUES(security_name), " +
            "security_type=VALUES(security_type), pattern_name=VALUES(pattern_name), direction=VALUES(direction), " +
            "signal_state=VALUES(signal_state), confidence=VALUES(confidence), " +
            "review_conclusion=VALUES(review_conclusion), review_conclusion_label=VALUES(review_conclusion_label), " +
            "reliability_status=VALUES(reliability_status), reliability_label=VALUES(reliability_label), " +
            "reliability_sample_count=VALUES(reliability_sample_count), " +
            "reliability_hit_rate_pct=VALUES(reliability_hit_rate_pct), " +
            "reliability_average_return_pct=VALUES(reliability_average_return_pct), " +
            "reliability_false_breakout_rate_pct=VALUES(reliability_false_breakout_rate_pct), " +
            "risk_reward_ratio=VALUES(risk_reward_ratio), factor_alignment_status=VALUES(factor_alignment_status), " +
            "factor_score=VALUES(factor_score), higher_period_status=VALUES(higher_period_status), " +
            "market_regime=VALUES(market_regime), review_note=VALUES(review_note), " +
            "snapshot_json=VALUES(snapshot_json), update_time=VALUES(update_time)")
    @Options(useGeneratedKeys = true, keyProperty = "item.reviewId", keyColumn = "review_id")
    int upsert(@Param("item") QuantPatternManualReviewEntity item);

    @Select("SELECT * FROM t_quant_pattern_manual_review WHERE employee_id=#{employeeId} " +
            "AND (forward20_matured_flag IS NULL OR forward20_matured_flag = 0) " +
            "ORDER BY analysis_date ASC, review_id ASC LIMIT #{limit}")
    List<QuantPatternManualReviewEntity> selectPendingForward(@Param("employeeId") Long employeeId,
                                                              @Param("limit") int limit);

    @Update("UPDATE t_quant_pattern_manual_review SET " +
            "forward5_date=#{item.forward5Date}, forward5_return_pct=#{item.forward5ReturnPct}, " +
            "forward5_direction_return_pct=#{item.forward5DirectionReturnPct}, forward5_matured_flag=#{item.forward5MaturedFlag}, " +
            "forward10_date=#{item.forward10Date}, forward10_return_pct=#{item.forward10ReturnPct}, " +
            "forward10_direction_return_pct=#{item.forward10DirectionReturnPct}, forward10_matured_flag=#{item.forward10MaturedFlag}, " +
            "forward20_date=#{item.forward20Date}, forward20_return_pct=#{item.forward20ReturnPct}, " +
            "forward20_direction_return_pct=#{item.forward20DirectionReturnPct}, forward20_matured_flag=#{item.forward20MaturedFlag}, " +
            "forward_update_time=#{item.forwardUpdateTime}, update_time=#{item.updateTime} " +
            "WHERE review_id=#{item.reviewId} AND employee_id=#{item.employeeId}")
    int updateForwardOutcome(@Param("item") QuantPatternManualReviewEntity item);

    @Select("SELECT * FROM t_quant_pattern_manual_review WHERE employee_id=#{employeeId} " +
            "AND COALESCE(review_source,'MANUAL')='MANUAL' " +
            "ORDER BY analysis_date DESC, review_id DESC LIMIT #{limit}")
    List<QuantPatternManualReviewEntity> selectByEmployee(@Param("employeeId") Long employeeId,
                                                          @Param("limit") int limit);
}
