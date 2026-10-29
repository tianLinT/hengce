package net.lab1024.sa.admin.module.business.quant.decision.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateManualReviewEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface QuantCandidateManualReviewDao extends BaseMapper<QuantCandidateManualReviewEntity> {

    @Insert("INSERT INTO t_quant_candidate_manual_review " +
            "(employee_id, security_type, quote_date, security_id, symbol, security_name, industry_name, " +
            "review_status, review_note, recommendation_action_status, manual_review_readiness_score, snapshot_json, create_time, update_time) " +
            "VALUES (#{item.employeeId}, #{item.securityType}, #{item.quoteDate}, #{item.securityId}, #{item.symbol}, " +
            "#{item.securityName}, #{item.industryName}, #{item.reviewStatus}, #{item.reviewNote}, " +
            "#{item.recommendationActionStatus}, #{item.manualReviewReadinessScore}, #{item.snapshotJson}, " +
            "#{item.createTime}, #{item.updateTime}) " +
            "ON DUPLICATE KEY UPDATE symbol=VALUES(symbol), security_name=VALUES(security_name), " +
            "industry_name=VALUES(industry_name), review_status=VALUES(review_status), review_note=VALUES(review_note), " +
            "recommendation_action_status=VALUES(recommendation_action_status), " +
            "manual_review_readiness_score=VALUES(manual_review_readiness_score), snapshot_json=VALUES(snapshot_json), " +
            "update_time=VALUES(update_time)")
    int upsert(@Param("item") QuantCandidateManualReviewEntity item);

    @Select("SELECT * FROM t_quant_candidate_manual_review WHERE employee_id=#{employeeId} " +
            "AND security_type=#{securityType} AND quote_date=#{quoteDate} ORDER BY update_time DESC, review_id DESC")
    List<QuantCandidateManualReviewEntity> selectByQuoteDate(@Param("employeeId") Long employeeId,
                                                              @Param("securityType") String securityType,
                                                              @Param("quoteDate") LocalDate quoteDate);

    @Select("SELECT * FROM t_quant_candidate_manual_review WHERE employee_id=#{employeeId} " +
            "AND security_type=#{securityType} AND quote_date=#{quoteDate} AND security_id=#{securityId} LIMIT 1")
    QuantCandidateManualReviewEntity selectOneByKey(@Param("employeeId") Long employeeId,
                                                     @Param("securityType") String securityType,
                                                     @Param("quoteDate") LocalDate quoteDate,
                                                     @Param("securityId") Long securityId);

    @Select("SELECT * FROM t_quant_candidate_manual_review WHERE employee_id=#{employeeId} " +
            "AND security_type=#{securityType} AND quote_date >= #{startDate} ORDER BY quote_date, review_id")
    List<QuantCandidateManualReviewEntity> selectByDateRange(@Param("employeeId") Long employeeId,
                                                              @Param("securityType") String securityType,
                                                              @Param("startDate") LocalDate startDate);
}
