import { useEffect } from 'react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom'
import { T, TranslationProvider } from './i18n/translateAdapter'
import { DisplayProvider, useDisplay } from './api/display'
import { setAccountChangeHandler, setAuth } from './api/auth'
import { clearEtags } from './api/client'
import { CheckoutPage } from './pages/CheckoutPage'
import { OrderDetailPage } from './pages/OrderDetailPage'
import { CancelPage } from './pages/CancelPage'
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
      <Routes>
        <Route path="/" element={<Navigate to="/checkout" replace />} />
        <Route path="/checkout" element={<CheckoutPage />} />
        <Route path="/orders/:orderId" element={<OrderDetailPage />} />
        <Route path="/orders/:orderId/cancel" element={<CancelPage />} />
        <Route path="*" element={<Navigate to="/checkout" replace />} />
      </Routes>
    </TranslationProvider>
  )
}

export function App() {
  useEffect(() => {
    const auth = window.__AUTH__
    if (auth) setAuth(auth.token, auth.userId, auth.expiresAt)
  }, [])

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
