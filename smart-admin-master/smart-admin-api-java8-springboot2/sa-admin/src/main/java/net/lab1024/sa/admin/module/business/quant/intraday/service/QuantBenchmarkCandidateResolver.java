package net.lab1024.sa.admin.module.business.quant.intraday.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 行业、风格与宽基的盘中比较基准映射。
 *
 * <p>决策与回放共用同一份候选顺序；优先行业ETF，其次风格ETF，最后宽基ETF。</p>
 */
public final class QuantBenchmarkCandidateResolver {

    private QuantBenchmarkCandidateResolver() {
    }

    public static List<String> resolve(QuantSecurityEntity security) {
        String code = text(security == null ? null : security.getCode());
        String type = text(security == null ? null : security.getSecurityType());
        String styleTag = text(security == null ? null : security.getStyleTag());
        String industryText = (
                text(security == null ? null : security.getIndustryName()) + " "
                        + text(security == null ? null : security.getConceptNames())
        ).trim();
        LinkedHashSet<String> candidates = new LinkedHashSet<>();
        if ("INDEX".equalsIgnoreCase(type) && security != null) {
            add(candidates, security.getSymbol());
        }
        if (!"ETF".equalsIgnoreCase(type)) {
            addIndustry(candidates, industryText);
            addStyle(candidates, code, styleTag);
        }
        add(candidates, "510300.SH", "510500.SH", "159919.SZ");
        return new ArrayList<>(candidates);
    }

    private static void addIndustry(LinkedHashSet<String> candidates, String text) {
        if (containsAny(text, "银行")) add(candidates, "512800.SH", "515020.SH", "510300.SH");
        if (containsAny(text, "证券", "券商", "非银金融")) add(candidates, "512880.SH", "512000.SH", "510300.SH");
        if (containsAny(text, "半导体", "芯片", "集成电路")) add(candidates, "512480.SH", "159995.SZ", "588000.SH");
        if (containsAny(text, "医药", "医疗", "生物", "创新药")) add(candidates, "512010.SH", "159929.SZ", "510300.SH");
        if (containsAny(text, "军工", "国防")) add(candidates, "512660.SH", "510300.SH");
        if (containsAny(text, "新能源", "电池", "光伏", "锂电")) add(candidates, "516160.SH", "515790.SH", "159857.SZ", "510300.SH");
        if (containsAny(text, "白酒", "食品", "饮料", "消费")) add(candidates, "512690.SH", "515170.SH", "510300.SH");
        if (containsAny(text, "房地产", "地产")) add(candidates, "512200.SH", "510300.SH");
        if (containsAny(text, "有色", "煤炭", "钢铁", "资源")) add(candidates, "512400.SH", "515220.SH", "515210.SH", "510300.SH");
        if (containsAny(text, "传媒", "游戏", "影视")) add(candidates, "512980.SH", "516010.SH", "510500.SH");
        if (containsAny(text, "计算机", "软件", "人工智能", "数字", "信创")) add(candidates, "512720.SH", "159819.SZ", "515070.SH", "510500.SH");
    }

    private static void addStyle(LinkedHashSet<String> candidates, String code, String styleTag) {
        if ("STAR".equalsIgnoreCase(styleTag) || code.startsWith("688")) add(candidates, "588000.SH", "510300.SH", "510500.SH");
        if ("CHINEXT".equalsIgnoreCase(styleTag) || code.startsWith("300") || code.startsWith("301")) add(candidates, "159915.SZ", "159919.SZ", "510300.SH");
        if ("BSE".equalsIgnoreCase(styleTag)) add(candidates, "510500.SH", "510300.SH");
        if (code.startsWith("002") || code.startsWith("003") || code.startsWith("00")) add(candidates, "159919.SZ", "510500.SH", "510300.SH");
    }

    private static void add(LinkedHashSet<String> candidates, String... symbols) {
        if (symbols == null) return;
        for (String symbol : symbols) {
            if (symbol != null && !symbol.trim().isEmpty()) candidates.add(symbol);
        }
    }

    private static boolean containsAny(String text, String... keywords) {
        if (text == null || text.trim().isEmpty() || keywords == null) return false;
        for (String keyword : keywords) {
            if (keyword != null && !keyword.isEmpty() && text.contains(keyword)) return true;
        }
        return false;
    }

    private static String text(String value) {
        return value == null ? "" : value.trim();
    }
}