import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App } from './App'
import { bootstrapAuth } from './api/auth'
import { createLocalTranslationSdk, setTranslationSdk } from './i18n/sdk'
import { en } from './i18n/en-US'
import { patterns, phrases } from './i18n/phrases'
import { t2s } from './i18n/t2s'
import './styles/global.css'

// 注入内置语言包（词条级离线翻译）与透传短语/模式词典（数据归一）：
// en-US 全量覆盖 zh 词条，缺词降级中文原文；zh 用户的透传内容做字级繁转简（懒加载，原文数据不变）；
// en 用户的后端下发文本走「短语词典 → 模式句」两级查找，未命中保持原文。
setTranslationSdk(createLocalTranslationSdk({ 'en-US': en }, 'local-1.0.0', phrases, t2s, patterns))

bootstrapAuth()

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
