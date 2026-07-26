package net.lab1024.sa.admin.module.business.quant.monitor.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Data
public class QuantRiskGateResult {
    private boolean buyAllowed = true;
    private String gateStatus = "OPEN";
    private LocalDateTime evaluatedTime = LocalDateTime.now();
    private List<Reason> reasons = new ArrayList<>();

    public void block(String code, String type, String severity, String message) {
        buyAllowed = false;
        gateStatus = "BLOCKED";
        reasons.add(new Reason(code, type, severity, message));
    }

    public String reasonText() {
        return reasons.stream().map(Reason::getMessage).collect(Collectors.joining("；"));
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Reason {
        private String code;
        private String type;
        private String severity;
        private String message;
    }
}
