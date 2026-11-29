import { useMemo, useRef, useState } from 'react'
import { T, useTranslation } from '../i18n/translateAdapter'
import { usePageQuery } from '../pageQuery'
import { useDisplay } from '../api/display'
import { useHotels } from '../api/hotels'
import { useHotelDetail } from '../api/hotelDetail'
import { ApiError } from '../api/client'
import { shortDate } from '../lib/date'
import { groupDigits } from '../lib/format'
import { formatMoney } from '../components/AmountLine'
import { Button } from '../ui/Button/Button'
import { ErrorBanner, errorBanner } from '../components/ErrorBanner'
import { HotelAlbumOverlay } from '../components/HotelAlbumOverlay'
import type { HotelPolicyInfo, HotelPolicyBlock, PlaceGroup, AlbumImg } from '../api/hotelDetail'
import styles from './HotelDetailPage.module.css'

const DAY = 86_400_000

/** 头图轮播单张：加载失败隐藏图并露出灰底占位，不伪造图。 */
function GalleryImg({ src }: { src?: string }) {
  if (!src) return <div className={styles.galleryItem} />
  return (
    <img
      className={styles.galleryItem}
      src={src}
      alt=""
      loading="lazy"
      onError={(event) => { event.currentTarget.style.visibility = 'hidden' }}
    />
  )
}

/** 政策块按供应侧 recommendKeys 顺序渲染；缺 recommendKeys 时按对象自身键序兜底。 */
function orderedPolicyBlocks(policy: HotelPolicyInfo): { key: string; block: HotelPolicyBlock }[] {
  const keys = policy.recommendKeys?.length
    ? policy.recommendKeys
    : Object.keys(policy).filter((key) => key !== 'recommendKeys')
  const result: { key: string; block: HotelPolicyBlock }[] = []
  for (const key of keys) {
    const block = policy[key as keyof HotelPolicyInfo]
    if (block && typeof block === 'object' && 'content' in (block as object)) {
      result.push({ key, block: block as HotelPolicyBlock })
    }
  }
  return result
}

