package net.lab1024.sa.admin.module.business.quant.market.exception;

import org.apache.commons.lang3.StringUtils;

/**
 * 量化外部数据源异常分类器。
 *
 * <p>不改变全局 ResponseDTO 结构，只在业务异常消息前增加稳定标签，方便 PC、移动端、小程序统一识别：
 * 【数据源：限流】、【数据源：超时】、【数据源：空数据】、【数据源：字段变更】、【数据源：无覆盖】、
 * 【数据源：服务不可用】、【数据源：配置未启用】、【数据源：熔断中】。</p>
 */
public final class QuantDataSourceErrorClassifier {

    private static final String PREFIX = "【数据源：";

    private QuantDataSourceErrorClassifier() {
    }

    public enum Category {
        RATE_LIMIT("限流"),
        TIMEOUT("超时"),
        EMPTY_DATA("空数据"),
        SCHEMA_CHANGED("字段变更"),
        NO_COVERAGE("无覆盖"),
        UNAVAILABLE("服务不可用"),
        DISABLED("配置未启用"),
        CIRCUIT_OPEN("熔断中"),
        UNKNOWN("未知异常");

        private final String label;

        Category(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    public static String format(String sourceName, String operation, String detail) {
        String safeDetail = StringUtils.defaultIfBlank(detail, "数据源请求失败");
        return format(classify(safeDetail), sourceName, operation, safeDetail);
    }

    public static String format(Category category, String sourceName, String operation, String detail) {
        String safeDetail = StringUtils.defaultIfBlank(detail, "数据源请求失败");
        if (isTagged(safeDetail)) {
            return safeDetail;
        }
        StringBuilder builder = new StringBuilder(PREFIX)
                .append((category == null ? Category.UNKNOWN : category).getLabel())
                .append("】");
        if (StringUtils.isNotBlank(sourceName)) {
            builder.append(sourceName);
        }
        if (StringUtils.isNotBlank(operation)) {
            if (StringUtils.isNotBlank(sourceName)) {
                builder.append(" / ");
            }
            builder.append(operation);
        }
        if (StringUtils.isNotBlank(sourceName) || StringUtils.isNotBlank(operation)) {
            builder.append("：");
        }
        builder.append(safeDetail);
        return builder.toString();
    }

    public static boolean isTagged(String message) {
        return StringUtils.defaultString(message).startsWith(PREFIX);
    }

    public static Category classify(String message) {
        String value = StringUtils.defaultString(message).toLowerCase();
        if (StringUtils.isBlank(value)) {
            return Category.UNKNOWN;
        }
        if (containsAny(value, "熔断", "circuit")) {
            return Category.CIRCUIT_OPEN;
        }
        if (containsAny(value, "429", "rate limit", "too many", "频率", "限流", "额度", "超限", "免费额度", "调用上限")) {
            return Category.RATE_LIMIT;
        }
        if (containsAny(value, "timeout", "timed out", "read timed", "sockettimeoutexception", "超时")) {
            return Category.TIMEOUT;
        }
        if (containsAny(value, "未启用", "未配置", "api key", "api-key", "base-url", "yaml", "配置")) {
            return Category.DISABLED;
        }
        if (containsAny(value, "不支持", "暂未覆盖", "无覆盖", "未覆盖", "仅支持", "不在覆盖范围", "无法覆盖")) {
            return Category.NO_COVERAGE;
        }
        if (containsAny(value, "空数据", "空响应", "返回空", "无数据", "暂无数据", "items为空", "data为空")) {
            return Category.EMPTY_DATA;
        }
        if (containsAny(value, "字段", "格式", "无法识别", "解析", "parse", "schema", "字段不完整")) {
            return Category.SCHEMA_CHANGED;
        }
        if (containsAny(value, "无法连接", "连接失败", "connection", "connect", "refused", "503", "502", "504", "不可用", "服务暂时", "服务地址")) {
            return Category.UNAVAILABLE;
        }
        return Category.UNKNOWN;
    }

    private static boolean containsAny(String value, String... keywords) {
        for (String keyword : keywords) {
            if (value.contains(keyword)) {
                return true;
            }
        }
        return false;
    }
}
