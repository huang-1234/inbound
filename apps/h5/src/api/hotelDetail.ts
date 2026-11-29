import { useQuery } from '@tanstack/react-query'
import { request } from './client'

/**
 * 酒店详情页两个接口的类型与 hooks（契约「酒店详情页」§4）。
 *
 * 透传口径：详情数据是供应侧展示内容，结构高度嵌套、字段随供应侧迭代。
 * 这里只声明 UI 消费的契约字段（全部可选），未声明的字段运行时仍存在但不进类型；
 * 任何区块都可能为 null（供应侧缺失），前端据此局部降级，禁止补假数据。
 */

export interface TopImageItem {
  imgUrl?: string
  pictureId?: number | string
  group?: number
  urlType?: string
}

export interface HotelTopImage {
  total?: number
  imgUrlList?: TopImageItem[]
  /** 「查看全部286張相片」等供应侧原文文案（含数量），原样展示。 */
  hotelImageCountTitle?: string
}

export interface PolicyContentItem {
  title?: string
  description?: string
  tags?: string[]
  extentions?: { key?: string; value?: string }[]
}

export interface HotelPolicyBlock {
  title?: string
  icon?: string
  iconNew?: string
  content?: PolicyContentItem[]
  supportItems?: { url?: string }[]
}

export interface HotelPolicyInfo {
  /** 推荐展示顺序，如 ["checkInAndOut","guestLimit",...]；缺失时按对象自身键序兜底。 */
  recommendKeys?: string[]
  checkInAndOut?: HotelPolicyBlock
  guestLimit?: HotelPolicyBlock
  childPolicy?: HotelPolicyBlock
  cribAndExtraBed?: HotelPolicyBlock
  breakfast?: HotelPolicyBlock
  deposit?: HotelPolicyBlock
  pet?: HotelPolicyBlock
  serviceAnimal?: HotelPolicyBlock
  ageLimit?: HotelPolicyBlock
  credit?: HotelPolicyBlock
}

export interface HotelDescriptionInfo {
  sectionList?: { title?: string; desc?: string; dataType?: string }[]
  description?: string
  videoUrl?: string
  image?: string
  /** 供应侧标签，如「開業年份：2026」「客房數量：126」。 */
  lables?: string[]
  needTranslate?: boolean
}

export interface AlbumImg {
  pictureId?: string | number
  imgTitle?: string
  link?: string
  bigImgWaterLink?: string
  imgIndex?: number
  isRepeat?: boolean
}

/** 相册分类 tab（如 所有/外觀/房間/餐飲…）。album 接口：tab.subImgUrlList 是分组，组内 imgUrlList 才是图。 */
export interface AlbumImgTab {
  categoryName?: string
  total?: number
  categoryId?: number
  subImgUrlList?: { total?: number; typeName?: string; imgUrlList?: AlbumImg[] }[]
}

/** 详情接口 imagePop 的分类 tab：嵌套顺序与 album 相反——tab.imgUrlList 是分组，组内 subImgUrlList 才是图。 */
export interface DetailImgTab {
  categoryName?: string
  total?: number
  categoryId?: number
  imgUrlList?: { isShowMoreImg?: boolean; total?: number; typeName?: string; subImgUrlList?: AlbumImg[] }[]
}

export interface HotelImagePop {
  hotelProvide?: { categoryName?: string; total?: number; imgTabs?: DetailImgTab[] }
  userProvide?: { categoryName?: string; total?: number; imgTabs?: DetailImgTab[] }
}

export interface PlaceInfo {
  name?: string
  distanceDesc?: string
  tagNames?: string[]
  icon?: string
  lat?: number
  lng?: number
  arrivalType?: string
}

export interface PlaceGroup {
  mainType?: number
  id?: number
  name?: string
  places?: PlaceInfo[]
}

export interface LowCarbonInfo {
  lowCarbonHotel?: number
  reducedCarbonEmission?: number
  isSustainableTravel?: boolean
  descLists?: unknown[] | null
}

export interface HotelDetailData {
  hotelPolicyInfo: HotelPolicyInfo | null
  hotelDescriptionInfo: HotelDescriptionInfo | null
  hotelImagePop: HotelImagePop | null
  hotelTopImage: HotelTopImage | null
  placeInfoList: PlaceGroup[] | null
  lowCarbonInfo: LowCarbonInfo | null
  dsaInfo: Record<string, unknown> | null
  grayHitVersion: string | null
}

export interface HotelAlbumGroup {
  categoryName?: string
  total?: number
  categoryType?: number
  imgTabList?: AlbumImgTab[]
}

export interface HotelAlbumData {
  hotelAlbumList?: HotelAlbumGroup[]
}

// 详情/相册都是展示类字典数据：10 分钟内复用缓存，回退浏览不重复请求。
export function hotelDetailQuery(hotelId: string) {
  return {
    queryKey: ['hotel-detail', hotelId] as const,
    queryFn: async () => (await request<HotelDetailData>(`/hotels/${encodeURIComponent(hotelId)}/detail`)).data,
    staleTime: 10 * 60_000,
    enabled: hotelId !== '',
  }
}

export function useHotelDetail(hotelId: string) {
  return useQuery(hotelDetailQuery(hotelId))
}

export function hotelAlbumQuery(hotelId: string) {
  return {
    queryKey: ['hotel-album', hotelId] as const,
    queryFn: async () => (await request<HotelAlbumData>(`/hotels/${encodeURIComponent(hotelId)}/album`)).data,
    staleTime: 10 * 60_000,
  }
}

/** 相册较大（数百张图 URL），只在弹层打开时才请求。 */
export function useHotelAlbum(hotelId: string, open: boolean) {
  return useQuery({ ...hotelAlbumQuery(hotelId), enabled: open && hotelId !== '' })
}
