package com.workbuddy.inbound.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.TreeMap;

/**
 * 支付回调签名：对 body 中除 sign 外的字段做排序序列化后取 HMAC-SHA256。
 * 双方都按同一 canonical 规则计算，避免字段顺序影响验签。
 */
public final class PaySignature {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private PaySignature() {}

    public static String canonical(String rawBody) {
        try {
            JsonNode node = MAPPER.readTree(rawBody);
            Map<String, Object> sorted = new TreeMap<>();
            node.fields().forEachRemaining(e -> sorted.put(e.getKey(), MAPPER.convertValue(e.getValue(), Object.class)));
            sorted.remove("sign");
            return MAPPER.writeValueAsString(sorted);
        } catch (Exception e) {
            throw new BizException(ErrorCode.INVALID_PARAM);
        }
    }

    public static String sign(String canonicalBody, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(canonicalBody.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR);
        }
    }

    public static boolean verify(String rawBody, String sign, String secret) {
        if (rawBody == null || sign == null || secret == null) return false;
        return MessageDigest.isEqual(
                sign(canonical(rawBody), secret).getBytes(StandardCharsets.UTF_8),
                sign.getBytes(StandardCharsets.UTF_8));
    }
}
