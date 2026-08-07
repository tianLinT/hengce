package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 对同一区间的重复形态进行裁决，避免子结构重复成为独立主信号。 */
final class QuantPatternCandidateResolver {

    private static final Map<String, Integer> STRUCTURE_PRIORITY = new HashMap<>();

    static {
        STRUCTURE_PRIORITY.put("HEAD_SHOULDERS_TOP", 50);
        STRUCTURE_PRIORITY.put("INVERSE_HEAD_SHOULDERS", 50);
        STRUCTURE_PRIORITY.put("TRIPLE_TOP", 45);
        STRUCTURE_PRIORITY.put("TRIPLE_BOTTOM", 45);
        STRUCTURE_PRIORITY.put("DOUBLE_TOP", 35);
        STRUCTURE_PRIORITY.put("DOUBLE_BOTTOM", 35);
        STRUCTURE_PRIORITY.put("ISLAND_TOP", 32);
        STRUCTURE_PRIORITY.put("ISLAND_BOTTOM", 32);
    }

    List<QuantPatternAnalysisVO> resolve(List<QuantPatternAnalysisVO> source, QuantPatternStrategyConfig config) {
        List<QuantPatternAnalysisVO> ordered = new ArrayList<>(source);
        ordered.sort(candidateComparator());
        List<QuantPatternAnalysisVO> result = new ArrayList<>();
        for (QuantPatternAnalysisVO candidate : ordered) {
            QuantPatternAnalysisVO duplicate = findSameDirectionOverlap(result, candidate, config.getOverlapThreshold());
            if (duplicate == null) {
                result.add(candidate);
            } else {
                duplicate.getEvidence().add("重叠裁决：同区间的" + candidate.getPatternName()
                        + "作为子结构合并，不重复生成主信号");
            }
        }
        appendOppositeDirectionConflicts(result, config.getOverlapThreshold());
        return result;
    }

    private Comparator<QuantPatternAnalysisVO> candidateComparator() {
        return Comparator.comparingInt(this::statePriority).reversed()
                .thenComparing(Comparator.comparingInt(this::structurePriority).reversed())
                .thenComparing(Comparator.comparingInt((QuantPatternAnalysisVO item) -> item.getConfidence() == null ? 0 : item.getConfidence()).reversed());
    }

    private QuantPatternAnalysisVO findSameDirectionOverlap(List<QuantPatternAnalysisVO> accepted,
            QuantPatternAnalysisVO candidate, double threshold) {
        for (QuantPatternAnalysisVO current : accepted) {
            if (current.getDirection() != null && current.getDirection().equals(candidate.getDirection())
                    && overlap(current, candidate) >= threshold) return current;
        }
        return null;
    }

    private void appendOppositeDirectionConflicts(List<QuantPatternAnalysisVO> candidates, double threshold) {
        for (int left = 0; left < candidates.size(); left++) {
            for (int right = left + 1; right < candidates.size(); right++) {
                QuantPatternAnalysisVO first = candidates.get(left);
                QuantPatternAnalysisVO second = candidates.get(right);
                if (first.getDirection() == null || first.getDirection().equals(second.getDirection())) continue;
                if (overlap(first, second) < threshold) continue;
                String note = "同一区间存在反向形态冲突：" + first.getPatternName() + " / " + second.getPatternName();
                first.getRisks().add(note);
                second.getRisks().add(note);
            }
        }
    }

    private double overlap(QuantPatternAnalysisVO first, QuantPatternAnalysisVO second) {
        int[] a = interval(first);
        int[] b = interval(second);
        if (a == null || b == null) return 0D;
        int intersection = Math.max(0, Math.min(a[1], b[1]) - Math.max(a[0], b[0]) + 1);
        int shorter = Math.min(a[1] - a[0] + 1, b[1] - b[0] + 1);
        return shorter <= 0 ? 0D : intersection / (double) shorter;
    }

    private int[] interval(QuantPatternAnalysisVO candidate) {
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (QuantPatternAnalysisVO.Anchor anchor : candidate.getAnchors()) {
            if (anchor.getBarIndex() == null) continue;
            min = Math.min(min, anchor.getBarIndex());
            max = Math.max(max, anchor.getBarIndex());
        }
        return min == Integer.MAX_VALUE ? null : new int[]{min, max};
    }

    private int statePriority(QuantPatternAnalysisVO item) {
        String state = item.getSignalState();
        if ("CONFIRMED".equals(state)) return 60;
        if ("BREAKOUT_PENDING".equals(state)) return 50;
        if ("FORMING".equals(state)) return 40;
        if ("TARGET_REACHED".equals(state)) return 25;
        if ("FALSE_BREAKOUT".equals(state)) return 20;
        if ("TARGET_OVERSHOT".equals(state)) return 15;
        if ("EXHAUSTED".equals(state) || "STALE".equals(state)) return 5;
        if ("INVALIDATED".equals(state)) return 0;
        return 10;
    }
    private int structurePriority(QuantPatternAnalysisVO item) {
        Integer value = STRUCTURE_PRIORITY.get(item.getPatternType());
        return value == null ? 25 : value;
    }
}
