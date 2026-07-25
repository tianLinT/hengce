package net.lab1024.sa.admin.module.business.quant.analysis.service;

import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyFundFlowClient;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.FundFlowOverviewVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.SectorFundFlowVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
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
@Service
public class QuantFundFlowService {

    @Resource
    private EastmoneyFundFlowClient eastmoneyFundFlowClient;

    public ResponseDTO<FundFlowOverviewVO> overview(String sectorType, int limit) {
        String normalizedType = normalizeType(sectorType);
        int safeLimit = Math.min(Math.max(limit, 5), 30);
        List<SectorFundFlowVO> all = eastmoneyFundFlowClient.getSectorFlows();
        List<SectorFundFlowVO> filtered = all.stream()
                .filter(item -> "ALL".equals(normalizedType) || typeName(normalizedType).equals(item.getSectorType()))
                .filter(item -> item.getMainNetInflow() != null)
                .collect(Collectors.toList());

        FundFlowOverviewVO result = new FundFlowOverviewVO();
        result.setDataTime(LocalDateTime.now());
        result.setSectorType(normalizedType);
        result.setDataSource("东方财富公开板块资金流向");
        result.setDataNote("主力净流入按超大单与大单净额合计；盘中数据持续变化，概念板块成分可能重叠，不可直接汇总为全市场资金。非交易时段显示最近交易日快照。");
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
        return eastmoneyFundFlowClient.getSectorFlows().stream()
                .filter(item -> item.getMainNetInflow() != null && item.getMainNetInflow().signum() > 0)
                .sorted(Comparator.comparing(SectorFundFlowVO::getMainNetInflow).reversed())
                .limit(Math.max(1, limit)).collect(Collectors.toList());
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
}
