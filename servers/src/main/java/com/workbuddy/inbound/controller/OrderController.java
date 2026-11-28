package com.workbuddy.inbound.controller;

import com.workbuddy.inbound.common.Common.ApiResponse;
import com.workbuddy.inbound.common.Common.RequestContext;
import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.dto.Dtos;
import com.workbuddy.inbound.service.CancelService;
import com.workbuddy.inbound.service.DetailService;
import com.workbuddy.inbound.service.OrderService;
import com.workbuddy.inbound.service.PaymentService;
import com.workbuddy.inbound.service.QuoteService;
import com.workbuddy.inbound.service.RefundService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class OrderController {
    private final QuoteService quoteService;
    private final OrderService orderService;
    private final DetailService detailService;
    private final CancelService cancelService;
    private final RefundService refundService;
    private final PaymentService paymentService;

    public OrderController(QuoteService quoteService, OrderService orderService, DetailService detailService,
                           CancelService cancelService, RefundService refundService, PaymentService paymentService) {
        this.quoteService = quoteService;
        this.orderService = orderService;
        this.detailService = detailService;
        this.cancelService = cancelService;
        this.refundService = refundService;
        this.paymentService = paymentService;
    }

    @PostMapping("/orders/quotes")
    public ApiResponse<Map<String, Object>> quote(@Valid @RequestBody Dtos.QuoteRequest req) {
        return ApiResponse.ok(quoteService.quote(req));
    }

    @PostMapping("/orders")
    public ApiResponse<Map<String, Object>> create(@Valid @RequestBody Dtos.CreateOrderRequest req) {
        return ApiResponse.ok(orderService.create(req));
    }

    @GetMapping("/orders/{orderId}")
    public ResponseEntity<Object> detail(@PathVariable long orderId,
                                         @RequestHeader(name = "If-None-Match", required = false) String ifNoneMatch) {
        Model.Order order = detailService.order(orderId, RequestContext.get().getUserId());
        String etag = detailService.etag(order);
        String serverTime = String.valueOf(System.currentTimeMillis());
        if (etag.equals(ifNoneMatch)) {
            return ResponseEntity.status(304).header("ETag", etag).header("X-Server-Time", serverTime).build();
        }
        return ResponseEntity.ok()
                .header("ETag", etag)
                .header("X-Server-Time", serverTime)
                .body(ApiResponse.ok(detailService.detail(order)));
    }

    @GetMapping("/orders/{orderId}/pay-result")
    public ApiResponse<Map<String, Object>> payResult(@PathVariable long orderId) {
        return ApiResponse.ok(paymentService.payResult(orderId, RequestContext.get().getUserId()));
    }

    @GetMapping("/orders/{orderId}/cancel-preview")
    public ApiResponse<Map<String, Object>> cancelPreview(@PathVariable long orderId) {
        return ApiResponse.ok(cancelService.preview(orderId, RequestContext.get().getUserId()));
    }

    @PostMapping("/orders/{orderId}/cancel")
    public ApiResponse<Map<String, Object>> cancel(@PathVariable long orderId,
                                                   @Valid @RequestBody Dtos.CancelRequest req) {
        return ApiResponse.ok(cancelService.cancel(orderId, req));
    }

    @GetMapping("/refunds/{refundId}")
    public ResponseEntity<Object> refund(@PathVariable long refundId,
                                         @RequestHeader(name = "If-None-Match", required = false) String ifNoneMatch) {
        Model.Refund refund = refundService.refund(refundId, RequestContext.get().getUserId());
        String etag = refundService.etag(refund);
        String serverTime = String.valueOf(System.currentTimeMillis());
        if (etag.equals(ifNoneMatch)) {
            return ResponseEntity.status(304).header("ETag", etag).header("X-Server-Time", serverTime).build();
        }
        return ResponseEntity.ok()
                .header("ETag", etag)
                .header("X-Server-Time", serverTime)
                .body(ApiResponse.ok(refundService.progress(refund)));
    }
}
