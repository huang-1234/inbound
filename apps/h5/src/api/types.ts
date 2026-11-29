import type {
  AmountItemTypeCode, CancelReasonCode, DescriptionCode, DocTypeCode, FxModeCode,
  OrderStatusCode, PenaltyTypeCode, RefundEtaCode, RefundStatusCode, ServiceHoursCode,
  TimelineEventCode,
} from '../i18n/codeMap'

export interface Money {
  amount: number
  currency: string
}

export interface DisplayMoney extends Money {
  fxRateId?: string
  rate?: number
  lockedAt?: number
}

export interface Envelope<T> {
  code: string
  requestId?: string
  data?: T
  params?: Record<string, unknown>
  serverTime?: number
}

export interface HotelInfo {
  hotelId: string
  nameOriginal: string
  addressOriginal?: string
  nameEn?: string
  timezone?: string
  phoneIntl?: string
  acceptsForeignGuest?: boolean
  allowedDocTypes?: DocTypeCode[]
}

export interface CancelRule {
  penaltyType: PenaltyTypeCode
  beforeHours?: number
  fee: Money
}

export interface CancelPolicy {
  policyId?: string
  version: number
  rules: CancelRule[]
  freeCancelDeadlineAt: number
  deadlineRuleCode?: string
  termsVersion?: string
}

export interface TermsRef {
  scene: string
  version: string
  recommendedLang?: string
}

export interface AmountItem extends Money {
  itemType: AmountItemTypeCode
  descriptionCode?: DescriptionCode
}

export interface QuoteData {
  quoteId: string
  quoteExpireAt: number
  hotel: HotelInfo
  amounts: {
    total: Money
    display: DisplayMoney
    items: AmountItem[]
  }
  cancelPolicy: CancelPolicy
  terms: TermsRef
  holdToken?: string
  holdExpireAt?: number
}

export interface QuoteRequest {
  hotelId: string
  roomTypeId: string
  checkInAt: number
  checkOutAt: number
  guestCount: number
  displayCurrency: string
}

export interface GuestInput {
  givenName: string
  surname: string
  docType: DocTypeCode
  docNo: string
  nationality: string
  issuingCountry: string
  docExpireAt: number
  isPrimary: boolean
}

export interface ContactInput {
  email: string
  phoneIntl: string
}

export interface TermsAcceptance {
  version: string
  lang: string
}

// 详情快照用 acceptedLang；下单请求用 lang。两者字段名不同，来自契约 §5.2 / §5.3。
export interface TermsSnapshot {
  version: string
  acceptedLang: string
}

export interface CreateOrderRequest {
  quoteId: string
  displayCurrency: string
  guests: GuestInput[]
  contact: ContactInput
  termsAccepted: TermsAcceptance
}

export interface CreateOrderData {
  orderId: string
  orderNo: string
  orderStatus: OrderStatusCode
  payParams?: { channelCode: string; token: string }
  total: Money
  display: DisplayMoney
  createdAt: number
}

export interface TimelineEvent {
  eventCode: TimelineEventCode
  at: number
  params?: Record<string, string | number>
}

export interface GuestView {
  givenName: string
  surname: string
  docType: DocTypeCode
  docNoMask: string
  nationality: string
}

export interface OrderDetail {
  orderId: string
  orderNo: string
  orderStatus: OrderStatusCode
  updatedAt: number
  version: number
  hotel: HotelInfo
  stay: {
    checkInAt: number
    checkOutAt: number
    hotelTimezone: string
    displayTimezone?: string
  }
  guests: GuestView[]
  amounts: {
    total: Money
    display: DisplayMoney
    items: AmountItem[]
  }
  cancelPolicy: CancelPolicy
  timeline: TimelineEvent[]
  refund: RefundDetail | null
  refundUnavailable?: boolean
  serviceLanguage?: { languages: string[]; hoursCode: ServiceHoursCode }
  termsSnapshot: TermsSnapshot
}

export interface CancelPreview {
  orderId: string
  calculatedAt: number
  freeCancelDeadlineAt: number
  isFreeCancel: boolean
  penalty: Money & { penaltyType: PenaltyTypeCode }
  refundCny: Money
  refundDisplay: DisplayMoney
  fxMode: FxModeCode
  refundEtaWorkdays: RefundEtaCode
  termsVersion: string
  policyVersion: number
}

export interface CancelRequest {
  cancelReasonCode: CancelReasonCode
  expectedPenalty: Money
  termsAccepted: TermsAcceptance
}

export interface CancelResult {
  orderId: string
  orderStatus: OrderStatusCode
  refundId: string
  refundNo: string
  refundStatus: RefundStatusCode
  penalty: Money
  refundCny: Money
  refundDisplay: DisplayMoney
  fxMode: FxModeCode
  refundEtaWorkdays: RefundEtaCode
  requestedAt: number
}

export interface RefundDetail {
  refundId: string
  refundNo: string
  orderId: string
  refundStatus: RefundStatusCode
  refundCny: Money
  refundDisplay: DisplayMoney
  fxMode: FxModeCode
  refundEtaWorkdays: RefundEtaCode
  events: TimelineEvent[]
}

export interface TermsSection {
  sectionCode: string
  content: string
}

export interface TermsDetail {
  scene: string
  lang: string
  version: string
  effectiveAt: number
  approvedBy: string
  sections: TermsSection[]
}

export interface HotelSummary {
  hotelId: string
  nameOriginal: string
  nameEn?: string
  addressOriginal: string
  phoneIntl?: string
  timezone: string
  acceptsForeignGuest: boolean
  allowedDocTypes: string[]
  nightly: Money
  taxPerNight: Money
  total: Money
  defaultRoomTypeId: string
  // 列表卡片展示位：服务端为 null 时前端不渲染对应区块，禁止用占位假数据填充。
  positionDesc?: string | null
  star?: number | null
  score?: number | null
  scoreLabel?: string | null
  reviewCount?: number | null
  imageUrl?: string | null
  deleteTotal?: Money | null
  cityCode?: string | null
  cityName?: string | null
  cityNameEn?: string | null
  zoneCode?: string | null
  zoneName?: string | null
}

// 筛选项由服务端下发：文案与阈值同源，前端只回传 optionCode，不自造价格/评分区间。
export interface HotelFilterOption {
  optionCode: string
  optionName: string
  optionNameEn?: string | null
  /** facet 计数：选中其他维度后，本项还能命中多少家 */
  count: number
  selected: boolean
}

export interface HotelFilterGroup {
  groupCode: 'ZONE' | 'STAR' | 'PRICE' | 'SCORE' | string
  groupName: string
  groupNameEn?: string | null
  filterType: 'ENUM' | 'RANGE' | string
  multiSelect: boolean
  options: HotelFilterOption[]
}

export interface HotelList {
  currency: string
  nights: number
  items: HotelSummary[]
  totalCount?: number
  filters?: HotelFilterGroup[]
  appliedFilters?: {
    zone: string[]
    star: number[]
    price: string | null
    score: string | null
    keyword: string | null
    sort: string
  }
  serverTime: number
}
