#!/bin/zsh
# 服务端接口冒烟：跑一遍询价→下单→支付回调→取消，并检查 8 个接口 + 探针/指标。
# 前置：MySQL 8 已启动、服务端已在 8080 运行、种子数据已入库。
# 注意：每次执行都会在库里新建一笔订单（真实写操作），只用于本地验证。
set -e
BASE="${API_BASE:-http://localhost:8080}"
H=(-H "Authorization: Bearer u_${VERIFY_USER:-7777}" -H "X-Display-Lang: en-US" -H "X-Display-Tz: America/New_York" -H "X-Client-Version: h5.3.2.1")
code(){ curl -s -o /dev/null -w "%{http_code}" "$@"; }
IN=$(( $(date +%s) * 1000 + 259200000 )); OUT=$(( IN + 172800000 ))
printf "%-42s %s\n" "GET  /actuator/health" "$(code $BASE/actuator/health)"
printf "%-42s %s\n" "GET  /api/v1/terms" "$(code "${H[@]}" "$BASE/api/v1/terms?scene=BOOKING&lang=en-US")"
printf "%-42s %s\n" "GET  /api/v1/terms (no auth -> 401)" "$(code "$BASE/api/v1/terms?scene=BOOKING&lang=en-US")"
Q=$(curl -s "${H[@]}" -H "Content-Type: application/json" -d "{\"hotelId\":\"88210031\",\"roomTypeId\":\"55201\",\"checkInAt\":$IN,\"checkOutAt\":$OUT,\"guestCount\":1,\"displayCurrency\":\"USD\"}" $BASE/api/v1/orders/quotes)
QID=$(echo "$Q" | jq -r .data.quoteId)
printf "%-42s %s\n" "POST /api/v1/orders/quotes" "$(echo "$Q" | jq -r .code) quoteId=$QID"
C=$(curl -s "${H[@]}" -H "Content-Type: application/json" -H "X-Idempotency-Key: verify-$(date +%s%N)" -d "{\"quoteId\":\"$QID\",\"displayCurrency\":\"USD\",\"guests\":[{\"givenName\":\"John\",\"surname\":\"Smith\",\"docType\":\"PASSPORT\",\"docNo\":\"E12345678\",\"nationality\":\"US\",\"issuingCountry\":\"US\",\"docExpireAt\":1827936000000,\"isPrimary\":true}],\"contact\":{\"email\":\"j@e.com\",\"phoneIntl\":\"+12125550123\"},\"termsAccepted\":{\"version\":\"cn-2026-11-01\",\"lang\":\"en-US\"}}" $BASE/api/v1/orders)
OID=$(echo "$C" | jq -r .data.orderId); ONO=$(echo "$C" | jq -r .data.orderNo)
printf "%-42s %s\n" "POST /api/v1/orders" "$(echo "$C" | jq -r .code) orderId=$OID"
printf "%-42s %s\n" "GET  /api/v1/orders/{id}" "$(code "${H[@]}" $BASE/api/v1/orders/$OID)"
printf "%-42s %s\n" "GET  /api/v1/orders/{id}/pay-result" "$(code "${H[@]}" $BASE/api/v1/orders/$OID/pay-result)"
BODY=$(python3 - "$ONO" <<'PY'
import sys,json,hmac,hashlib
p={"payNo":"PAY-VERIFY-"+str(int(__import__('time').time())),"orderNo":sys.argv[1],"payAmount":123456,"currency":"CNY","paidAt":int(__import__('time').time()*1000)}
c=json.dumps(dict(sorted(p.items())),separators=(',',':'))
p["sign"]=hmac.new(b"dev-pay-secret",c.encode(),hashlib.sha256).hexdigest()
print(json.dumps(p,separators=(',',':')))
PY
)
printf "%-42s %s\n" "POST /api/v1/internal/payments/callback" "$(curl -s -H 'Content-Type: application/json' -d "$BODY" $BASE/api/v1/internal/payments/callback | jq -r .code)"
printf "%-42s %s\n" "GET  /api/v1/orders/{id}/cancel-preview" "$(code "${H[@]}" $BASE/api/v1/orders/$OID/cancel-preview)"
X=$(curl -s "${H[@]}" -H 'Content-Type: application/json' -H "X-Idempotency-Key: cx-$(date +%s%N)" -d '{"cancelReasonCode":"PLAN_CHANGED","expectedPenalty":{"amount":0,"currency":"CNY"}}' $BASE/api/v1/orders/$OID/cancel)
RID=$(echo "$X" | jq -r .data.refundId)
printf "%-42s %s\n" "POST /api/v1/orders/{id}/cancel" "$(echo "$X" | jq -r .code) refundId=$RID"
printf "%-42s %s\n" "GET  /api/v1/refunds/{refundId}" "$(code "${H[@]}" $BASE/api/v1/refunds/$RID)"
printf "%-42s %s\n" "GET  /actuator/prometheus" "$(code $BASE/actuator/prometheus)"
