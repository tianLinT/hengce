package net.lab1024.sa.admin.module.business.quant.analysis.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class IndexTrendVO {

    private String code;
    private String name;
    private String period;
    private String source;
    private BigDecimal prevClose;
    private LocalDateTime dataTime;
    private List<IndexTrendPointVO> points = new ArrayList<>();
}
