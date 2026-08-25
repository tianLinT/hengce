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
            if (duplicate != null) {
                duplicate.getEvidence().add("重叠裁决：同区间的" + candidate.getPatternName()
                        + "作为子结构合并，不重复生成主信号");
                continue;
            }
            QuantPatternAnalysisVO conflict = findOppositeDirectionOverlap(result, candidate, config.getOverlapThreshold());
            if (conflict != null) {
                appendSuppressedConflict(conflict, candidate);
                continue;
            }
            result.add(candidate);
        }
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

    private QuantPatternAnalysisVO findOppositeDirectionOverlap(List<QuantPatternAnalysisVO> accepted,
            QuantPatternAnalysisVO candidate, double threshold) {
        if (!isDirectional(candidate)) return null;
        for (QuantPatternAnalysisVO current : accepted) {
            if (!isDirectional(current) || current.getDirection().equals(candidate.getDirection())) continue;
            if (overlap(current, candidate) >= threshold) return current;
        }
        return null;
    }

    private void appendSuppressedConflict(QuantPatternAnalysisVO accepted, QuantPatternAnalysisVO suppressed) {
        String note = "反向重叠裁决：同一区间出现" + suppressed.getPatternName()
                + "（" + directionLabel(suppressed.getDirection()) + "，强度 " + confidence(suppressed) + "），"
                + "已按优先级/确认状态/可信度降级为冲突风险，不再作为独立主信号";
        accepted.getRisks().add(note);
        accepted.getEvidence().add("重叠裁决保留：" + accepted.getPatternName()
                + "（" + directionLabel(accepted.getDirection()) + "，强度 " + confidence(accepted) + "）");
    }

    private boolean isDirectional(QuantPatternAnalysisVO candidate) {
        return "BULLISH".equals(candidate.getDirection()) || "BEARISH".equals(candidate.getDirection());
    }

    private String directionLabel(String direction) {
        if ("BULLISH".equals(direction)) return "偏多";
        if ("BEARISH".equals(direction)) return "偏空";
        return "中性";
    }

    private int confidence(QuantPatternAnalysisVO candidate) {
        return candidate.getConfidence() == null ? 0 : candidate.getConfidence();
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
