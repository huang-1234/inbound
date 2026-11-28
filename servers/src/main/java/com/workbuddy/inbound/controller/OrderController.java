package com.workbuddy.inbound.controller;

import com.workbuddy.inbound.common.Common.ApiResponse;
import com.workbuddy.inbound.common.Common.RequestContext;
import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.dto.Dtos;
import com.workbuddy.inbound.service.CancelService;
import com.workbuddy.inbound.service.DetailService;
import com.workbuddy.inbound.service.OrderQueryService;
import com.workbuddy.inbound.service.OrderRefResolver;
import com.workbuddy.inbound.service.OrderService;
import com.workbuddy.inbound.service.PaymentService;
import com.workbuddy.inbound.service.QuoteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import com.workbuddy.inbound.service.RefundService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class OrderController {
    private final QuoteService quoteService;
    private final OrderService orderService;
    private final OrderQueryService orderQueryService;
    private final DetailService detailService;
    private final CancelService cancelService;
    private final RefundService refundService;
    private final PaymentService paymentService;
    private final OrderRefResolver orderRef;

    public OrderController(QuoteService quoteService, OrderService orderService, OrderQueryService orderQueryService,
                           DetailService detailService, CancelService cancelService, RefundService refundService,
                           PaymentService paymentService, OrderRefResolver orderRef) {
        this.paymentService = paymentService;
        this.orderRef = orderRef;
        this.quoteService = quoteService;
        this.orderService = orderService;
        this.orderQueryService = orderQueryService;
        this.detailService = detailService;
        this.cancelService = cancelService;
        this.refundService = refundService;
    }

    @PostMapping("/orders/quotes")
    public ApiResponse<Map<String, Object>> quote(@Valid @RequestBody Dtos.QuoteRequest req) {
        return ApiResponse.ok(quoteService.quote(req));
    }

    @PostMapping("/orders")
    public ApiResponse<Map<String, Object>> create(@Valid @RequestBody Dtos.CreateOrderRequest req) {
        return ApiResponse.ok(orderService.create(req));
    }

    /** 当前用户的订单列表：userId 只从 token 推导，分页游标不透明。 */
    @Operation(
            summary = "当前用户订单列表",
            description = "从 Authorization 推导用户，不接受 userId 参数。按订单倒序游标分页；"
                    + "响应只含摘要，证件/条款/退款详情请走订单详情接口。")
    @GetMapping("/orders")
    public ApiResponse<Map<String, Object>> list(
            @Parameter(description = "上一页返回的 nextCursor；首页不传", example = "")
            @RequestParam(name = "cursor", required = false) String cursor,
            @Parameter(description = "每页条数，1–100，默认 20", example = "20")
            @RequestParam(name = "limit", required = false) Integer limit,
            @Parameter(description = "按订单状态过滤，大小写不敏感；不传则全部。常用值 "
                    + "PENDING_PAY / CONFIRMED / CANCELLED（PAID 是秒级瞬态，会被酒店确认立刻推进为 CONFIRMED，"
                    + "不适合作列表过滤条件）")
            @RequestParam(name = "status", required = false) String status) {
        return ApiResponse.ok(orderQueryService.list(cursor, limit, status));
    }

    @Operation(
            summary = "订单详情",
            description = "orderId 按字符串接收：既可传内部主键（如 6），也可传订单号（如 INB20261128161742862084），二者等价；都查不到返回 404 ORDER_NOT_FOUND。")
    @GetMapping("/orders/{orderId}")
    public ResponseEntity<Object> detail(
            @Parameter(description = "订单引用（字符串）：内部 id 或订单号，两种写法等价", example = "6")
            @PathVariable String orderId,
            @RequestHeader(name = "If-None-Match", required = false) String ifNoneMatch) {
        Model.Order order = detailService.order(orderRef.resolve(orderId), RequestContext.get().getUserId());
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

    @Operation(summary = "支付结果查询", description = "orderId 按字符串接收，支持内部 id 或订单号，规则同订单详情。")
    @GetMapping("/orders/{orderId}/pay-result")
    public ApiResponse<Map<String, Object>> payResult(
            @Parameter(description = "订单引用（字符串）：内部 id 或订单号，两种写法等价", example = "6")
            @PathVariable String orderId) {
        return ApiResponse.ok(paymentService.payResult(orderRef.resolve(orderId), RequestContext.get().getUserId()));
    }

    @Operation(summary = "取消试算", description = "orderId 按字符串接收，支持内部 id 或订单号，规则同订单详情。")
    @GetMapping("/orders/{orderId}/cancel-preview")
    public ApiResponse<Map<String, Object>> cancelPreview(
            @Parameter(description = "订单引用（字符串）：内部 id 或订单号，两种写法等价", example = "6")
            @PathVariable String orderId) {
        return ApiResponse.ok(cancelService.preview(orderRef.resolve(orderId), RequestContext.get().getUserId()));
    }

    @Operation(summary = "执行取消", description = "orderId 按字符串接收，支持内部 id 或订单号；两种写法生成的幂等指纹一致。")
    @PostMapping("/orders/{orderId}/cancel")
    public ApiResponse<Map<String, Object>> cancel(
            @Parameter(description = "订单引用（字符串）：内部 id 或订单号，两种写法等价", example = "6")
            @PathVariable String orderId,
            @Valid @RequestBody Dtos.CancelRequest req) {
        return ApiResponse.ok(cancelService.cancel(orderRef.resolve(orderId), req));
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
