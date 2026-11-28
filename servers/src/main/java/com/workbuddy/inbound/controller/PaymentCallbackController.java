package com.workbuddy.inbound.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.dto.Dtos;
import com.workbuddy.inbound.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/internal")
public class PaymentCallbackController {
    private final PaymentService paymentService;
    private final ObjectMapper mapper = new ObjectMapper();

    public PaymentCallbackController(PaymentService paymentService) { this.paymentService = paymentService; }

    /** 契约 §5.8：响应固定 `{"code":"OK"}`，重复回调也返回成功，避免支付网关无限重试。 */
    @PostMapping("/payments/callback")
    public Map<String, Object> callback(@Valid @RequestBody String rawBody) {
        Dtos.PayCallbackRequest req;
        try {
            req = mapper.readValue(rawBody, Dtos.PayCallbackRequest.class);
        } catch (Exception e) {
            Map<String, Object> params = new HashMap<>();
            params.put("field", "body");
            throw new BizException(ErrorCode.INVALID_PARAM, params);
        }
        paymentService.callback(req, rawBody);
        Map<String, Object> ok = new HashMap<>();
        ok.put("code", "OK");
        return ok;
    }
}