export function HotelDetailPage() {
  const { query, navigateWithQuery } = usePageQuery()
  const { tz, lang } = useDisplay()
  // 后端下发透传文本（供应侧繁体原文）的展示层归一：zh 繁转简、en 短语词典、未命中保持原文
  const { normalizeDataText } = useTranslation()

  const hotelId = (query.hotelId ?? '').trim()
  const checkInAt = Number(query.checkInAt) || Date.now() + DAY
  const checkOutAt = Number(query.checkOutAt) || checkInAt + DAY
  const guestCount = Math.max(1, Number(query.guestCount) || 1)

  // 酒店基础信息（名称/评分/星级/地址/价格）在列表接口的 HotelSummary 里；
  // 从列表跳转时 queryKey 相同直接命中缓存，直达 URL 时才会请求一次列表。
  const summaryList = useHotels(checkInAt, checkOutAt, {})
  const summary = useMemo(
    () => summaryList.items.find((item) => item.hotelId === hotelId),
    [summaryList.items, hotelId],
  )

  const detail = useHotelDetail(hotelId)
  const [albumOpen, setAlbumOpen] = useState(false)
  const [descExpanded, setDescExpanded] = useState(false)
  const [nearbyExpanded, setNearbyExpanded] = useState(false)
  const [galleryIndex, setGalleryIndex] = useState(0)
  const trackRef = useRef<HTMLDivElement | null>(null)

  const data = detail.data
  const topImage = data?.hotelTopImage
  const gallery = (topImage?.imgUrlList ?? []).filter((item) => item.imgUrl)
  const description = data?.hotelDescriptionInfo
  const imagePop = data?.hotelImagePop

  // 「房間」分类的图片做房间实拍：detail 接口的嵌套是 tab.imgUrlList（分组）→ 组内 subImgUrlList（图），
  // 与 album 接口（tab.subImgUrlList → imgUrlList）顺序相反，见契约 §4.1.3 / §4.2。
  const roomImages = useMemo<AlbumImg[]>(() => {
    const tabs = imagePop?.hotelProvide?.imgTabs ?? []
    const roomTab = tabs.find((tab) => (tab.categoryName ?? '').includes('房間')) ?? tabs[0]
    const list: AlbumImg[] = []
    for (const group of roomTab?.imgUrlList ?? []) {
      for (const img of group.subImgUrlList ?? []) {
        if (img.link && !img.isRepeat) list.push(img)
      }
    }
    return list.slice(0, 6)
  }, [imagePop])

  // 周边位置：默认只展开「交通」组前 3 条（设计稿口径），点开看全部分组
  // placeGroups 用 useMemo 保持引用稳定，避免下游 useMemo 依赖每帧变化
  const placeGroups = useMemo<PlaceGroup[]>(() => data?.placeInfoList ?? [], [data])
  const transitGroup = placeGroups.find((group) => group.mainType === 5) ?? placeGroups[0]
  const visibleGroups = useMemo<PlaceGroup[]>(() => {
    if (nearbyExpanded) return placeGroups
    if (!transitGroup) return []
    return [{ ...transitGroup, places: (transitGroup.places ?? []).slice(0, 3) }]
  }, [nearbyExpanded, placeGroups, transitGroup])

  const goCheckout = () => {
    navigateWithQuery('/checkout', {
      hotelId,
      roomTypeId: summary?.defaultRoomTypeId,
      checkInAt,
      checkOutAt,
      guestCount,
    })
  }

  const goBack = () => {
    // 有浏览历史时返回上一页（列表），直达 URL 时回落到列表页
    if (window.history.length > 1) window.history.back()
    else navigateWithQuery('/hotels', { checkInAt, checkOutAt, guestCount })
  }

  return (
    <main className={styles.page}>
      <header className={styles.topBar}>
        <button type="button" className={styles.back} aria-label="back" onClick={goBack}>←</button>
        <div className={styles.searchCard}>
          <span className={styles.searchName} translate="no" data-notranslate>
            {summary ? normalizeDataText(summary.nameOriginal) : <T id="HOTEL_DETAIL_TITLE" />}
          </span>
          <span className={styles.searchMeta}>
            {shortDate(checkInAt, tz, lang)}-{shortDate(checkOutAt, tz, lang)} · {guestCount}<T id="HOTEL_DETAIL_GUEST_UNIT" />
          </span>
        </div>
      </header>

      {detail.isPending && (
        <>
          <div className="skeleton-block" />
          <div className="skeleton-block" />
          <div className="skeleton-block" />
        </>
      )}

      {detail.error && (
        <>
          <ErrorBanner value={errorBanner(detail.error as ApiError)} />
          <Button type="button" variant="secondary" onClick={() => { void detail.refetch() }}>
            <T id="BTN_REFRESH" />
          </Button>
        </>
      )}

      {!detail.isPending && !detail.error && (
        <>
          {gallery.length > 0 && (
            <section className={styles.gallery} aria-label="hotel photos">
              <div
                className={styles.galleryTrack}
                ref={trackRef}
                onScroll={(event) => {
                  const el = event.currentTarget
                  setGalleryIndex(Math.round(el.scrollLeft / Math.max(1, el.clientWidth)))
                }}
              >
                {gallery.map((item) => <GalleryImg key={item.pictureId ?? item.imgUrl} src={item.imgUrl} />)}
              </div>
              <span className={styles.galleryCount} translate="no" data-notranslate>
                {Math.min(galleryIndex + 1, gallery.length)}/{gallery.length}
              </span>
              {topImage?.hotelImageCountTitle && (
                <button type="button" className={styles.galleryAll} onClick={() => setAlbumOpen(true)}>
                  <span translate="no" data-notranslate>{normalizeDataText(topImage.hotelImageCountTitle)}</span>
                </button>
              )}
            </section>
          )}

          <section className="card">
            {summary && (
              <>
                <div className={styles.nameRow}>
                  <h1 className={styles.name} translate="no" data-notranslate>{normalizeDataText(summary.nameOriginal)}</h1>
                  {summary.star != null && (
                    <span className={styles.stars} aria-label={`${summary.star} star`}>
                      {'★'.repeat(summary.star)}
                    </span>
                  )}
                </div>
                {summary.nameEn && (
                  <p className={styles.nameEn} translate="no" data-notranslate>{summary.nameEn}</p>
                )}
                {(summary.addressOriginal || summary.zoneName) && (
                  <p className={styles.address} translate="no" data-notranslate>
                    {summary.addressOriginal && normalizeDataText(summary.addressOriginal)}
                    {summary.addressOriginal && summary.zoneName ? '，' : ''}
                    {summary.zoneName && normalizeDataText(summary.zoneName)}
                  </p>
                )}
                {summary.score != null && (
                  <div className={styles.scoreRow}>
                    <span className={styles.score} translate="no" data-notranslate>
                      {summary.score}/10
                    </span>
                    {summary.scoreLabel && (
                      <span className={styles.scoreLabel} translate="no" data-notranslate>{normalizeDataText(summary.scoreLabel)}</span>
                    )}
                    {summary.reviewCount != null && (
                      <span className={styles.reviews}>
                        <T id="HOTEL_DETAIL_REVIEW_COUNT" params={{ count: groupDigits(summary.reviewCount) }} />
                      </span>
                    )}
                  </div>
                )}
              </>
            )}

            {(description?.lables?.length ?? 0) > 0 && (
              <div className={styles.labelChips}>
                {(description?.lables ?? []).map((label) => (
                  <span className={styles.labelChip} key={label} translate="no" data-notranslate>{normalizeDataText(label)}</span>
                ))}
              </div>
            )}

            {description?.description && (
              <div className={styles.descBlock}>
                <p
                  className={descExpanded ? styles.descText : `${styles.descText} ${styles.descClamped}`}
                  translate="no"
                  data-notranslate
                >
                  {normalizeDataText(description.description)}
                </p>
                <button type="button" className={styles.linkButton} onClick={() => setDescExpanded((prev) => !prev)}>
                  <T id={descExpanded ? 'HOTEL_DETAIL_DESC_LESS' : 'HOTEL_DETAIL_DESC_MORE'} />
                </button>
              </div>
            )}
          </section>

          {visibleGroups.length > 0 && (
            <section className="card">
              <T id="HOTEL_DETAIL_LOCATION" className="card-title" />
              {visibleGroups.map((group) => (
                <div className={styles.placeGroup} key={group.id ?? group.name}>
                  <div className={styles.placeGroupName} translate="no" data-notranslate>{normalizeDataText(group.name ?? '')}</div>
                  {(group.places ?? []).map((place, index) => (
                    <div className={styles.placeRow} key={`${place.name}-${index}`}>
                      <span className={styles.placeName} translate="no" data-notranslate>
                        {normalizeDataText(place.name ?? '')}
                        {(place.tagNames ?? []).length > 0 && (
                          <span className={styles.placeTag} translate="no" data-notranslate>
                            ：{(place.tagNames ?? []).map((tag) => normalizeDataText(tag)).join('、')}
                          </span>
                        )}
                      </span>
                      <span className={styles.placeDistance} translate="no" data-notranslate>
                        {normalizeDataText(place.distanceDesc ?? '')}
                      </span>
                    </div>
                  ))}
                </div>
              ))}
              {placeGroups.length > 1 && (
                <button type="button" className={styles.linkButton} onClick={() => setNearbyExpanded((prev) => !prev)}>
                  <T id={nearbyExpanded ? 'HOTEL_DETAIL_LOCATION_LESS' : 'HOTEL_DETAIL_LOCATION_MORE'} />
                </button>
              )}
            </section>
          )}

          {roomImages.length > 0 && (
            <section className="card">
              <T id="HOTEL_DETAIL_ROOMS_TITLE" className="card-title" />
              <div className={styles.roomStrip}>
                {roomImages.map((img) => (
                  <figure className={styles.roomCard} key={img.pictureId ?? img.link}>
                    <img
                      className={styles.roomImg}
                      src={img.link}
                      alt={img.imgTitle || ''}
                      loading="lazy"
                      onError={(event) => { event.currentTarget.style.visibility = 'hidden' }}
                    />
                    {img.imgTitle && (
                      <figcaption className={styles.roomTitle} translate="no" data-notranslate>
                        {normalizeDataText(img.imgTitle)}
                      </figcaption>
                    )}
                  </figure>
                ))}
              </div>
              {summary && (
                <Button type="button" block onClick={goCheckout}>
                  <T id="HOTEL_DETAIL_ROOMS_CTA" />
                </Button>
              )}
            </section>
          )}

          {data?.hotelPolicyInfo && (
            <section className="card">
              <T id="HOTEL_DETAIL_POLICY_TITLE" className="card-title" />
              {orderedPolicyBlocks(data.hotelPolicyInfo).map(({ key, block }) => (
                <details className={styles.policyBlock} key={key}>
                  <summary className={styles.policyTitle}>
                    <span translate="no" data-notranslate>{normalizeDataText(block.title || key)}</span>
                  </summary>
                  <div className={styles.policyContent}>
                    {(block.content ?? []).map((item, index) => (
                      <p className={styles.policyItem} key={index} translate="no" data-notranslate>
                        {item.title && <b>{normalizeDataText(item.title)}</b>}
                        {item.description && normalizeDataText(item.description)}
                        {(item.extentions ?? []).map((ext) => (
                          <span className={styles.policyExt} key={ext.key ?? ext.value}>
                            {normalizeDataText(ext.value ?? '')}
                          </span>
                        ))}
                      </p>
                    ))}
                  </div>
                </details>
              ))}
            </section>
          )}

          {data?.lowCarbonInfo?.lowCarbonHotel === 1 && (
            <section className="notice-banner">
              <T id="HOTEL_DETAIL_LOW_CARBON" params={{
                carbon: data.lowCarbonInfo.reducedCarbonEmission ?? 0,
              }} />
            </section>
          )}

          {/* 透传灰度版本仅用于联调排障，正式 UI 不展示；dsaInfo 为 {} 时无内容可渲染 */}
          {summary && (
            <div className={styles.stickyBarSpacer} />
          )}
        </>
      )}

      {summary && !detail.isPending && (
        <div className={`sticky-action ${styles.stickyAction}`}>
          <div className={styles.priceCol}>
            <span className={styles.price}>{formatMoney(summary.nightly)}</span>
            <T id="HOTEL_DETAIL_PRICE_GUARANTEE" className={styles.priceHint} />
          </div>
          <Button type="button" className={styles.cta} onClick={goCheckout}>
            <T id="BTN_SELECT_ROOM" />
          </Button>
        </div>
      )}

      <HotelAlbumOverlay
        hotelId={hotelId}
        open={albumOpen}
        onClose={() => setAlbumOpen(false)}
      />
    </main>
  )
}
