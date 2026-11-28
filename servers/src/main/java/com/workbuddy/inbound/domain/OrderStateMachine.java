package com.workbuddy.inbound.domain;

import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * 订单状态迁移的<b>内存侧</b>守卫：校验 (当前状态 == 期望前置状态) 且 (迁移合法)，通过后改写内存对象的
 * {@code status/version/updatedAt}。
 *
 * <p><b>它不写库</b>。真实落库由 {@code TradeRepository.casOrderStatus} 完成
 * （{@code UPDATE ... WHERE id=? AND status=? AND version=?}）。调用方的标准姿势是：
 * <pre>
 * int rows = repo.casOrderStatus(id, FROM, version, TO, now);   // ① 先 CAS 抢库
 * if (rows == 0) throw new BizException(ORDER_STATUS_CONFLICT); //    抢不到说明并发被改
 * stateMachine.transition(order, FROM, TO, "EVENT", now);       // ② 再把内存对象对齐
 * </pre>
 * 顺序不能反：先改内存再抢库，一旦 CAS 失败内存对象就与库不一致，后续同事务里的写会基于错误的 version。
 *
 * <p>之所以单独抽成一个 {@code @Component} 而不是静态方法，是为了让 service 层通过构造器注入依赖，
 * 便于测试里替换与显式表达“这是一条业务规则”。
 */
@Component
public class OrderStateMachine {

    /**
     * 校验并执行一次状态迁移（仅内存）。
     *
     * @param order 订单对象，{@code null} 视为订单不存在
     * @param from  调用方认为的当前状态；与对象实际状态不符即判定为并发冲突
     * @param to    目标状态
     * @param event 迁移原因的事件码（如 {@code PAY_PREPARED}）；<b>当前仅作语义标注，未参与校验与日志</b>，
     *              实际事件由调用方单独写 {@code order_events} 与 outbox
     * @param at    迁移时间点（epoch 毫秒），同时写入 {@code updatedAt}
     * @throws BizException {@code ORDER_NOT_FOUND}（order 为 null）、
     *                      {@code ORDER_STATUS_CONFLICT}（状态非法或当前值无法解析，params 带 {@code currentStatus}）
     */
    public void transition(Model.Order order, OrderStatus from, OrderStatus to, String event, long at) {
        if (order == null) throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        OrderStatus current;
        try {
            current = OrderStatus.valueOf(order.getStatus());
        } catch (RuntimeException e) {
            // 库里存了枚举之外的脏值：按状态冲突处理，不抛 500，避免脏数据把接口打成内部错误
            throw new BizException(ErrorCode.ORDER_STATUS_CONFLICT);
        }
        // 双条件：前置状态必须是调用方以为的那个（防“别人已经推进过”），且迁移在图上可达（防业务非法跳转）
        if (current != from || !current.canTransitionTo(to)) {
            Map<String, Object> params = new HashMap<>();
            params.put("currentStatus", current.name());
            throw new BizException(ErrorCode.ORDER_STATUS_CONFLICT, params);
        }
        order.setStatus(to.name());
        order.setVersion(order.getVersion() + 1);  // 与 CAS 的自增保持一致，保证后续写用的 version 是对的
        order.setUpdatedAt(at);
    }
}
