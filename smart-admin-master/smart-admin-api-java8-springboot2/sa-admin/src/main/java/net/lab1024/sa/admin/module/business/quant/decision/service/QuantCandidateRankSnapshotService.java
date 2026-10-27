package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateRankSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateRankSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 候选排名历史读写；未执行增量 SQL 时自动降级，不阻断候选扫描。 */
@Slf4j
@Service
public class QuantCandidateRankSnapshotService {

    private static final int BATCH_SIZE = 300;

    @Resource
    private QuantCandidateRankSnapshotDao snapshotDao;

    public HistoryResult load(Long ownerId, String strategyKey, String securityType,
                              LocalDate quoteDate, List<Long> securityIds) {
        if (quoteDate == null || securityIds == null || securityIds.isEmpty()) {
            return new HistoryResult(Collections.emptyMap(), true);
        }
        Map<Long, List<QuantCandidateRankSnapshotEntity>> result = new LinkedHashMap<>();
        Set<Long> requestedIds = securityIds.stream().filter(item -> item != null)
                .collect(Collectors.toSet());
        LocalDate startDate = quoteDate.minusDays(90);
        try {
            for (int from = 0; from < securityIds.size(); from += BATCH_SIZE) {
                List<Long> batch = securityIds.subList(from, Math.min(from + BATCH_SIZE, securityIds.size()));
                List<QuantCandidateRankSnapshotEntity> rows = snapshotDao.selectHistory(
                        safeOwner(ownerId), strategyKey, securityType, startDate,
                        quoteDate.minusDays(1), batch);
                if (rows == null) continue;
                for (QuantCandidateRankSnapshotEntity row : rows) {
                    // DAO 已按候选集合和日期过滤，服务层再挡一次脏快照，避免污染连续性和换手惩罚。
                    if (row == null || row.getSecurityId() == null || !requestedIds.contains(row.getSecurityId())
                            || row.getQuoteDate() == null || row.getQuoteDate().isBefore(startDate)
                            || !row.getQuoteDate().isBefore(quoteDate)) {
                        continue;
                    }
                    result.computeIfAbsent(row.getSecurityId(), key -> new ArrayList<>()).add(row);
                }
            }
            result.values().forEach(this::sortHistoryRows);
            return new HistoryResult(result, true);
        } catch (Exception e) {
            log.warn("load candidate rank history failed, stability ranking degraded", e);
            return new HistoryResult(Collections.emptyMap(), false);
        }
    }

