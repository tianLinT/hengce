package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateRankSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateRankSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RecommendationRankingAuditVO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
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
        return save(ownerId, strategyKey, strategyVersionId, securityType, quoteDate, candidates,
                selectedCandidates, false, 0);
    }

    public boolean save(Long ownerId, String strategyKey, Long strategyVersionId, String securityType,
                        LocalDate quoteDate, List<QuantCandidateVO> candidates,
                        List<QuantCandidateVO> selectedCandidates, boolean fullMarketComparable,
                        int industryDiversifyCap) {
        if (quoteDate == null || candidates == null || candidates.isEmpty()) return true;
        Set<Long> selectedIds = selectedCandidates == null ? Collections.emptySet()
                : selectedCandidates.stream().map(QuantCandidateVO::getSecurityId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        LocalDateTime now = LocalDateTime.now();
        Map<Long, Integer> displayRanks = new LinkedHashMap<>();
        if (selectedCandidates != null) {
            for (int index = 0; index < selectedCandidates.size(); index++) {
                QuantCandidateVO selected = selectedCandidates.get(index);
                if (selected != null && selected.getSecurityId() != null) {
                    displayRanks.put(selected.getSecurityId(), index + 1);
                }
            }
        }
        int selectedIndustryCount = selectedCandidates == null ? 0 : (int) selectedCandidates.stream()
                .filter(item -> item != null)
                .map(this::industryKey)
                .distinct()
                .count();
        Map<String, Long> selectedIndustryCounts = selectedCandidates == null ? Collections.emptyMap()
                : selectedCandidates.stream().filter(item -> item != null)
                .collect(Collectors.groupingBy(this::industryKey, LinkedHashMap::new, Collectors.counting()));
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
            row.setFactorScoreJson(factorScoreJson(candidate, fullMarketComparable, industryDiversifyCap,
                    candidates.size(), selectedIds.size(), selectedIndustryCount,
                    selectedIndustryCounts.getOrDefault(industryKey(candidate), 0L).intValue(),
                    displayRanks.get(candidate.getSecurityId())));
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

    private String factorScoreJson(QuantCandidateVO candidate, boolean fullMarketComparable,
                                   int industryDiversifyCap, int qualifiedCount, int selectedCount,
                                   int selectedIndustryCount, int industrySelectedCount,
                                   Integer diversifiedDisplayRank) {
        Map<String, Object> normalized = new LinkedHashMap<>();
        putNormalized(normalized, "TREND", candidate.getTrendScore(), candidate.getTrendMaxScore());
        putNormalized(normalized, "MOMENTUM", candidate.getMomentumScore(), candidate.getMomentumMaxScore());
        putNormalized(normalized, "VOLUME", candidate.getVolumeScore(), candidate.getVolumeMaxScore());
        putNormalized(normalized, "RISK", candidate.getRiskScore(), candidate.getRiskMaxScore());
        putNormalized(normalized, "STABILITY", candidate.getStabilityScore(), candidate.getStabilityMaxScore());
        putNormalized(normalized, "FUNDAMENTAL", candidate.getFundamentalScore(), candidate.getFundamentalMaxScore());
        Map<String, Object> ranking = new LinkedHashMap<>();
        ranking.put("fullMarketComparable", fullMarketComparable);
        ranking.put("marketRank", candidate.getStabilityRank());
        ranking.put("qualifiedCandidateCount", qualifiedCount);
        ranking.put("industryRank", candidate.getIndustryRank());
        ranking.put("industryCandidateCount", candidate.getIndustryCandidateCount());
        ranking.put("marketPercentile", candidate.getMarketPercentile());
        ranking.put("industryPercentile", candidate.getIndustryPercentile());
        ranking.put("industryNeutralPercentile", candidate.getIndustryNeutralPercentile());
        ranking.put("crossSectionStatus", candidate.getCrossSectionStatus());
        ranking.put("rankingNote", candidate.getRankingNote());
        ranking.put("selectedAfterDiversification", diversifiedDisplayRank != null);
        ranking.put("diversifiedDisplayRank", diversifiedDisplayRank);
        ranking.put("selectedCandidateCount", selectedCount);
        ranking.put("selectedIndustryCount", selectedIndustryCount);
        ranking.put("industrySelectedCount", industrySelectedCount);
        ranking.put("industryDiversifyCap", industryDiversifyCap);
        normalized.put("_ranking", ranking);
        return normalized.isEmpty() ? null : JSON.toJSONString(normalized);
    }

    private void putNormalized(Map<String, Object> target, String code, Integer score, Integer maximum) {
        if (score == null || maximum == null || maximum <= 0) return;
        int value = (int) Math.round(score * 100D / maximum);
        target.put(code, Math.max(0, Math.min(100, value)));
    }

    public RankingAuditResult loadRankingAudit(Long ownerId, Long strategyVersionId, String securityType,
                                                LocalDate quoteDate, Long securityId) {
        if (quoteDate == null || securityId == null || securityType == null) {
            return RankingAuditResult.missing(true, "缺少候选排名查询上下文");
        }
        String strategyKey = strategyVersionId == null ? "CURRENT" : "VERSION:" + strategyVersionId;
        try {
            Long sourceOwnerId = safeOwner(ownerId);
            List<QuantCandidateRankSnapshotEntity> rows = snapshotDao.selectAuditBatch(
                    sourceOwnerId, strategyKey, securityType, quoteDate);
            if ((rows == null || rows.isEmpty()) && sourceOwnerId != 0L) {
                sourceOwnerId = 0L;
                rows = snapshotDao.selectAuditBatch(sourceOwnerId, strategyKey, securityType, quoteDate);
            }
            if (rows == null || rows.isEmpty()) return RankingAuditResult.missing(true, "同日候选排名快照不存在");
            QuantCandidateRankSnapshotEntity target = rows.stream()
                    .filter(item -> securityId.equals(item.getSecurityId()))
                    .findFirst().orElse(null);
            if (target == null) return RankingAuditResult.missing(true, "该标的未进入同日达标候选横截面");
            RecommendationRankingAuditVO audit = parseRankingAudit(target);
            if (audit == null) return RankingAuditResult.missing(true, "候选排名快照缺少横截面证据");
            audit.setEvidenceAvailable(true);
            audit.setEvidenceSource(sourceOwnerId == 0L
                    ? "SYSTEM_CANDIDATE_RANK_SNAPSHOT" : "USER_CANDIDATE_RANK_SNAPSHOT");
            audit.setDiversificationNote(Boolean.TRUE.equals(audit.getSelectedAfterDiversification())
                    ? "已进入行业分散后的展示候选，展示排名为" + audit.getDiversifiedDisplayRank()
                    : "未进入行业分散后的展示候选；全量达标排名仍保留用于审计");
            return new RankingAuditResult(audit, true, null);
        } catch (Exception e) {
            log.warn("load candidate ranking audit failed", e);
            return RankingAuditResult.missing(false, "候选排名快照存储不可用");
        }
    }

    @SuppressWarnings("unchecked")
    private RecommendationRankingAuditVO parseRankingAudit(QuantCandidateRankSnapshotEntity row) {
        if (row.getFactorScoreJson() == null || row.getFactorScoreJson().trim().isEmpty()) return null;
        try {
            Map<String, Object> root = JSON.parseObject(row.getFactorScoreJson(), Map.class);
            Object value = root.get("_ranking");
            if (!(value instanceof Map)) return null;
            return JSON.parseObject(JSON.toJSONString(value), RecommendationRankingAuditVO.class);
        } catch (Exception e) {
            return null;
        }
    }

    private String industryKey(QuantCandidateVO candidate) {
        if (candidate != null && "ETF".equalsIgnoreCase(candidate.getSecurityType())) return "ETF";
        return candidate == null ? "行业待补充" : StringUtils.defaultIfBlank(candidate.getIndustryName(), "行业待补充").trim();
    }

    public static class RankingAuditResult {
        private final RecommendationRankingAuditVO audit;
        private final boolean storageAvailable;
        private final String note;

        RankingAuditResult(RecommendationRankingAuditVO audit, boolean storageAvailable, String note) {
            this.audit = audit;
            this.storageAvailable = storageAvailable;
            this.note = note;
        }

        static RankingAuditResult missing(boolean storageAvailable, String note) {
            RecommendationRankingAuditVO audit = new RecommendationRankingAuditVO();
            audit.setEvidenceAvailable(false);
            audit.setEvidenceSource("CANDIDATE_RANK_SNAPSHOT");
            audit.setDiversificationNote(note);
            return new RankingAuditResult(audit, storageAvailable, note);
        }

        public RecommendationRankingAuditVO getAudit() { return audit; }
        public boolean isStorageAvailable() { return storageAvailable; }
        public String getNote() { return note; }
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
