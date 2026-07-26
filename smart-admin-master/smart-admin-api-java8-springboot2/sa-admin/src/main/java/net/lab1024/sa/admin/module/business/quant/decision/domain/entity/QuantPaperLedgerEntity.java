package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_paper_ledger")
public class QuantPaperLedgerEntity {
    @TableId(type = IdType.AUTO) private Long ledgerId;
    private Long accountId;
    private LocalDate tradeDate;
    private String businessType;
    private String referenceType;
    private Long referenceId;
    private BigDecimal cashChange;
    private BigDecimal cashBalance;
    private String note;
    private Long reversalOfLedgerId;
    private LocalDateTime createTime;
}