    public boolean save(Long ownerId, String strategyKey, Long strategyVersionId, String securityType,
                        LocalDate quoteDate, List<QuantCandidateVO> candidates,
                        List<QuantCandidateVO> selectedCandidates) {
        if (quoteDate == null || candidates == null || candidates.isEmpty()) return true;
        Set<Long> selectedIds = selectedCandidates == null ? Collections.emptySet()
                : selectedCandidates.stream().map(QuantCandidateVO::getSecurityId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        LocalDateTime now = LocalDateTime.now();
        List<QuantCandidateRankSnapshotEntity> rows = new ArrayList<>();
        for (QuantCandidateVO candidate : candidates) {
            if (candidate == null || candidate.getSecurityId() == null) continue;
            QuantCandidateRankSnapshotEntity row = new QuantCandidateRankSnapshotEntity();
            row.setOwnerId(safeOwner(ownerId));
            row.setStrategyKey(strategyKey);
            row.setStrategyVersionId(strategyVersionId);
            row.setSecurityType(securityType);
            row.setQuoteDate(quoteDate);
            row.setSecurityId(candidate.getSecurityId());
            row.setIndustryName(StringUtils.abbreviate(candidate.getIndustryName(), 100));
            row.setQuoteClose(candidate.getClosePrice());
            row.setRawRecommendationScore(candidate.getRawRecommendationScore());
            row.setMultiHorizonScore(candidate.getMultiHorizonScore());
            row.setStableRecommendationScore(candidate.getStabilityAdjustedScore());
            row.setRankNo(candidate.getStabilityRank());
            row.setSelectedFlag(selectedIds.contains(candidate.getSecurityId()));
            row.setConfidenceScore(candidate.getRecommendationConfidence());
            row.setFactorScoreJson(factorScoreJson(candidate));
            row.setObservationDays(candidate.getObservationDays());
            row.setStabilityStatus(candidate.getStabilityStatus());
            row.setInvalidationNote(candidate.getInvalidationReasons() == null ? null
                    : StringUtils.abbreviate(String.join("；", candidate.getInvalidationReasons()), 1000));
            row.setChallengerModelVersion(candidate.getChallengerModelVersion());
            row.setChallengerPredictionPct(candidate.getChallengerPredictionPct());
            row.setChallengerConfidence(candidate.getChallengerConfidence());
            row.setOutcomeStatus("PENDING");
            row.setCreateTime(now);
            row.setUpdateTime(now);
            rows.add(row);
        }
        try {
            for (int from = 0; from < rows.size(); from += BATCH_SIZE) {
                snapshotDao.upsertBatch(rows.subList(from, Math.min(from + BATCH_SIZE, rows.size())));
            }
            return true;
        } catch (Exception e) {
            log.warn("save candidate rank snapshot failed, check P1-B upgrade SQL", e);
            return false;
        }
    }

    private Long safeOwner(Long ownerId) {
        return ownerId == null ? 0L : ownerId;
    }

    /** DAO 当前按日期倒序返回，但服务层不依赖存储排序，确保第一条永远是最近快照。 */
    private void sortHistoryRows(List<QuantCandidateRankSnapshotEntity> rows) {
        rows.sort(Comparator.comparing(QuantCandidateRankSnapshotEntity::getQuoteDate,
                        Comparator.reverseOrder())
                .thenComparing(QuantCandidateRankSnapshotEntity::getSnapshotId,
                        Comparator.nullsLast(Comparator.reverseOrder())));
    }

    /** 最新一批系统正式候选，供盘中主动监控复用；快照表不可用时明确降级。 */
    public LatestSelectedResult loadLatestSystemSelected() {
        try {
            List<QuantCandidateRankSnapshotEntity> rows = snapshotDao.selectLatestSystemSelected();
            return new LatestSelectedResult(rows == null ? Collections.emptyList() : rows, true);
        } catch (Exception e) {
            log.warn("load latest system candidates failed, active candidate monitoring degraded", e);
            return new LatestSelectedResult(Collections.emptyList(), false);
        }
    }

    private String factorScoreJson(QuantCandidateVO candidate) {
        Map<String, Integer> normalized = new LinkedHashMap<>();
        putNormalized(normalized, "TREND", candidate.getTrendScore(), candidate.getTrendMaxScore());
        putNormalized(normalized, "MOMENTUM", candidate.getMomentumScore(), candidate.getMomentumMaxScore());
        putNormalized(normalized, "VOLUME", candidate.getVolumeScore(), candidate.getVolumeMaxScore());
        putNormalized(normalized, "RISK", candidate.getRiskScore(), candidate.getRiskMaxScore());
        putNormalized(normalized, "STABILITY", candidate.getStabilityScore(), candidate.getStabilityMaxScore());
        putNormalized(normalized, "FUNDAMENTAL", candidate.getFundamentalScore(), candidate.getFundamentalMaxScore());
        return normalized.isEmpty() ? null : JSON.toJSONString(normalized);
    }

    private void putNormalized(Map<String, Integer> target, String code, Integer score, Integer maximum) {
        if (score == null || maximum == null || maximum <= 0) return;
        int value = (int) Math.round(score * 100D / maximum);
        target.put(code, Math.max(0, Math.min(100, value)));
    }

    public static class HistoryResult {
        private final Map<Long, List<QuantCandidateRankSnapshotEntity>> histories;
        private final boolean storageAvailable;

        HistoryResult(Map<Long, List<QuantCandidateRankSnapshotEntity>> histories, boolean storageAvailable) {
            this.histories = histories;
            this.storageAvailable = storageAvailable;
        }

        public Map<Long, List<QuantCandidateRankSnapshotEntity>> getHistories() {
            return histories;
        }

        public boolean isStorageAvailable() {
            return storageAvailable;
        }
    }


    public static class LatestSelectedResult {
        private final List<QuantCandidateRankSnapshotEntity> candidates;
        private final boolean storageAvailable;

        LatestSelectedResult(List<QuantCandidateRankSnapshotEntity> candidates, boolean storageAvailable) {
            this.candidates = candidates;
            this.storageAvailable = storageAvailable;
        }

        public List<QuantCandidateRankSnapshotEntity> getCandidates() {
            return candidates;
        }

        public boolean isStorageAvailable() {
            return storageAvailable;
        }
    }
}
