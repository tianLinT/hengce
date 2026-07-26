package net.lab1024.sa.admin.module.business.quant.validation.domain.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class LiveTradeImportResultVO {
    private Integer importedCount = 0;
    private Integer duplicateCount = 0;
    private String importBatchNo;
    private List<String> notes = new ArrayList<>();
}
