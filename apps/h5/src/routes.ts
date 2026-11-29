// 路由单一数据源：App 渲染与启动日志共用，避免两处定义漂移。
// 页面参数一律走 URL 的 ? 后 query，不放路由路径参数；凭证/证件号明文不进 URL。
const EXAMPLE_ORDER_ID = 'INB20261128220153513027'

export const PAGE_ROUTES = [
  { name: 'HotelListPage', path: '/hotels', example: '/hotels?checkInAt=1796886048000&checkOutAt=1797058848000&guestCount=1' },
  { name: 'HotelDetailPage', path: '/hotel-detail', example: '/hotel-detail?hotelId=134113418&checkInAt=1796886048000&checkOutAt=1797058848000&guestCount=2' },
  { name: 'CheckoutPage', path: '/checkout', example: '/checkout' },
  { name: 'OrderDetailPage', path: '/orders', example: `/orders?orderId=${EXAMPLE_ORDER_ID}` },
  { name: 'CancelPage', path: '/orders/cancel', example: `/orders/cancel?orderId=${EXAMPLE_ORDER_ID}` },
] as const

export const HTML_ENTRY = '/index.html'
