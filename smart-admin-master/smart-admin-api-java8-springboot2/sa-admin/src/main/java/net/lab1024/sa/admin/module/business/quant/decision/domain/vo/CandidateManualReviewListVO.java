package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class CandidateManualReviewListVO {

    private Boolean storageAvailable = true;

    private String note;

    private String securityType;

    private LocalDate quoteDate;

    private List<CandidateManualReviewVO> reviews = new ArrayList<>();
}
