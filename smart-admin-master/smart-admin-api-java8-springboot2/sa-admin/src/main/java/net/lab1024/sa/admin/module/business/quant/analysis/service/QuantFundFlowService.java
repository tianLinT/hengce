package net.lab1024.sa.admin.module.business.quant.analysis.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.analysis.client.AkshareInsightClient;
import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyFundFlowClient;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.FundFlowOverviewVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.SectorFundFlowVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 板块主力资金流向业务实现。
 *
 * <p>对行业和概念板块资金数据进行筛选、排序和限量；概念板块因成分重叠不汇总为全市场金额。</p>
 */
@Slf4j
@Service
public class QuantFundFlowService {

    private static final BigDecimal YI = new BigDecimal("100000000");

    @Resource
    private EastmoneyFundFlowClient eastmoneyFundFlowClient;

    @Resource
    private AkshareInsightClient akshareInsightClient;

    public ResponseDTO<FundFlowOverviewVO> overview(String sectorType, int limit) {
        String normalizedType = normalizeType(sectorType);
        int safeLimit = Math.min(Math.max(limit, 5), 30);
        FlowLoadResult loadResult = loadFlows();
        List<SectorFundFlowVO> all = loadResult.items;
        List<SectorFundFlowVO> filtered = all.stream()
                .filter(item -> "ALL".equals(normalizedType) || typeName(normalizedType).equals(item.getSectorType()))
                .filter(item -> item.getMainNetInflow() != null)
                .collect(Collectors.toList());

        FundFlowOverviewVO result = new FundFlowOverviewVO();
        result.setDataTime(LocalDateTime.now());
        result.setSectorType(normalizedType);
        result.setDataSource(loadResult.fallback
                ? "AKShare公开板块资金流向（东方财富直连降级）"
                : "东方财富公开板块资金流向");
        result.setDataNote(loadResult.fallback
                ? "东方财富直连当前不可用，已自动使用本地AKShare资金流结果；降级结果提供板块净额与涨跌幅，超大单、大单、中单和小单拆分暂不展示。盘中数据持续变化，概念板块不可直接汇总。"
                : "主力净流入按超大单与大单净额合计；盘中数据持续变化，概念板块成分可能重叠，不可直接汇总为全市场资金。非交易时段显示最近交易日快照。");
        result.setIndustryMainNetInflow(all.stream()
                .filter(item -> "行业".equals(item.getSectorType()))
                .map(SectorFundFlowVO::getMainNetInflow)
                .filter(value -> value != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        result.setInflowSectorCount((int) filtered.stream().filter(item -> item.getMainNetInflow().signum() > 0).count());
        result.setOutflowSectorCount((int) filtered.stream().filter(item -> item.getMainNetInflow().signum() < 0).count());
        result.setInflowSectors(rank(filtered.stream()
                .filter(item -> item.getMainNetInflow().signum() > 0)
                .sorted(Comparator.comparing(SectorFundFlowVO::getMainNetInflow).reversed())
                .limit(safeLimit).collect(Collectors.toList())));
        result.setOutflowSectors(rank(filtered.stream()
                .filter(item -> item.getMainNetInflow().signum() < 0)
                .sorted(Comparator.comparing(SectorFundFlowVO::getMainNetInflow))
                .limit(safeLimit).collect(Collectors.toList())));
        return ResponseDTO.ok(result);
    }

    public List<SectorFundFlowVO> topInflowSectors(int limit) {
        return loadFlows().items.stream()
                .filter(item -> item.getMainNetInflow() != null && item.getMainNetInflow().signum() > 0)
                .sorted(Comparator.comparing(SectorFundFlowVO::getMainNetInflow).reversed())
                .limit(Math.max(1, limit)).collect(Collectors.toList());
    }

    private FlowLoadResult loadFlows() {
        try {
            return new FlowLoadResult(eastmoneyFundFlowClient.getSectorFlows(), false);
        } catch (RuntimeException primaryException) {
            log.warn("东方财富板块资金流直连不可用，尝试AKShare看盘降级: {}", primaryException.getMessage());
            List<SectorFundFlowVO> fallback = new ArrayList<>();
            try {
                fallback.addAll(loadAkshareFlows("industry", "行业"));
            } catch (RuntimeException fallbackException) {
                log.warn("AKShare行业资金流降级不可用: {}", fallbackException.getMessage());
            }
            try {
                fallback.addAll(loadAkshareFlows("concept", "概念"));
            } catch (RuntimeException fallbackException) {
                log.warn("AKShare概念资金流降级不可用: {}", fallbackException.getMessage());
            }
            if (!fallback.isEmpty()) {
                return new FlowLoadResult(fallback, true);
            }
            throw primaryException;
        }
    }

    private List<SectorFundFlowVO> loadAkshareFlows(String scope, String sectorType) {
        JSONObject root = akshareInsightClient.getMarket(
                "flow", scope, LocalDate.now().toString(), "", 500, false);
        JSONArray sections = root == null ? null : root.getJSONArray("sections");
        List<SectorFundFlowVO> result = new ArrayList<>();
        if (sections == null) {
            return result;
        }
        for (int sectionIndex = 0; sectionIndex < sections.size(); sectionIndex++) {
            JSONObject section = sections.getJSONObject(sectionIndex);
            JSONArray rows = section == null ? null : section.getJSONArray("rows");
            if (rows == null) continue;
            for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
                JSONObject row = rows.getJSONObject(rowIndex);
                String name = row == null ? null : row.getString("行业");
                BigDecimal netAmountYi = decimal(row, "净额");
                if (StringUtils.isBlank(name) || netAmountYi == null) continue;
                SectorFundFlowVO item = new SectorFundFlowVO();
                item.setSectorCode(scope + "-" + name);
                item.setSectorName(name);
                item.setSectorType(sectorType);
                item.setLatestPoint(decimal(row, "行业指数"));
                item.setChangePct(decimal(row, "行业-涨跌幅"));
                // AKShare stock_fund_flow_* returns flow amounts in 亿元; the existing VO uses yuan.
                item.setMainNetInflow(netAmountYi.multiply(YI));
                result.add(item);
            }
        }
        return result;
    }

    private BigDecimal decimal(JSONObject row, String field) {
        if (row == null) return null;
        Object value = row.get(field);
        if (value == null || StringUtils.isBlank(String.valueOf(value))
                || "-".equals(String.valueOf(value))) {
            return null;
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException exception) {
            throw new BusinessException("AKShare资金流字段格式异常：" + field);
        }
    }

    private List<SectorFundFlowVO> rank(List<SectorFundFlowVO> source) {
        List<SectorFundFlowVO> result = new ArrayList<>(source);
        for (int i = 0; i < result.size(); i++) {
            result.get(i).setRank(i + 1);
        }
        return result;
    }

    private String normalizeType(String sectorType) {
        String value = StringUtils.defaultIfBlank(sectorType, "ALL").toUpperCase();
        return "INDUSTRY".equals(value) || "CONCEPT".equals(value) ? value : "ALL";
    }

    private String typeName(String type) {
        return "INDUSTRY".equals(type) ? "行业" : "概念";
    }

    private static class FlowLoadResult {
        private final List<SectorFundFlowVO> items;
        private final boolean fallback;

        private FlowLoadResult(List<SectorFundFlowVO> items, boolean fallback) {
            this.items = items == null ? new ArrayList<>() : items;
            this.fallback = fallback;
        }
    }
}
