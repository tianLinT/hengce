package net.lab1024.sa.admin.module.business.quant.decision.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateRankSnapshotEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface QuantCandidateRankSnapshotDao extends BaseMapper<QuantCandidateRankSnapshotEntity> {

    @Select({
            "<script>",
            "SELECT * FROM t_quant_candidate_rank_snapshot",
            "WHERE owner_id = #{ownerId} AND strategy_key = #{strategyKey}",
            "  AND security_type = #{securityType}",
            "  AND quote_date BETWEEN #{startDate} AND #{endDate}",
            "  AND security_id IN",
            "  <foreach collection='securityIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>",
            "ORDER BY security_id, quote_date DESC, snapshot_id DESC",
            "</script>"
    })
    List<QuantCandidateRankSnapshotEntity> selectHistory(
            @Param("ownerId") Long ownerId,
            @Param("strategyKey") String strategyKey,
            @Param("securityType") String securityType,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("securityIds") List<Long> securityIds);

    @Insert({
            "<script>",
            "INSERT INTO t_quant_candidate_rank_snapshot",
            "(owner_id, strategy_key, strategy_version_id, security_type, quote_date, security_id,",
            " industry_name, quote_close,",
            " raw_recommendation_score, multi_horizon_score, stable_recommendation_score, rank_no,",
            " selected_flag, confidence_score, factor_score_json, observation_days, stability_status, invalidation_note,",
            " challenger_model_version, challenger_prediction_pct, challenger_confidence,",
            " outcome_status, create_time, update_time)",
            "VALUES",
            "<foreach collection='items' item='item' separator=','>",
            "(#{item.ownerId}, #{item.strategyKey}, #{item.strategyVersionId}, #{item.securityType},",
            " #{item.quoteDate}, #{item.securityId}, #{item.industryName}, #{item.quoteClose},",
            " #{item.rawRecommendationScore}, #{item.multiHorizonScore},",
            " #{item.stableRecommendationScore}, #{item.rankNo}, #{item.selectedFlag}, #{item.confidenceScore},",
            " #{item.factorScoreJson},",
            " #{item.observationDays}, #{item.stabilityStatus}, #{item.invalidationNote},",
            " #{item.challengerModelVersion}, #{item.challengerPredictionPct}, #{item.challengerConfidence},",
            " #{item.outcomeStatus}, #{item.createTime}, #{item.updateTime})",
            "</foreach>",
            "ON DUPLICATE KEY UPDATE",
            "strategy_version_id = VALUES(strategy_version_id),",
            "raw_recommendation_score = VALUES(raw_recommendation_score),",
            "multi_horizon_score = VALUES(multi_horizon_score),",
            "stable_recommendation_score = VALUES(stable_recommendation_score),",
            "industry_name = VALUES(industry_name), quote_close = VALUES(quote_close),",
            "rank_no = VALUES(rank_no), selected_flag = VALUES(selected_flag),",
            "confidence_score = VALUES(confidence_score), factor_score_json = VALUES(factor_score_json),",
            "observation_days = VALUES(observation_days),",
            "stability_status = VALUES(stability_status), invalidation_note = VALUES(invalidation_note),",
            "challenger_model_version = VALUES(challenger_model_version),",
            "challenger_prediction_pct = VALUES(challenger_prediction_pct),",
            "challenger_confidence = VALUES(challenger_confidence), update_time = VALUES(update_time)",
            "</script>"
    })
    int upsertBatch(@Param("items") List<QuantCandidateRankSnapshotEntity> items);

    @Select({
            "SELECT * FROM t_quant_candidate_rank_snapshot",
            "WHERE owner_id = #{ownerId} AND strategy_key = #{strategyKey}",
            "  AND security_type = #{securityType} AND quote_date = #{quoteDate}",
            "ORDER BY rank_no, snapshot_id"
    })
    List<QuantCandidateRankSnapshotEntity> selectAuditBatch(
            @Param("ownerId") Long ownerId,
            @Param("strategyKey") String strategyKey,
            @Param("securityType") String securityType,
            @Param("quoteDate") LocalDate quoteDate);

    @Select("SELECT * FROM t_quant_candidate_rank_snapshot " +
            "WHERE selected_flag = 1 AND quote_date < #{latestDate} " +
            "AND (forward_5_return_pct IS NULL OR forward_10_return_pct IS NULL " +
            "OR forward_20_return_pct IS NULL) " +
            "ORDER BY COALESCE(outcome_update_time, '1970-01-01'), quote_date, snapshot_id LIMIT #{limit}")
    List<QuantCandidateRankSnapshotEntity> selectPendingOutcomes(@Param("latestDate") LocalDate latestDate,
                                                                  @Param("limit") int limit);

    @Select({
            "<script>",
            "SELECT * FROM t_quant_candidate_rank_snapshot",
            "WHERE owner_id = 0 AND selected_flag = 1",
            "  AND quote_date &gt;= #{startDate}",
            "<if test=\"securityType != null and securityType != '' and securityType != 'ALL'\">",
            "  AND security_type = #{securityType}",
            "</if>",
            "ORDER BY quote_date, rank_no, snapshot_id",
            "</script>"
    })
    List<QuantCandidateRankSnapshotEntity> selectForwardValidationRows(
            @Param("securityType") String securityType,
            @Param("startDate") LocalDate startDate);

    @Select({
            "SELECT snapshot.* FROM t_quant_candidate_rank_snapshot snapshot",
            "INNER JOIN (",
            "  SELECT security_type, MAX(quote_date) AS quote_date",
            "  FROM t_quant_candidate_rank_snapshot",
            "  WHERE owner_id = 0 AND selected_flag = 1",
            "  GROUP BY security_type",
            ") latest ON latest.security_type = snapshot.security_type AND latest.quote_date = snapshot.quote_date",
            "WHERE snapshot.owner_id = 0 AND snapshot.selected_flag = 1",
            "ORDER BY snapshot.rank_no, snapshot.security_type, snapshot.snapshot_id"
    })
    List<QuantCandidateRankSnapshotEntity> selectLatestSystemSelected();
}
