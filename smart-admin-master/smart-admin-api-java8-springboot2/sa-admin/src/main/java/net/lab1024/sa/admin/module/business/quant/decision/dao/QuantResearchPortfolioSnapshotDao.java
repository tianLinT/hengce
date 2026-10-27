package net.lab1024.sa.admin.module.business.quant.decision.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantResearchPortfolioSnapshotEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface QuantResearchPortfolioSnapshotDao extends BaseMapper<QuantResearchPortfolioSnapshotEntity> {

    @Insert({
            "<script>",
            "INSERT INTO t_quant_research_portfolio_snapshot",
            "(employee_id,baseline_validation_run_id,protocol_version,candidate_code,score_date,security_id,",
            "symbol,security_name,industry_name,rank_no,candidate_score,reference_close,",
            "forward_5_trade_date,forward_5_return_pct,forward_5_relative_pct,",
            "forward_10_trade_date,forward_10_return_pct,forward_10_relative_pct,",
            "forward_20_trade_date,forward_20_return_pct,forward_20_relative_pct,",
            "outcome_status,create_time,update_time) VALUES",
            "<foreach collection='items' item='item' separator=','>",
            "(#{item.employeeId},#{item.baselineValidationRunId},#{item.protocolVersion},#{item.candidateCode},",
            "#{item.scoreDate},#{item.securityId},#{item.symbol},#{item.securityName},#{item.industryName},",
            "#{item.rankNo},#{item.candidateScore},#{item.referenceClose},",
            "#{item.forward5TradeDate},#{item.forward5ReturnPct},#{item.forward5RelativePct},",
            "#{item.forward10TradeDate},#{item.forward10ReturnPct},#{item.forward10RelativePct},",
            "#{item.forward20TradeDate},#{item.forward20ReturnPct},#{item.forward20RelativePct},",
            "#{item.outcomeStatus},#{item.createTime},#{item.updateTime})",
            "</foreach>",
            "ON DUPLICATE KEY UPDATE protocol_version=VALUES(protocol_version),candidate_code=VALUES(candidate_code),",
            "symbol=VALUES(symbol),security_name=VALUES(security_name),industry_name=VALUES(industry_name),",
            "rank_no=VALUES(rank_no),candidate_score=VALUES(candidate_score),reference_close=VALUES(reference_close),",
            "forward_5_trade_date=VALUES(forward_5_trade_date),forward_5_return_pct=VALUES(forward_5_return_pct),",
            "forward_5_relative_pct=VALUES(forward_5_relative_pct),forward_10_trade_date=VALUES(forward_10_trade_date),",
            "forward_10_return_pct=VALUES(forward_10_return_pct),forward_10_relative_pct=VALUES(forward_10_relative_pct),",
            "forward_20_trade_date=VALUES(forward_20_trade_date),forward_20_return_pct=VALUES(forward_20_return_pct),",
            "forward_20_relative_pct=VALUES(forward_20_relative_pct),outcome_status=VALUES(outcome_status),",
            "update_time=VALUES(update_time)",
            "</script>"
    })
    int upsertBatch(@Param("items") List<QuantResearchPortfolioSnapshotEntity> items);

    @Select("SELECT * FROM t_quant_research_portfolio_snapshot " +
            "WHERE employee_id=#{employeeId} AND baseline_validation_run_id=#{baselineRunId} " +
            "ORDER BY score_date,rank_no,snapshot_id")
    List<QuantResearchPortfolioSnapshotEntity> selectBaselineRows(
            @Param("employeeId") Long employeeId, @Param("baselineRunId") Long baselineRunId);
}
