package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateManualReviewDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.QuantManualReviewTaxonomy;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateManualReviewEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.CandidateManualReviewSaveForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidateManualReviewListVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidateManualReviewVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** 候选池人工复核台账。只记录研究动作，不改变推荐分和交易门禁。 */
@Slf4j
@Service
public class QuantCandidateManualReviewService {

    public static final String REVIEWED = "REVIEWED";
    public static final String WATCH = "WATCH";
    public static final String SKIP = "SKIP";
    private static final List<String> REVIEW_STATUS_LIST = Arrays.asList(REVIEWED, WATCH, SKIP);

    @Resource
    private QuantCandidateManualReviewDao reviewDao;

    public CandidateManualReviewListVO list(Long employeeId, String securityType, LocalDate quoteDate) {
        CandidateManualReviewListVO result = new CandidateManualReviewListVO();
        result.setSecurityType(normalizeSecurityType(securityType));
        result.setQuoteDate(quoteDate);
        if (employeeId == null || quoteDate == null) {
            result.setStorageAvailable(false);
            result.setNote("缺少登录用户或评分日，暂时使用浏览器本地复核记录");
            return result;
        }
        try {
            List<QuantCandidateManualReviewEntity> rows = reviewDao.selectByQuoteDate(
                    employeeId, result.getSecurityType(), quoteDate);
            result.setReviews(rows.stream().map(this::toVO).collect(Collectors.toList()));
            result.setNote("已读取后端复核台账");
        } catch (Exception exception) {
            log.warn("读取候选复核台账失败，employeeId={}, securityType={}, quoteDate={}",
                    employeeId, securityType, quoteDate, exception);
            result.setStorageAvailable(false);
            result.setNote("候选复核台账表不可用，请执行V40数据库升级脚本；页面将暂用本地缓存");
        }
        return result;
    }

    public ResponseDTO<CandidateManualReviewVO> save(Long employeeId, CandidateManualReviewSaveForm form) {
        if (employeeId == null) {
            return ResponseDTO.userErrorParam("登录信息失效，请重新登录后再保存复核状态");
        }
        String status = StringUtils.defaultString(form.getReviewStatus()).trim().toUpperCase(Locale.ROOT);
        if (!REVIEW_STATUS_LIST.contains(status)) {
            return ResponseDTO.userErrorParam("复核状态仅支持已复核、继续观察或暂不考虑");
        }
        String reviewOutcome = normalizeReviewOutcome(form.getReviewOutcome());
        if (StringUtils.isNotBlank(form.getReviewOutcome()) && reviewOutcome == null) {
            return ResponseDTO.userErrorParam("复盘结论仅支持正确推荐、错误推荐、漏选或不可判断");
        }
        List<String> reasonCodes = normalizeReasonCodes(form.getErrorReasonCodes());
        if (reasonCodes == null) {
            return ResponseDTO.userErrorParam("错误原因包含不支持的分类");
        }
        if ((QuantManualReviewTaxonomy.INCORRECT.equals(reviewOutcome)
                || QuantManualReviewTaxonomy.MISSED.equals(reviewOutcome)) && reasonCodes.isEmpty()) {
            return ResponseDTO.userErrorParam("错误推荐或漏选至少选择一个归因原因");
        }
        String securityType = normalizeSecurityType(form.getSecurityType());
        preserveExistingAttribution(employeeId, securityType, form, reviewOutcome);
        if (reviewOutcome == null && form.getReviewOutcome() != null) {
            reviewOutcome = form.getReviewOutcome();
            reasonCodes = form.getErrorReasonCodes();
        }
        form.setReviewOutcome(reviewOutcome);
        form.setErrorReasonCodes(reasonCodes);
        QuantCandidateManualReviewEntity entity = new QuantCandidateManualReviewEntity();
        LocalDateTime now = LocalDateTime.now().withNano(0);
        entity.setEmployeeId(employeeId);
        entity.setSecurityType(securityType);
        entity.setQuoteDate(form.getQuoteDate());
        entity.setSecurityId(form.getSecurityId());
        entity.setSymbol(StringUtils.trimToEmpty(form.getSymbol()));
        entity.setSecurityName(StringUtils.trimToEmpty(form.getSecurityName()));
        entity.setIndustryName(StringUtils.trimToEmpty(form.getIndustryName()));
        entity.setReviewStatus(status);
        entity.setReviewNote(StringUtils.trimToEmpty(form.getReviewNote()));
        entity.setRecommendationActionStatus(StringUtils.trimToEmpty(form.getRecommendationActionStatus()));
        entity.setManualReviewReadinessScore(form.getManualReviewReadinessScore());
        entity.setSnapshotJson(JSON.toJSONString(snapshot(form)));
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        try {
            reviewDao.upsert(entity);
        } catch (Exception exception) {
            log.warn("保存候选复核台账失败，employeeId={}, securityId={}, quoteDate={}",
                    employeeId, form.getSecurityId(), form.getQuoteDate(), exception);
            return ResponseDTO.userErrorParam("候选复核台账表不可用，请执行V40数据库升级脚本；本次可先本地暂存");
        }
        return ResponseDTO.ok(toVO(entity));
    }

