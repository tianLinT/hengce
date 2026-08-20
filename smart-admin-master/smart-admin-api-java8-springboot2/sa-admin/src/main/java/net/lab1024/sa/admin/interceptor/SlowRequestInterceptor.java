package net.lab1024.sa.admin.interceptor;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * 慢接口日志拦截器。
 *
 * <p>只记录超过阈值的请求，方便线上排查 AKShare、数据库或页面接口慢的问题。</p>
 */
@Slf4j
@Component
public class SlowRequestInterceptor implements HandlerInterceptor {

    private static final String START_TIME_ATTRIBUTE = SlowRequestInterceptor.class.getName() + ".START";

    @Value("${quant.ops.slow-api-threshold-millis:1500}")
    private long slowApiThresholdMillis;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        request.setAttribute(START_TIME_ATTRIBUTE, System.currentTimeMillis());
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        Object value = request.getAttribute(START_TIME_ATTRIBUTE);
        if (!(value instanceof Long)) {
            return;
        }
        long durationMillis = System.currentTimeMillis() - (Long) value;
        if (durationMillis < Math.max(100L, slowApiThresholdMillis)) {
            return;
        }
        String handlerName = resolveHandlerName(handler);
        String queryString = StringUtils.defaultString(request.getQueryString());
        String uri = request.getRequestURI() + (StringUtils.isBlank(queryString) ? "" : "?" + queryString);
        log.warn("SLOW_API duration={}ms status={} method={} uri={} handler={} remote={} error={}",
                durationMillis,
                response.getStatus(),
                request.getMethod(),
                uri,
                handlerName,
                request.getRemoteAddr(),
                ex == null ? "" : ex.getClass().getSimpleName());
    }

    private String resolveHandlerName(Object handler) {
        if (handler instanceof HandlerMethod) {
            HandlerMethod method = (HandlerMethod) handler;
            return method.getBeanType().getSimpleName() + "#" + method.getMethod().getName();
        }
        return handler == null ? "UNKNOWN" : handler.getClass().getSimpleName();
    }
}