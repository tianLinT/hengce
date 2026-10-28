package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** 统一生成跨推荐入口可比较的因子配置指纹。 */
public final class QuantFactorConfigFingerprint {

    private QuantFactorConfigFingerprint() {
    }

    public static String of(QuantFactorConfigEntity config) {
        try {
            String json = JSON.toJSONString(config);
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte item : bytes) hex.append(String.format("%02x", item & 0xff));
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException("无法生成因子配置指纹", e);
        }
    }
}
