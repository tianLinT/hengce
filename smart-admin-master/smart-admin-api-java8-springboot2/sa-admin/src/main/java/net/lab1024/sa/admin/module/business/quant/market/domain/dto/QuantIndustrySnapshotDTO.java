package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** 全市场行业分类快照及数据源质量摘要。 */
@Data
public class QuantIndustrySnapshotDTO {
    private String provider;
    private String source;
    private String classification;
    private LocalDate snapshotDate;
    private Integer itemCount;
    private Integer industryCount;
    private List<String> warnings = new ArrayList<>();
    private List<QuantIndustryItemDTO> items = new ArrayList<>();
}
