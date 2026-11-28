#!/bin/zsh
# 只用「订单号」打通整条链路：询价→下单→回调→详情→支付结果→试算→取消，验证 §5.3 路径参数兼容。
set -e
BASE="${API_BASE:-http://localhost:8080}"
H=(-H "Authorization: Bearer u_${VERIFY_USER:-7777}" -H "X-Display-Lang: en-US" -H "X-Display-Tz: America/New_York" -H "X-Client-Version: h5.3.2.1")
IN=$(( $(date +%s) * 1000 + 259200000 )); OUT=$(( IN + 172800000 ))

Q=$(curl -s "${H[@]}" -H "Content-Type: application/json" -d "{\"hotelId\":\"88210031\",\"roomTypeId\":\"55201\",\"checkInAt\":$IN,\"checkOutAt\":$OUT,\"guestCount\":1,\"displayCurrency\":\"USD\"}" $BASE/api/v1/orders/quotes)
QID=$(echo "$Q" | jq -r .data.quoteId)
C=$(curl -s "${H[@]}" -H "Content-Type: application/json" -H "X-Idempotency-Key: ordno-$(date +%s%N)" -d "{\"quoteId\":\"$QID\",\"displayCurrency\":\"USD\",\"guests\":[{\"givenName\":\"John\",\"surname\":\"Smith\",\"docType\":\"PASSPORT\",\"docNo\":\"E12345678\",\"nationality\":\"US\",\"issuingCountry\":\"US\",\"docExpireAt\":1827936000000,\"isPrimary\":true}],\"contact\":{\"email\":\"j@e.com\",\"phoneIntl\":\"+12125550123\"},\"termsAccepted\":{\"version\":\"cn-2026-11-01\",\"lang\":\"en-US\"}}" $BASE/api/v1/orders)
OID=$(echo "$C" | jq -r .data.orderId); ONO=$(echo "$C" | jq -r .data.orderNo)
printf "%-46s %s\n" "下单" "id=$OID orderNo=$ONO"

D=$(curl -s "${H[@]}" $BASE/api/v1/orders/$ONO)
printf "%-46s %s\n" "GET /orders/{orderNo}" "$(echo "$D" | jq -r .code) orderId=$(echo "$D" | jq -r .data.orderId) orderNo=$(echo "$D" | jq -r .data.orderNo)"
[ "$(echo "$D" | jq -r .data.orderId)" = "$OID" ] && echo "  ✓ 订单号解析到同一主键"

BODY=$(python3 - "$ONO" <<'PY'
import sys,json,hmac,hashlib,time
p={"payNo":"PAY-ORDNO-"+str(int(time.time())),"orderNo":sys.argv[1],"payAmount":123456,"currency":"CNY","paidAt":int(time.time()*1000)}
c=json.dumps(dict(sorted(p.items())),separators=(',',':'))
p["sign"]=hmac.new(b"dev-pay-secret",c.encode(),hashlib.sha256).hexdigest()
print(json.dumps(p,separators=(',',':')))
PY
)
printf "%-46s %s\n" "支付回调" "$(curl -s -H 'Content-Type: application/json' -d "$BODY" $BASE/api/v1/internal/payments/callback | jq -r .code)"

P=$(curl -s "${H[@]}" $BASE/api/v1/orders/$ONO/pay-result)
printf "%-46s %s\n" "GET /orders/{orderNo}/pay-result" "$(echo "$P" | jq -r .code) orderStatus=$(echo "$P" | jq -r .data.orderStatus)"
V=$(curl -s "${H[@]}" $BASE/api/v1/orders/$ONO/cancel-preview)
printf "%-46s %s\n" "GET /orders/{orderNo}/cancel-preview" "$(echo "$V" | jq -r .code) isFreeCancel=$(echo "$V" | jq -r .data.isFreeCancel)"

X=$(curl -s "${H[@]}" -H 'Content-Type: application/json' -H "X-Idempotency-Key: ordno-cx-$(date +%s%N)" -d '{"cancelReasonCode":"PLAN_CHANGED","expectedPenalty":{"amount":0,"currency":"CNY"}}' $BASE/api/v1/orders/$ONO/cancel)
printf "%-46s %s\n" "POST /orders/{orderNo}/cancel" "$(echo "$X" | jq -r .code) refundId=$(echo "$X" | jq -r .data.refundId) refundNo=$(echo "$X" | jq -r .data.refundNo)"
[ "$(echo "$X" | jq -r .data.orderId)" = "$OID" ] && echo "  ✓ 取消按订单号提交，返回的主键与下单一致"

echo "--- 反例 ---"
for p in abc 20261128161742862084 INB99999999999999999999; do
  printf "%-46s %s\n" "GET /orders/$p" "$(curl -s -o /tmp/n.json -w '%{http_code}' "${H[@]}" $BASE/api/v1/orders/$p) $(jq -r .code /tmp/n.json)"
done
