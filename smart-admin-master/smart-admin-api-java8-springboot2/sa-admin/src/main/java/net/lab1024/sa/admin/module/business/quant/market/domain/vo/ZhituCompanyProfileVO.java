package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDate;

@Data
public class ZhituCompanyProfileVO {
    private String companyName;
    private String englishName;
    private String marketName;
    private LocalDate listingDate;
    private String industry;
    private String enterpriseType;
    private String website;
    private String registeredAddress;
    private String businessScope;
    private String concepts;
    private String description;
}
