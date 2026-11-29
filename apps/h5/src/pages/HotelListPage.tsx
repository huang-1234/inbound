import { useEffect, useMemo, useRef, useState } from 'react'
import { T, useTranslation } from '../i18n/translateAdapter'
import { usePageQuery } from '../pageQuery'
import { useDisplay } from '../api/display'
import { useHotels, type HotelListFilters } from '../api/hotels'
import { ApiError } from '../api/client'
import type { HotelFilterGroup } from '../api/types'
import { codeKey, docTypeKeys } from '../i18n/codeMap'
import { parts } from '../lib/date'
import { groupDigits } from '../lib/format'
import { AmountLine } from '../components/AmountLine'
import { Button } from '../ui/Button/Button'
import { ErrorBanner, errorBanner } from '../components/ErrorBanner'
import styles from './HotelListPage.module.css'

const DAY = 86_400_000

type SortKey = 'recommended' | 'priceAsc' | 'priceDesc'

const SORTS: { key: SortKey; labelKey: 'SORT_RECOMMENDED' | 'SORT_PRICE_ASC' | 'SORT_PRICE_DESC' }[] = [
  { key: 'recommended', labelKey: 'SORT_RECOMMENDED' },
  { key: 'priceAsc', labelKey: 'SORT_PRICE_ASC' },
  { key: 'priceDesc', labelKey: 'SORT_PRICE_DESC' },
]

function toggleValue<T>(list: T[], value: T): T[] {
  return list.includes(value) ? list.filter((item) => item !== value) : [...list, value]
}

