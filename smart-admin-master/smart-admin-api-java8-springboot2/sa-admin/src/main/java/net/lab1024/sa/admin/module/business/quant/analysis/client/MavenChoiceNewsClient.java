package net.lab1024.sa.admin.module.business.quant.analysis.client;

import com.eastmoney.api.UserAPI;
import com.eastmoney.callback.user.UserCallBack;
import com.eastmoney.callback.user.UserDataCallBack;
import com.eastmoney.callback.user.UserLogCallBack;
import com.eastmoney.entity.EQData;
import com.eastmoney.entity.EQMSG;
import com.eastmoney.thread.ExplainClient;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.MarketEventVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.PreDestroy;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Service
public class MavenChoiceNewsClient {

    private static final DateTimeFormatter CHOICE_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final List<DateTimeFormatter> OUTPUT_TIME_FORMATTERS = Arrays.asList(
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
    );

    @Value("${quant.choice.enabled:false}")
    private boolean enabled;

    @Value("${quant.choice.library-path:}")
    private String libraryPath;

    @Value("${quant.choice.server-list-dir:}")
    private String serverListDir;

    @Value("${quant.choice.username:}")
    private String username;

    @Value("${quant.choice.password:}")
    private String password;

    private volatile boolean startupAttempted;
    private volatile boolean available;
    private UserAPI userApi;

    public boolean isEnabledAndConfigured() {
        return enabled && StringUtils.isNotBlank(libraryPath) && StringUtils.isNotBlank(serverListDir);
    }

    public List<MarketEventVO> searchNews(List<String> codes, LocalDate tradeDate, int limit) {
        if (!isEnabledAndConfigured() || codes == null || codes.isEmpty()) {
            return Collections.emptyList();
        }
        ensureStarted();
        List<String> queryCodes = codes.subList(0, Math.min(codes.size(), 30));
        String start = tradeDate.atStartOfDay().format(CHOICE_TIME);
        String end = tradeDate.atTime(23, 59, 59).format(CHOICE_TIME);
        EQData data = userApi.cfn(
                String.join(",", queryCodes),
                "companynews,industrynews,report,tradeinfo",
                1,
                "starttime=" + start + ",endtime=" + end
        );
        return parseNewsData(data, tradeDate, limit);
    }

    private synchronized void ensureStarted() {
        if (available) {
            return;
        }
        if (startupAttempted) {
            throw new BusinessException("Choice SDK尚未就绪，请检查账号权限后重启后端");
        }
        startupAttempted = true;
        try {
            HashMap<String, UserCallBack> callbacks = new HashMap<>();
            callbacks.put("msg", new UserDataCallBack() {
                @Override
                public void callback(EQMSG data) {
                    log.debug("Choice callback requestId={}, serialId={}", data.getRequestID(), data.getSerialID());
                }
            });
            callbacks.put("log", new UserLogCallBack() {
                @Override
                public void callback(String message) {
                    log.debug("Choice SDK: {}", message);
                }
            });
            ExplainClient.start(callbacks);
            userApi = new UserAPI(ExplainClient.getSystemTaskQueue());
            userApi.setJniEnv(libraryPath);
            userApi.setserverlistdir(serverListDir);
            String options = StringUtils.isNoneBlank(username, password)
                    ? "UserName=" + username + ",Password=" + password
                    : "";
            int result = userApi.start(options);
            if (result != 0) {
                throw new BusinessException("Choice SDK登录失败，错误码：" + result + "（" + userApi.geterrstring(result, 0) + "）");
            }
            available = true;
            log.info("Choice SDK初始化成功");
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Choice SDK初始化失败", e);
            throw new BusinessException("Choice SDK初始化失败，请检查DLL目录和激活状态");
        }
    }

    private List<MarketEventVO> parseNewsData(EQData data, LocalDate tradeDate, int limit) {
        if (data == null) {
            return Collections.emptyList();
        }
        if (data.getErrCode() != 0) {
            throw new BusinessException("Choice资讯接口返回错误码：" + data.getErrCode() + "（" + data.getErrString() + "）");
        }
        String[] indicators = data.getIndicatorArray();
        Object[][][] values = data.getValueArray();
        if (indicators == null || values == null) {
            return Collections.emptyList();
        }
        Map<String, Integer> indicatorIndex = new HashMap<>();
        for (int i = 0; i < indicators.length; i++) {
            indicatorIndex.put(StringUtils.defaultString(indicators[i]).toLowerCase(Locale.ROOT), i);
        }

        Map<String, MarketEventVO> eventMap = new LinkedHashMap<>();
        for (Object[][] value : values) {
            int rowCount = maxRowCount(value);
            for (int row = 0; row < rowCount && eventMap.size() < limit; row++) {
                String title = text(valueAt(value, indicatorIndex, "title", row));
                LocalDateTime publishTime = parseOutputTime(text(valueAt(value, indicatorIndex, "datetime", row)));
                if (StringUtils.isBlank(title) || publishTime == null || !tradeDate.equals(publishTime.toLocalDate())) {
                    continue;
                }
                String eventId = text(valueAt(value, indicatorIndex, "infocode", row));
                if (StringUtils.isBlank(eventId)) {
                    eventId = title + "@" + publishTime;
                }
                MarketEventVO event = new MarketEventVO();
                event.setEventId(eventId);
                event.setTitle(title);
                event.setMediaName(firstNotBlank(
                        text(valueAt(value, indicatorIndex, "medianname", row)),
                        text(valueAt(value, indicatorIndex, "medianame", row)),
                        "东方财富Choice"));
                event.setSourceUrl(toHttps(text(valueAt(value, indicatorIndex, "url", row))));
                event.setPublishTime(publishTime);
                eventMap.putIfAbsent(eventId, event);
            }
        }
        List<MarketEventVO> result = new ArrayList<>(eventMap.values());
        result.sort(Comparator.comparing(MarketEventVO::getPublishTime).reversed());
        return new ArrayList<>(result.subList(0, Math.min(result.size(), limit)));
    }

    private int maxRowCount(Object[][] value) {
        int count = 0;
        if (value != null) {
            for (Object[] field : value) {
                count = Math.max(count, field == null ? 0 : field.length);
            }
        }
        return count;
    }

    private Object valueAt(Object[][] value, Map<String, Integer> indicatorIndex, String indicator, int row) {
        Integer fieldIndex = indicatorIndex.get(indicator);
        if (fieldIndex == null || value == null || fieldIndex >= value.length || value[fieldIndex] == null || row >= value[fieldIndex].length) {
            return null;
        }
        return value[fieldIndex][row];
    }

    private LocalDateTime parseOutputTime(String value) {
        for (DateTimeFormatter formatter : OUTPUT_TIME_FORMATTERS) {
            try {
                return LocalDateTime.parse(value, formatter);
            } catch (DateTimeParseException ignored) {
                // Try the next documented Choice format.
            }
        }
        try {
            return LocalDate.parse(value, DateTimeFormatter.ISO_LOCAL_DATE).atStartOfDay();
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private String firstNotBlank(String... values) {
        for (String value : values) {
            if (StringUtils.isNotBlank(value)) {
                return value;
            }
        }
        return "";
    }

    private String toHttps(String value) {
        return StringUtils.defaultString(value).replaceFirst("^http://", "https://");
    }

    @PreDestroy
    public synchronized void stop() {
        if (userApi != null) {
            try {
                userApi.stop();
            } catch (Exception e) {
                log.debug("Choice SDK停止失败", e);
            }
        }
        try {
            ExplainClient.stop();
        } catch (Exception e) {
            log.debug("Choice回调线程停止失败", e);
        }
    }
}
