import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { T } from '../i18n/translateAdapter'
import { Button } from '../ui/Button/Button'
import { ApiError } from '../api/client'
import { getTerms } from '../api/orders'
import type { TermsSection } from '../api/types'
import styles from './TermsBlock.module.css'

export function TermsBlock({ scene, lang, version, sections }: {
  scene: string
  lang: string
  version: string
  sections?: TermsSection[]
}) {
  const [showChinese, setShowChinese] = useState(false)
  const query = useQuery({
    queryKey: ['terms', scene, lang],
    queryFn: ({ signal }) => getTerms(scene, lang, signal),
    enabled: !sections,
  })
  const unavailable = query.error instanceof ApiError && query.error.code === 'TERMS_LANG_UNAVAILABLE'
  const chinese = useQuery({
    queryKey: ['terms', scene, 'zh-CN'],
    queryFn: ({ signal }) => getTerms(scene, 'zh-CN', signal),
    enabled: unavailable || showChinese,
  })
  const active = showChinese ? chinese.data?.sections : (sections ?? query.data?.sections ?? (unavailable ? chinese.data?.sections : undefined))

  return (
    <section className="card">
      <T id="TERMS_TITLE" className="card-title" />
      {unavailable && <div className="notice-banner"><T id="ERROR_TERMS_LANG_UNAVAILABLE" /></div>}
      <div className={styles.legal} translate="no" data-notranslate>
        {active?.map((section) => <p key={section.sectionCode}>{section.content}</p>)}
      </div>
      <span className={styles.version} translate="no" data-notranslate>{version}</span>
      <Button variant="secondary" onClick={() => setShowChinese((value) => !value)}>
        <T id="BTN_VIEW_CHINESE_ORIGINAL" />
      </Button>
    </section>
  )
}
