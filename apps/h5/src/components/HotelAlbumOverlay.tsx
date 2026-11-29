import { useEffect, useMemo, useState } from 'react'
import { Overlay, T, useTranslation } from '../i18n/translateAdapter'
import { useHotelAlbum, type AlbumImg } from '../api/hotelDetail'
import { ErrorBanner, errorBanner } from './ErrorBanner'
import { ApiError } from '../api/client'
import styles from './HotelAlbumOverlay.module.css'

/**
 * 酒店相册弹层（契约 §4.2）。
 *
 * 结构：一级 tab（酒店上傳/用戶上傳，供应侧原文）→ 二级分类 chips（所有/外觀/房間…）→ 图片网格。
 * 相册接口在 open 时才请求（数百张图片 URL，首屏不拉）。
 */
export function HotelAlbumOverlay({ hotelId, open, onClose }: {
  hotelId: string
  open: boolean
  onClose: () => void
}) {
  const { normalizeDataText } = useTranslation()
  const album = useHotelAlbum(hotelId, open)
  const [groupIndex, setGroupIndex] = useState(0)
  const [tabIndex, setTabIndex] = useState(0)

  // 弹层每次打开重置到第一组第一类
  useEffect(() => {
    if (open) { setGroupIndex(0); setTabIndex(0) }
  }, [open])

  const groups = album.data?.hotelAlbumList ?? []
  const group = groups[groupIndex]
  const tabs = group?.imgTabList ?? []
  const tab = tabs[Math.min(tabIndex, Math.max(0, tabs.length - 1))]

  // 展平所选分类的图片，过滤供应侧标记的重复图
  const images = useMemo<AlbumImg[]>(() => {
    const list: AlbumImg[] = []
    for (const sub of tab?.subImgUrlList ?? []) {
      for (const img of sub.imgUrlList ?? []) {
        if (img.link && !img.isRepeat) list.push(img)
      }
    }
    return list
  }, [tab])

  // 打开时锁页面滚动，弹层内自行滚动
  useEffect(() => {
    if (!open) return
    const prev = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    return () => { document.body.style.overflow = prev }
  }, [open])

  if (!open) return null

  return (
    <Overlay>
      <div className={styles.mask} role="dialog" aria-modal="true" aria-label="hotel album">
        <header className={styles.head}>
          <T id="HOTEL_DETAIL_ALBUM_TITLE" className={styles.title} />
          <button type="button" className={styles.close} aria-label="close" onClick={onClose}>×</button>
        </header>

        {album.isPending && <div className="skeleton-block" />}
        {album.error && <ErrorBanner value={errorBanner(album.error as ApiError)} />}

        {groups.length > 0 && (
          <>
            <div className={styles.groupTabs} role="tablist">
              {groups.map((g, i) => (
                <button
                  key={g.categoryType ?? i}
                  type="button"
                  role="tab"
                  aria-selected={i === groupIndex}
                  className={i === groupIndex ? `${styles.groupTab} ${styles.groupTabActive}` : styles.groupTab}
                  onClick={() => { setGroupIndex(i); setTabIndex(0) }}
                >
                  <span translate="no" data-notranslate>{normalizeDataText(g.categoryName ?? '')}</span>
                  <span className={styles.groupTotal}>{g.total}</span>
                </button>
              ))}
            </div>

            {tabs.length > 1 && (
              <div className={styles.catChips}>
                {tabs.map((t, i) => (
                  <button
                    key={t.categoryId ?? i}
                    type="button"
                    className={i === tabIndex ? `${styles.chip} ${styles.chipActive}` : styles.chip}
                    aria-pressed={i === tabIndex}
                    onClick={() => setTabIndex(i)}
                  >
                    <span translate="no" data-notranslate>{normalizeDataText(t.categoryName ?? '')}</span>
                    <span className={styles.chipCount}>{t.total}</span>
                  </button>
                ))}
              </div>
            )}

            {images.length === 0 ? (
              <T id="HOTEL_DETAIL_ALBUM_EMPTY" className={styles.empty} />
            ) : (
              <div className={styles.grid}>
                {images.map((img) => (
                  <figure className={styles.cell} key={img.pictureId ?? img.link}>
                    <img
                      className={styles.img}
                      src={img.link}
                      alt={img.imgTitle || ''}
                      loading="lazy"
                      onError={(event) => { event.currentTarget.style.display = 'none' }}
                    />
                    {img.imgTitle && (
                      <figcaption className={styles.imgTitle} translate="no" data-notranslate>
                        {normalizeDataText(img.imgTitle)}
                      </figcaption>
                    )}
                  </figure>
                ))}
              </div>
            )}
          </>
        )}
      </div>
    </Overlay>
  )
}
