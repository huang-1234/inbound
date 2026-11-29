import { Suspense, lazy, useEffect, type ReactNode } from 'react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom'
import { T, TranslationProvider } from './i18n/translateAdapter'
import { DisplayProvider, useDisplay } from './api/display'
import { setAccountChangeHandler } from './api/auth'
import { clearEtags } from './api/client'
import { PAGE_ROUTES } from './routes'
import styles from './App.module.css'

declare global {
  interface Window {
    __AUTH__?: { token: string; userId: string; expiresAt: number }
  }
}

const queryClient = new QueryClient({
  defaultOptions: { queries: { retry: false, refetchOnWindowFocus: false } },
})

setAccountChangeHandler(() => {
  queryClient.clear()
  clearEtags()
})

// 路由级懒加载：页面各成一个 chunk，首屏只下当前页所需代码。
// FE-L1-25：重依赖必须按需 import()，首屏 gzip ≤ 200KB。
const HotelListPage = lazy(() => import('./pages/HotelListPage').then((m) => ({ default: m.HotelListPage })))
const HotelDetailPage = lazy(() => import('./pages/HotelDetailPage').then((m) => ({ default: m.HotelDetailPage })))
const CheckoutPage = lazy(() => import('./pages/CheckoutPage').then((m) => ({ default: m.CheckoutPage })))
const OrderDetailPage = lazy(() => import('./pages/OrderDetailPage').then((m) => ({ default: m.OrderDetailPage })))
const CancelPage = lazy(() => import('./pages/CancelPage').then((m) => ({ default: m.CancelPage })))

const ROUTE_ELEMENTS: Record<string, ReactNode> = {
  '/hotels': <HotelListPage />,
  '/hotel-detail': <HotelDetailPage />,
  '/checkout': <CheckoutPage />,
  '/orders': <OrderDetailPage />,
  '/orders/cancel': <CancelPage />,
}

const LANGS = ['zh-CN', 'en-US', 'de-DE', 'ru-RU']
const TIMEZONES = ['Asia/Shanghai', 'America/New_York', 'Europe/London', 'Europe/Berlin', 'Asia/Tokyo']
function DisplayBar() {
  const { lang, tz, setLang, setTz } = useDisplay()
  return (
    <div className={styles.bar}>
      <label>
        <T id="LABEL_DISPLAY_LANG" />
        <select value={lang} onChange={(event) => setLang(event.target.value)}>
          {LANGS.map((item) => <option key={item} value={item}>{item}</option>)}
        </select>
      </label>
      <label>
        <T id="LABEL_DISPLAY_TZ" />
        <select value={tz} onChange={(event) => setTz(event.target.value)}>
          {TIMEZONES.map((item) => <option key={item} value={item}>{item}</option>)}
        </select>
      </label>
    </div>
  )
}

function Routing() {
  const { lang, setLang } = useDisplay()
  const pseudo = new URLSearchParams(window.location.search).get('pseudo')

  useEffect(() => {
    if (pseudo === 'de') setLang('de-DE')
    if (pseudo === 'ru') setLang('ru-RU')
  }, [pseudo, setLang])

  return (
    <TranslationProvider lang={lang}>
      <DisplayBar />
      <Suspense fallback={<div className={styles.loading} />}>
        <Routes>
          <Route path="/" element={<Navigate to="/checkout" replace />} />
          {PAGE_ROUTES.map((route) => (
            <Route key={route.path} path={route.path} element={ROUTE_ELEMENTS[route.path]} />
          ))}
          <Route path="*" element={<Navigate to="/checkout" replace />} />
        </Routes>
      </Suspense>
    </TranslationProvider>
  )
}

export function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <DisplayProvider>
        <BrowserRouter>
          <Routing />
        </BrowserRouter>
      </DisplayProvider>
    </QueryClientProvider>
  )
}
