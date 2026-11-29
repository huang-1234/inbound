import { useEffect, type ReactNode } from 'react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom'
import { T, TranslationProvider } from './i18n/translateAdapter'
import { DisplayProvider, useDisplay } from './api/display'
import { SelectField } from './ui/Select/Select'
import { setAccountChangeHandler } from './api/auth'
import { clearEtags } from './api/client'
import { CheckoutPage } from './pages/CheckoutPage'
import { HotelListPage } from './pages/HotelListPage'
import { OrderDetailPage } from './pages/OrderDetailPage'
import { CancelPage } from './pages/CancelPage'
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

const ROUTE_ELEMENTS: Record<string, ReactNode> = {
  '/hotels': <HotelListPage />,
  '/checkout': <CheckoutPage />,
  '/orders': <OrderDetailPage />,
  '/orders/cancel': <CancelPage />,
}

const LANGS = ['zh-CN', 'en-US', 'de-DE', 'ru-RU']
const TIMEZONES = ['Asia/Shanghai', 'America/New_York', 'Europe/London', 'Europe/Berlin', 'Asia/Tokyo']
const LANG_OPTIONS = LANGS.map((value) => ({ value, label: value }))
const TZ_OPTIONS = TIMEZONES.map((value) => ({ value, label: value }))

function DisplayBar() {
  const { lang, tz, setLang, setTz } = useDisplay()
  return (
    <div className={styles.bar}>
      <SelectField label={<T id="LABEL_DISPLAY_LANG" />} value={lang} onValueChange={setLang} options={LANG_OPTIONS} />
      <SelectField label={<T id="LABEL_DISPLAY_TZ" />} value={tz} onValueChange={setTz} options={TZ_OPTIONS} />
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
      <Routes>
        <Route path="/" element={<Navigate to="/checkout" replace />} />
        {PAGE_ROUTES.map((route) => (
          <Route key={route.path} path={route.path} element={ROUTE_ELEMENTS[route.path]} />
        ))}
        <Route path="*" element={<Navigate to="/checkout" replace />} />
      </Routes>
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