    /** 仅更新复核进度时保留已有归因，避免“已复核/继续观察”操作清空研究结论。 */
    private void preserveExistingAttribution(Long employeeId, String securityType,
                                               CandidateManualReviewSaveForm form, String reviewOutcome) {
        if (reviewOutcome != null || form.getQuoteDate() == null || form.getSecurityId() == null) return;
        try {
            QuantCandidateManualReviewEntity existing = reviewDao.selectOneByKey(
                    employeeId, securityType, form.getQuoteDate(), form.getSecurityId());
            if (existing == null) return;
            CandidateManualReviewVO existingVO = toVO(existing);
            form.setReviewOutcome(existingVO.getReviewOutcome());
            form.setErrorReasonCodes(existingVO.getErrorReasonCodes());
            if (form.getReviewNote() == null) form.setReviewNote(existing.getReviewNote());
        } catch (Exception exception) {
            log.debug("读取已有候选复盘归因失败，将按本次表单保存，employeeId={}, securityId={}",
                    employeeId, form.getSecurityId());
        }
    }

    private CandidateManualReviewVO toVO(QuantCandidateManualReviewEntity entity) {
        CandidateManualReviewVO vo = new CandidateManualReviewVO();
        vo.setReviewId(entity.getReviewId());
        vo.setSecurityId(entity.getSecurityId());
        vo.setSymbol(entity.getSymbol());
        vo.setSecurityName(entity.getSecurityName());
        vo.setIndustryName(entity.getIndustryName());
        vo.setSecurityType(entity.getSecurityType());
        vo.setQuoteDate(entity.getQuoteDate());
        vo.setReviewStatus(entity.getReviewStatus());
        vo.setReviewStatusLabel(statusLabel(entity.getReviewStatus()));
        vo.setReviewNote(entity.getReviewNote());
        decorateReviewAttribution(vo, entity.getSnapshotJson());
        vo.setRecommendationActionStatus(entity.getRecommendationActionStatus());
        vo.setManualReviewReadinessScore(entity.getManualReviewReadinessScore());
        vo.setUpdateTime(entity.getUpdateTime());
        return vo;
    }

    private Map<String, Object> snapshot(CandidateManualReviewSaveForm form) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("rank", form.getRank());
        snapshot.put("recommendationScore", form.getRecommendationScore());
        snapshot.put("recommendationConfidence", form.getRecommendationConfidence());
        snapshot.put("confidenceLevel", form.getConfidenceLevel());
        snapshot.put("stabilityStatus", form.getStabilityStatus());
        snapshot.put("recommendationSummary", form.getRecommendationSummary());
        snapshot.put("reviewOutcome", form.getReviewOutcome());
        snapshot.put("errorReasonCodes", form.getErrorReasonCodes());
        return snapshot;
    }

    private void decorateReviewAttribution(CandidateManualReviewVO vo, String snapshotJson) {
        if (StringUtils.isBlank(snapshotJson)) return;
        try {
            JSONObject snapshot = JSON.parseObject(snapshotJson);
            if (snapshot == null) return;
            String outcome = normalizeReviewOutcome(snapshot.getString("reviewOutcome"));
            vo.setReviewOutcome(outcome);
            vo.setReviewOutcomeLabel(outcome == null ? null
                    : QuantManualReviewTaxonomy.OUTCOME_LABELS.get(outcome));
            JSONArray reasons = snapshot.getJSONArray("errorReasonCodes");
            if (reasons == null) return;
            List<String> codes = normalizeReasonCodes(reasons.toJavaList(String.class));
            if (codes == null) return;
            vo.setErrorReasonCodes(codes);
            vo.setErrorReasonLabels(codes.stream()
                    .map(QuantManualReviewTaxonomy.REASON_LABELS::get)
                    .collect(Collectors.toList()));
        } catch (RuntimeException exception) {
            log.warn("读取候选复核归因快照失败，reviewId={}", vo.getReviewId());
        }
    }

    private String normalizeReviewOutcome(String value) {
        String normalized = StringUtils.trimToNull(value);
        if (normalized == null) return null;
        normalized = normalized.toUpperCase(Locale.ROOT);
        return QuantManualReviewTaxonomy.OUTCOMES.contains(normalized) ? normalized : null;
    }

    private List<String> normalizeReasonCodes(List<String> values) {
        if (values == null || values.isEmpty()) return Collections.emptyList();
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String value : values) {
            String normalized = StringUtils.trimToNull(value);
            if (normalized == null) continue;
            normalized = normalized.toUpperCase(Locale.ROOT);
            if (!QuantManualReviewTaxonomy.REASON_LABELS.containsKey(normalized)) return null;
            result.add(normalized);
        }
        return new ArrayList<>(result);
    }

    private String normalizeSecurityType(String value) {
        return StringUtils.defaultIfBlank(value, "STOCK").trim().toUpperCase(Locale.ROOT);
    }

    private String statusLabel(String status) {
        if (REVIEWED.equals(status)) return "已复核";
        if (WATCH.equals(status)) return "继续观察";
        if (SKIP.equals(status)) return "暂不考虑";
        return "待复核";
    }
}