export function HotelListPage() {
  const { query, navigateWithQuery } = usePageQuery()
  const { tz, lang } = useDisplay()
  // 透传文本（供应侧繁体原文）展示层归一：zh 繁转简、en 短语词典
  const { normalizeDataText } = useTranslation()

  const [sort, setSort] = useState<SortKey>('recommended')
  const [zones, setZones] = useState<string[]>([])
  const [stars, setStars] = useState<number[]>([])
  const [price, setPrice] = useState<string | null>(null)
  const [score, setScore] = useState<string | null>(null)
  // 关键字做 300ms 防抖：避免每敲一个字符就打一次列表接口
  const [keywordInput, setKeywordInput] = useState('')
  const [keyword, setKeyword] = useState<string | null>(null)
  useEffect(() => {
    const timer = setTimeout(() => setKeyword(keywordInput.trim() || null), 300)
    return () => clearTimeout(timer)
  }, [keywordInput])

  const checkInAt = Number(query.checkInAt) || Date.now() + DAY
  const checkOutAt = Number(query.checkOutAt) || checkInAt + DAY
  const guestCount = Math.max(1, Number(query.guestCount) || 1)

  const filters = useMemo<HotelListFilters>(
    () => ({ zone: zones, star: stars, price, score, keyword, sort }),
    [zones, stars, price, score, keyword, sort],
  )

  const list = useHotels(checkInAt, checkOutAt, filters)
  const nights = list.nights ?? Math.max(1, Math.round((checkOutAt - checkInAt) / DAY))
  const checkIn = parts(checkInAt, tz).date
  const checkOut = parts(checkOutAt, tz).date
  // 排序、筛选、计数都由服务端完成，前端只负责渲染，不再本地 sort
  const hotels = list.items
  const groups = list.filters
  const totalCount = list.totalCount

  const summary = { checkIn, checkOut, nights, guests: guestCount }
  const hasFilter = zones.length > 0 || stars.length > 0 || price !== null || score !== null || keyword !== null

  // 触底加载：哨兵进入视口即拉下一页；hasMore / isFetchingNextPage 由 react-query 给，
  // 不自己维护分页游标，避免和 queryKey 里的筛选条件打架。
  // 解构出这三个字段做依赖：useHotels 每次渲染都返回新对象，直接依赖 list 会让 effect 每帧重跑。
  const { hasMore, isFetchingNextPage, fetchNextPage } = list
  const sentinelRef = useRef<HTMLDivElement | null>(null)
  useEffect(() => {
    const node = sentinelRef.current
    if (!node || !hasMore) return
    const observer = new IntersectionObserver((entries) => {
      if (entries.some((entry) => entry.isIntersecting) && !isFetchingNextPage) {
        void fetchNextPage()
      }
    }, { rootMargin: '200px' })
    observer.observe(node)
    return () => observer.disconnect()
  }, [hasMore, isFetchingNextPage, fetchNextPage])

  const clearFilters = () => {
    setZones([])
    setStars([])
    setPrice(null)
    setScore(null)
    setKeywordInput('')
    setKeyword(null)
  }

  const toggleOption = (group: HotelFilterGroup, optionCode: string) => {
    if (group.groupCode === 'ZONE') {
      setZones((prev) => (group.multiSelect ? toggleValue(prev, optionCode) : [optionCode]))
      return
    }
    if (group.groupCode === 'STAR') {
      const star = Number(optionCode)
      setStars((prev) => (group.multiSelect ? toggleValue(prev, star) : [star]))
      return
    }
    if (group.groupCode === 'PRICE') {
      setPrice((prev) => (prev === optionCode ? null : optionCode))
      return
    }
    if (group.groupCode === 'SCORE') {
      setScore((prev) => (prev === optionCode ? null : optionCode))
    }
  }

  const isOptionActive = (group: HotelFilterGroup, optionCode: string): boolean => {
    if (group.groupCode === 'ZONE') return zones.includes(optionCode)
    if (group.groupCode === 'STAR') return stars.includes(Number(optionCode))
    if (group.groupCode === 'PRICE') return price === optionCode
    if (group.groupCode === 'SCORE') return score === optionCode
    return false
  }

  /** 筛选项文案由服务端下发中英两版；英文场景没有英文名时回落中文，绝不显示空文案。 */
  const optionLabel = (optionName: string, optionNameEn?: string | null) =>
    (lang.toLowerCase().startsWith('en') ? (optionNameEn || optionName) : optionName)

  return (
    <main className={styles.page}>
      <header className={styles.header}>
        <T id="HOTEL_LIST_TITLE" className={styles.title} />
        <div className={styles.searchCard}>
          <T id="HOTEL_LIST_SUMMARY" params={summary} className={styles.searchText} />
        </div>
      </header>

      <div className={styles.filters}>
        <T id="HOTEL_LIST_SORT" className={styles.filterLabel} />
        {SORTS.map((item) => (
          <Button
            key={item.key}
            type="button"
            size="sm"
            className={item.key === sort ? `${styles.chip} ${styles.chipActive}` : styles.chip}
            aria-pressed={item.key === sort}
            onClick={() => setSort(item.key)}
          >
            <T id={item.labelKey} />
          </Button>
        ))}
      </div>

      {groups.length > 0 && (
        <section className={styles.filterPanel} aria-label="筛选">
          <div className={styles.filterPanelHead}>
            <T id="HOTEL_FILTER_TITLE" className={styles.filterPanelTitle} />
            <input
              className={styles.keywordInput}
              type="search"
              value={keywordInput}
              maxLength={64}
              placeholder="搜索酒店名或商圈"
              aria-label="搜索酒店名或商圈"
              onChange={(event) => setKeywordInput(event.target.value)}
            />
            {hasFilter && (
              <Button type="button" size="sm" className={styles.clearButton} onClick={clearFilters}>
                <T id="HOTEL_FILTER_CLEAR" />
              </Button>
            )}
          </div>

          {groups.map((group) => (
            <div className={styles.filterGroup} key={group.groupCode}>
              <div className={styles.filterGroupHead}>
                <span className={styles.filterGroupName} translate="no" data-notranslate>
                  {optionLabel(group.groupName, group.groupNameEn)}
                </span>
                {group.multiSelect && <T id="HOTEL_FILTER_MULTI" className={styles.filterGroupHint} />}
              </div>
              <div className={styles.filterOptions}>
                {group.options.map((option) => {
                  const active = isOptionActive(group, option.optionCode)
                  const exhausted = option.count === 0 && !active
                  return (
                    <Button
                      key={option.optionCode}
                      type="button"
                      size="sm"
                      className={active ? `${styles.optionChip} ${styles.optionChipActive}` : styles.optionChip}
                      aria-pressed={active}
                      disabled={exhausted}
                      onClick={() => toggleOption(group, option.optionCode)}
                    >
                      <span translate="no" data-notranslate>
                        {optionLabel(option.optionName, option.optionNameEn)}
                      </span>
                      <span className={styles.optionCount} translate="no" data-notranslate>
                        {option.count}
                      </span>
                    </Button>
                  )
                })}
              </div>
            </div>
          ))}
        </section>
      )}

      {list.isPending && (
        <>
          <div className="skeleton-block" />
          <div className="skeleton-block" />
          <div className="skeleton-block" />
        </>
      )}

      {list.error && (
        <>
          <ErrorBanner value={errorBanner(list.error as ApiError)} />
          <Button type="button" className="secondary" onClick={() => { void list.refetch() }}>
            <T id="BTN_REFRESH" />
          </Button>
        </>
      )}

      {!list.isPending && !list.error && (
        <>
          <T id="HOTEL_LIST_COUNT" params={{ count: totalCount }} className={styles.count} />
          {hotels.length === 0 ? (
            <p className={styles.empty}>
              <T id={hasFilter ? 'HOTEL_FILTER_RESULT_EMPTY' : 'HOTEL_LIST_EMPTY'} />
            </p>
          ) : (
            <section className={styles.list}>
              {hotels.map((hotel) => (
                <article className={styles.card} key={hotel.hotelId}>
                  <div className={styles.cardMain}>
                    <div className={styles.thumb} aria-hidden="true" data-tone={hotel.hotelId.slice(-1)}>
                      {hotel.imageUrl
                        ? <img className={styles.thumbImg} src={hotel.imageUrl} alt="" loading="lazy" />
                        : <span className={styles.thumbFallback}>{hotel.nameOriginal.slice(0, 1)}</span>}
                    </div>
                    <div className={styles.info}>
                      <h2 className={styles.name} translate="no" data-notranslate>{normalizeDataText(hotel.nameOriginal)}</h2>
                      {hotel.nameEn && (
                        <span className={styles.nameEn} translate="no" data-notranslate>{hotel.nameEn}</span>
                      )}
                      {(hotel.score != null || hotel.star != null) && (
                        <div className={styles.metaRow}>
                          {hotel.score != null && (
                            <span className={styles.score} translate="no" data-notranslate>
                              <T id="HOTEL_SCORE" params={{ score: hotel.score }} />
                            </span>
                          )}
                          {hotel.scoreLabel && (
                            <span className={styles.scoreLabel} translate="no" data-notranslate>{normalizeDataText(hotel.scoreLabel)}</span>
                          )}
                          {hotel.reviewCount != null && (
                            <span className={styles.reviews} translate="no" data-notranslate>
                              <T id="HOTEL_REVIEWS" params={{ count: groupDigits(hotel.reviewCount) }} />
                            </span>
                          )}
                          {hotel.star != null && (
                            <span className={styles.star} translate="no" data-notranslate>
                              <T id="HOTEL_STAR" params={{ star: hotel.star }} />
                            </span>
                          )}
                        </div>
                      )}
                      <span className={styles.position} translate="no" data-notranslate>
                        {normalizeDataText(hotel.positionDesc ?? hotel.addressOriginal)}
                      </span>
                      <div className={styles.tags}>
                        {hotel.zoneName && (
                          <span className={styles.zoneTag} translate="no" data-notranslate>{hotel.zoneName}</span>
                        )}
                        {hotel.acceptsForeignGuest && (
                          <span className={styles.tag}><T id="HOTEL_TAG_FOREIGN_OK" /></span>
                        )}
                        {hotel.allowedDocTypes.slice(0, 2).map((docType) => (
                          <span className={styles.tag} key={docType}>
                            <T id={codeKey(docTypeKeys, docType, 'DOC_TYPE_UNKNOWN')} />
                          </span>
                        ))}
                      </div>
                    </div>
                  </div>

                  <div className={styles.priceBox}>
                    {hotel.deleteTotal && (
                      <AmountLine inline labelKey="LABEL_ORIGINAL_TOTAL" money={hotel.deleteTotal} />
                    )}
                    <AmountLine inline labelKey="LABEL_NIGHTLY_PRICE" money={hotel.nightly} />
                    <AmountLine inline labelKey="LABEL_TOTAL_INCL_TAX" money={hotel.total} />
                  </div>

                  <div className={styles.bookRow}>
                    <Button
                      type="button"
                      variant="secondary"
                      className={styles.book}
                      onClick={() => navigateWithQuery('/hotel-detail', {
                        hotelId: hotel.hotelId,
                        checkInAt,
                        checkOutAt,
                        guestCount,
                      })}
                    >
                      <T id="BTN_VIEW_DETAIL" />
                    </Button>
                    <Button
                      type="button"
                      className={styles.book}
                      onClick={() => navigateWithQuery('/checkout', {
                        hotelId: hotel.hotelId,
                        roomTypeId: hotel.defaultRoomTypeId,
                        checkInAt,
                        checkOutAt,
                        guestCount,
                      })}
                    >
                      <T id="BTN_BOOK_HOTEL" />
                    </Button>
                  </div>
                </article>
              ))}
              {/* 触底哨兵：进入视口即加载下一页；加载中与到底都给出明确反馈 */}
              <div ref={sentinelRef} className={styles.sentinel} aria-hidden="true" />
              {list.isFetchingNextPage && (
                <p className={styles.loadingMore}>
                  <T id="HOTEL_LIST_LOADING_MORE" />
                </p>
              )}
              {!list.hasMore && hotels.length > 0 && (
                <p className={styles.listEnd}>
                  <T id="HOTEL_LIST_END" />
                </p>
              )}
            </section>
          )}
        </>
      )}
    </main>
  )
}
