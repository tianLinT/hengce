package net.lab1024.sa.admin.module.business.quant.analysis.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.admin.module.business.quant.analysis.client.EtfCapitalPublicDataClient;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.EtfCapitalDetailVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.EtfCapitalOverviewVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * ETF 资金与汇金、证金持仓分析。
 *
 * <p>净申赎金额由份额变动乘以估算成交均价计算；机构持仓来自定期报告，二者均只作为研究信号，
 * 不直接改变个股买卖结论。</p>
 */
@Service
public class QuantEtfCapitalService {

    private static final String DATA_SOURCE = "ETF资金跟踪公开数据（价格来自腾讯行情，份额来自交易所公开披露）";
    private static final String DATA_NOTE = "ETF净申赎金额为份额变化乘以估算成交均价，不等同于盘中主力净流入；汇金、证金及关联主体持仓来自半年报或年报，存在披露滞后。当前模块只提供观察信号，不自动修改量化评分。";

    @Resource
    private EtfCapitalPublicDataClient dataClient;

    public EtfCapitalOverviewVO overview(String requestedGroup) {
        JSONArray universe = dataClient.getUniverse();
        if (universe.isEmpty()) {
            throw new BusinessException("ETF资金数据源没有返回证券清单");
        }
        Map<String, List<JSONObject>> grouped = groupUniverse(universe);
        String selectedGroup = StringUtils.trimToEmpty(requestedGroup);
        if (!grouped.containsKey(selectedGroup)) {
            selectedGroup = grouped.keySet().iterator().next();
        }

        EtfCapitalOverviewVO result = new EtfCapitalOverviewVO();
        result.setDataSource(DATA_SOURCE);
        result.setDataNote(DATA_NOTE);
        result.setSelectedGroup(selectedGroup);
        for (Map.Entry<String, List<JSONObject>> entry : grouped.entrySet()) {
            EtfCapitalOverviewVO.GroupVO group = new EtfCapitalOverviewVO.GroupVO();
            group.setGroupName(entry.getKey());
            group.setEtfCount(entry.getValue().size());
            group.setAvailableCount((int) entry.getValue().stream()
                    .filter(item -> item.getBooleanValue("dashboard_eligible")).count());
            result.getGroups().add(group);
        }

        String latestRefreshTime = null;
        List<EtfCapitalOverviewVO.EtfVO> etfs = new ArrayList<>();
        for (JSONObject item : grouped.get(selectedGroup)) {
            EtfCapitalOverviewVO.EtfVO summary = baseSummary(item);
            if (Boolean.TRUE.equals(summary.getDashboardEligible())) {
                try {
                    JSONObject payload = dataClient.getEtfPayload(summary.getCode());
                    enrichSummary(summary, payload);
                    String refreshTime = payload.getJSONObject("meta") == null ? null
                            : payload.getJSONObject("meta").getString("data_refreshed_at");
                    if (StringUtils.isNotBlank(refreshTime)
                            && (latestRefreshTime == null || refreshTime.compareTo(latestRefreshTime) > 0)) {
                        latestRefreshTime = refreshTime;
                    }
                } catch (BusinessException exception) {
                    summary.setDataNote(exception.getMessage());
                }
            }
            etfs.add(summary);
        }
        etfs.sort(Comparator.comparing(EtfCapitalOverviewVO.EtfVO::getFlow5dYi,
                Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(EtfCapitalOverviewVO.EtfVO::getHoldingRatioPct,
                        Comparator.nullsLast(Comparator.reverseOrder())));
        result.setEtfs(etfs);
        result.setDataTime(latestRefreshTime);
        return result;
    }

    public EtfCapitalDetailVO detail(String code, int days) {
        JSONObject universeItem = findUniverseItem(code);
        if (!universeItem.getBooleanValue("dashboard_eligible")) {
            throw new BusinessException(StringUtils.defaultIfBlank(universeItem.getString("data_notes"),
                    "该ETF暂无完整日度资金数据"));
        }
        JSONObject payload = dataClient.getEtfPayload(code);
        EtfCapitalDetailVO result = new EtfCapitalDetailVO();
        EtfCapitalOverviewVO.EtfVO summary = baseSummary(universeItem);
        enrichSummary(summary, payload);
        result.setSummary(summary);

        JSONObject meta = payload.getJSONObject("meta");
        if (meta != null) {
            result.setPriceBasis(meta.getString("price_basis"));
            result.setTurnoverBasis(meta.getString("turnover_basis"));
            result.setSharesBasis(meta.getString("shares_basis"));
        }
        List<CapitalPoint> points = capitalPoints(payload.getJSONArray("series"));
        int safeDays = Math.min(Math.max(days, 30), 500);
        int from = Math.max(0, points.size() - safeDays);
        for (CapitalPoint point : points.subList(from, points.size())) {
            EtfCapitalDetailVO.SeriesPointVO vo = new EtfCapitalDetailVO.SeriesPointVO();
            vo.setDate(point.date);
            vo.setClosePrice(point.closePrice);
            vo.setTurnoverYi(point.turnoverYi);
            vo.setTotalUnitsYi(point.totalUnitsYi);
            vo.setDeltaUnitsYi(point.deltaUnitsYi);
            vo.setFlowAmountYi(point.flowAmountYi);
            result.getSeries().add(vo);
        }
        JSONArray disclosures = payload.getJSONArray("disclosures");
        if (disclosures != null) {
            for (int i = 0; i < disclosures.size(); i++) {
                JSONObject row = disclosures.getJSONObject(i);
                EtfCapitalDetailVO.DisclosureVO vo = new EtfCapitalDetailVO.DisclosureVO();
                vo.setReportDate(row.getString("report_date"));
                vo.setHoldingRatioPct(decimal(row, "combined_ratio_pct"));
                vo.setHoldingValueYi(decimal(row, "combined_value_yi"));
                vo.setTotalSharesYi(decimal(row, "total_shares_yi_qfq"));
                result.getDisclosures().add(vo);
            }
        }
        return result;
    }

    /** 包级可见，供单元测试验证资金指标和标签计算。 */
    EtfCapitalOverviewVO.EtfVO calculateSummary(JSONObject universeItem, JSONObject payload) {
        EtfCapitalOverviewVO.EtfVO summary = baseSummary(universeItem);
        enrichSummary(summary, payload);
        return summary;
    }

    private JSONObject findUniverseItem(String code) {
        if (!StringUtils.defaultString(code).matches("\\d{6}")) {
            throw new BusinessException("ETF代码格式不正确");
        }
        JSONArray universe = dataClient.getUniverse();
        for (int i = 0; i < universe.size(); i++) {
            JSONObject item = universe.getJSONObject(i);
            if (code.equals(item.getString("code"))) {
                return item;
            }
        }
        throw new BusinessException("ETF资金公开数据中未找到该标的");
    }

    private Map<String, List<JSONObject>> groupUniverse(JSONArray universe) {
        Map<String, List<JSONObject>> grouped = new LinkedHashMap<>();
        for (int i = 0; i < universe.size(); i++) {
            JSONObject item = universe.getJSONObject(i);
            String group = StringUtils.defaultIfBlank(item.getString("display_group"), "其他ETF");
            grouped.computeIfAbsent(group, key -> new ArrayList<>()).add(item);
        }
        return grouped;
    }

    private EtfCapitalOverviewVO.EtfVO baseSummary(JSONObject item) {
        EtfCapitalOverviewVO.EtfVO summary = new EtfCapitalOverviewVO.EtfVO();
        summary.setCode(item.getString("code"));
        summary.setName(item.getString("name"));
        summary.setExchange(item.getString("exchange"));
        summary.setDisplayGroup(item.getString("display_group"));
        summary.setManager(item.getString("manager"));
        summary.setDashboardEligible(item.getBooleanValue("dashboard_eligible"));
        summary.setLatestReportDate(item.getString("latest_report_date"));
        summary.setHoldingRatioPct(decimal(item, "latest_combined_ratio_pct"));
        summary.setHoldingValueYi(decimal(item, "latest_combined_value_yi"));
        summary.setHoldingRank(item.getInteger("rank_by_combined_ratio"));
        summary.setDataNote(item.getString("data_notes"));
        return summary;
    }

    private void enrichSummary(EtfCapitalOverviewVO.EtfVO summary, JSONObject payload) {
        List<CapitalPoint> points = capitalPoints(payload.getJSONArray("series"));
        if (points.isEmpty()) {
            summary.setDataNote("暂无可计算的ETF日度资金序列");
            return;
        }
        CapitalPoint latest = points.get(points.size() - 1);
        summary.setLatestDate(latest.date);
        summary.setLatestPrice(latest.closePrice);
        summary.setLatestUnitsYi(lastNonNull(points, point -> point.totalUnitsYi));
        List<BigDecimal> flows = points.stream().map(point -> point.flowAmountYi)
                .filter(value -> value != null).collect(Collectors.toList());
        summary.setDailyFlowAmountYi(flows.isEmpty() ? null : money(flows.get(flows.size() - 1)));
        BigDecimal flow5d = sumLast(flows, 5);
        BigDecimal flow20d = sumLast(flows, 20);
        summary.setFlow5dYi(money(flow5d));
        summary.setFlow20dYi(money(flow20d));

        BigDecimal percentile5 = percentileOfLatestRolling(flows, 5);
        BigDecimal percentile20 = percentileOfLatestRolling(flows, 20);
        summary.setFlow5dPercentile(percentile5);
        summary.setFlow20dPercentile(percentile20);
        int temperature = temperature(percentile5, percentile20);
        summary.setCapitalTemperature(temperature);
        summary.setTemperatureLabel(temperatureLabel(temperature));
        summary.setFlowSignal(flowSignal(flow5d, flow20d));
        summary.setDivergenceSignal(divergenceSignal(points, flow5d));

        JSONObject meta = payload.getJSONObject("meta");
        if (meta != null) {
            summary.setLatestDate(StringUtils.defaultIfBlank(meta.getString("latest_series_date"), summary.getLatestDate()));
        }
    }

    private List<CapitalPoint> capitalPoints(JSONArray series) {
        if (series == null) {
            return Collections.emptyList();
        }
        List<CapitalPoint> points = new ArrayList<>();
        for (int i = 0; i < series.size(); i++) {
            JSONObject row = series.getJSONObject(i);
            CapitalPoint point = new CapitalPoint();
            point.date = row.getString("date");
            point.closePrice = decimal(row, "etf_qfq_close");
            point.turnoverYi = decimal(row, "etf_qfq_turnover_est_yi");
            point.totalUnitsYi = decimal(row, "qfq_total_units_yi");
            point.deltaUnitsYi = decimal(row, "qfq_delta_units_yi");
            point.flowAmountYi = decimal(row, "flow_amount_yi");
            if (point.flowAmountYi == null && point.deltaUnitsYi != null) {
                BigDecimal price = decimal(row, "etf_qfq_avg_price_est");
                if (price == null) {
                    price = point.closePrice;
                }
                if (price != null) {
                    point.flowAmountYi = point.deltaUnitsYi.multiply(price);
                }
            }
            points.add(point);
        }
        points.sort(Comparator.comparing(point -> StringUtils.defaultString(point.date)));
        return points;
    }

    private BigDecimal sumLast(List<BigDecimal> values, int count) {
        if (values.isEmpty()) {
            return null;
        }
        BigDecimal result = BigDecimal.ZERO;
        for (int i = Math.max(0, values.size() - count); i < values.size(); i++) {
            result = result.add(values.get(i));
        }
        return result;
    }

    private BigDecimal percentileOfLatestRolling(List<BigDecimal> values, int window) {
        if (values.size() < window) {
            return null;
        }
        List<BigDecimal> rolling = new ArrayList<>();
        BigDecimal sum = BigDecimal.ZERO;
        for (int i = 0; i < values.size(); i++) {
            sum = sum.add(values.get(i));
            if (i >= window) {
                sum = sum.subtract(values.get(i - window));
            }
            if (i >= window - 1) {
                rolling.add(sum);
            }
        }
        BigDecimal latest = rolling.get(rolling.size() - 1);
        long lessOrEqual = rolling.stream().filter(value -> value.compareTo(latest) <= 0).count();
        return BigDecimal.valueOf(lessOrEqual * 100D / rolling.size()).setScale(1, RoundingMode.HALF_UP);
    }

    private int temperature(BigDecimal percentile5, BigDecimal percentile20) {
        if (percentile5 == null && percentile20 == null) {
            return 50;
        }
        if (percentile5 == null) {
            return percentile20.setScale(0, RoundingMode.HALF_UP).intValue();
        }
        if (percentile20 == null) {
            return percentile5.setScale(0, RoundingMode.HALF_UP).intValue();
        }
        return percentile5.multiply(BigDecimal.valueOf(0.6))
                .add(percentile20.multiply(BigDecimal.valueOf(0.4)))
                .setScale(0, RoundingMode.HALF_UP).intValue();
    }

    private String temperatureLabel(int temperature) {
        if (temperature >= 75) return "资金显著流入";
        if (temperature >= 60) return "资金升温";
        if (temperature <= 25) return "资金显著流出";
        if (temperature <= 40) return "资金降温";
        return "资金中性";
    }

    private String flowSignal(BigDecimal flow5d, BigDecimal flow20d) {
        int shortSign = sign(flow5d);
        int longSign = sign(flow20d);
        if (shortSign > 0 && longSign > 0) return "持续净申购";
        if (shortSign < 0 && longSign < 0) return "持续净赎回";
        if (shortSign > 0) return "短期转为净申购";
        if (shortSign < 0) return "短期转为净赎回";
        return "申赎平衡";
    }

    private String divergenceSignal(List<CapitalPoint> points, BigDecimal flow5d) {
        List<BigDecimal> closes = points.stream().map(point -> point.closePrice)
                .filter(value -> value != null && value.signum() > 0).collect(Collectors.toList());
        if (closes.size() < 2 || flow5d == null) {
            return "数据不足";
        }
        BigDecimal latest = closes.get(closes.size() - 1);
        BigDecimal base = closes.get(Math.max(0, closes.size() - 6));
        BigDecimal changePct = latest.subtract(base).multiply(BigDecimal.valueOf(100))
                .divide(base, 4, RoundingMode.HALF_UP);
        if (changePct.compareTo(BigDecimal.valueOf(-0.5)) < 0 && flow5d.signum() > 0) {
            return "价格回落但资金净申购";
        }
        if (changePct.compareTo(BigDecimal.valueOf(0.5)) > 0 && flow5d.signum() < 0) {
            return "价格上涨但资金净赎回";
        }
        if (changePct.signum() > 0 && flow5d.signum() > 0) return "价格与资金同步走强";
        if (changePct.signum() < 0 && flow5d.signum() < 0) return "价格与资金同步走弱";
        return "价格与资金暂未形成趋势";
    }

    private int sign(BigDecimal value) {
        return value == null ? 0 : value.signum();
    }

    private BigDecimal money(BigDecimal value) {
        return value == null ? null : value.setScale(4, RoundingMode.HALF_UP);
    }

    private BigDecimal decimal(JSONObject item, String field) {
        Object value = item == null ? null : item.get(field);
        if (value == null || StringUtils.isBlank(String.valueOf(value)) || "-".equals(String.valueOf(value))) {
            return null;
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private BigDecimal lastNonNull(List<CapitalPoint> points, PointValue value) {
        for (int i = points.size() - 1; i >= 0; i--) {
            BigDecimal result = value.get(points.get(i));
            if (result != null) return result;
        }
        return null;
    }

    private interface PointValue {
        BigDecimal get(CapitalPoint point);
    }

    private static class CapitalPoint {
        private String date;
        private BigDecimal closePrice;
        private BigDecimal turnoverYi;
        private BigDecimal totalUnitsYi;
        private BigDecimal deltaUnitsYi;
        private BigDecimal flowAmountYi;
    }
}
