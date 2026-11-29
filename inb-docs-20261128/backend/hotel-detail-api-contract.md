# 酒店详情页 接口契约文档

> 版本：**v1.0**　日期：2026-11-29　状态：随代码落地持续修订
> 服务：inbound-trade-service（详情页两个只读接口）
> 数据来源：`20261127/interface-contract/hotel-detail/`（`getHotelDetail.json` / `getHotelAlbum.json`，携程/Trip.com 供应侧响应样例）
> 关联文档：`./inbound-hotel-booking-api-contract.md`（交易链路总契约，本页接口复用其通用约定）

---

## 1. 概述

酒店详情页由两个只读接口组成，均以 `hotelId` 为唯一定位，服务端按 `hotelId` 返回供应侧同步的展示数据：

| 接口 | 方法/路径 | 作用 |
|---|---|---|
| 酒店详情 | `GET /api/v1/hotels/{hotelId}/detail` | 详情页主接口：政策、描述、相册入口、顶部图、周边 POI、低碳、DSA 等 |
| 酒店相册 | `GET /api/v1/hotels/{hotelId}/album` | 相册页接口：酒店上传 / 用户上传两类相册的完整图片分类 |

两者共用交易链路总契约的**通用约定**（§2 传输/公共请求头/统一响应包/通用数据类型/HTTP 状态码/字段三态/大小上限），此处不重复，仅补充详情页特有的口径。

---

## 2. 核心设计口径

1. **供应侧内容透传**：详情页数据是携程/Trip.com 供应侧的展示内容，结构高度嵌套、字段随供应侧迭代变化。
   服务端**不做业务裁决**（不判库存、不锁房、不算价），只负责按 `hotelId` 原样下发，**不补默认值、不简繁转换、不伪造缺失字段**。
2. **字段三态遵循总契约 §2.6**：供应侧缺失的块在响应中为 `null`（或空对象 `{}` / 空数组 `[]`），前端据此**局部降级**（隐藏该区块），
   禁止补 0、补假文案或占位图以外的伪造数据。
3. **文本语言**：政策、描述、图片标题等文本保留供应侧原文（当前样例为繁体中文），服务端不做翻译与简繁转换；
   前端翻译由本地 SDK 处理（与总契约 §1 一致）。
4. **只读**：两接口不写库、不锁房、不产生副作用。

---

## 3. 通用约定（引用）

见 `inbound-hotel-booking-api-contract.md` §2，要点摘录：

- 统一响应包：`{ "code", "requestId", "data", "params" }`，失败无 `message`，前端按 `code` 查本地模板。
- 公共请求头：`Authorization`（Bearer，`u_<数字用户ID>`）、`X-Display-Lang`、`X-Display-Tz`、`X-Client-Version` 必填。
- 时间：epoch millis（UTC），字段名后缀 `At`。
- 金额：最小货币单位整数，本服务单币种 `CNY`（分）。详情页政策中的早餐费用等为供应侧展示文案（如 `CNY24.00（約 HK$28.23）／人`），**原样透传字符串**，不解析、不换算。

---

## 4. 接口明细

### 4.1 酒店详情

`GET /api/v1/hotels/{hotelId}/detail`

| 项 | 值 |
|---|---|
| 路径参数 | `hotelId`：酒店 ID（字符串，非数字主键，禁止当主键运算），必填 |
| 鉴权 | `Authorization` Bearer（用户态） |
| 错误 | `UNAUTHORIZED`；`INVALID_PARAM`（`hotelId` 空白）；`HOTEL_NOT_FOUND`（无该酒店详情数据） |

**响应 200** —— `data` 含 8 个区块，结构如下：

```json
{
  "code": "OK",
  "requestId": "req_4f05...",
  "data": {
    "hotelPolicyInfo":   { "...": "政策信息，12 个子块，见 §4.1.1" },
    "hotelDescriptionInfo": { "...": "酒店描述，见 §4.1.2" },
    "hotelImagePop":     { "...": "图片弹层，见 §4.1.3" },
    "hotelTopImage":     { "...": "顶部图，见 §4.1.4" },
    "placeInfoList":     [ "...": "周边 POI 列表，见 §4.1.5" ],
    "lowCarbonInfo":     { "...": "低碳信息，见 §4.1.6" },
    "dsaInfo":           { "...": "DSA 合规信息，通常为 {}" },
    "grayHitVersion":    "TARGET"
  }
}
```

#### 4.1.1 `hotelPolicyInfo` 政策信息

12 个子块，每个子块形如 `{ title, icon, iconNew, content[] }`（或仅 `supportItems[]` / 标量），`content[]` 内元素含 `title` / `description` / `tags[]` / `extentions[]` / `tab`（表格）等可选字段：

| 子块 key | 含义 | 说明 |
|---|---|---|
| `checkInAndOut` | 入住及退房时间 | `content[]` 描述入住/退房/前台时间 |
| `guestLimit` | 可接待旅客 | 涉外政策描述 |
| `childPolicy` | 小童政策 | 含 `extentions[]`（可入住人数、新增小童按钮文案） |
| `cribAndExtraBed` | 婴儿床及加床 | 政策描述 |
| `breakfast` | 早餐 | 含 `tab`（身高/费用表格） |
| `deposit` | 按金政策 | — |
| `pet` | 宠物 | — |
| `serviceAnimal` | 服务型动物 | — |
| `ageLimit` | 年龄限制 | 入住登记年龄 |
| `credit` | 于酒店付款 | 含 `supportItems[]`（支付方式图标）与 `cashType` / `cashDesc` |
| `recommendKeys` | 推荐展示顺序 | 字符串数组，如 `["checkInAndOut","guestLimit","childPolicy","cribAndExtraBed"]` |
| `japanSpaHotelPolicyInfo` | 日本温泉酒店专用政策 | 含 `guestInfo.ageLimit`，非温泉酒店为 `{}` |

> **透传口径**：以上子块整体透传，服务端不解析 `content` 内的 `title`/`description` 语义，不校验字段完整性。

#### 4.1.2 `hotelDescriptionInfo` 酒店描述

| 字段 | 类型 | 说明 |
|---|---|---|
| `sectionList[]` | array | 分段描述，元素含 `title` / `desc` / `pictureList[]` / `dataType` / `securityKey` |
| `needTranslate` | boolean | 是否需要翻译 |
| `videoUrl` | string? | 酒店视频 URL |
| `image` | string? | 描述配图 |
| `description` | string? | 完整描述文案 |
| `lables[]` | string[] | 标签（如「開業年份：2026」「客房數量：126」） |
| `propertyHostInfo` | object | 业主信息，通常为 `{}` |

#### 4.1.3 `hotelImagePop` 图片弹层

| 字段 | 说明 |
|---|---|
| `hotelProvide` | 酒店上传相册：`categoryName` / `total` / `imgTabs[]`（分类 tab，含 `imgUrlList[].subImgUrlList[]` 图片明细） |
| `userProvide` | 用户上传相册：`categoryName` / `total` / `imgTabs[]`（含 `subUserAlbumCommentInfo[]` 用户点评图） |
| `hotelExtraInfo` | 扩展信息，通常为 `{}` |

> 图片明细字段（`subImgUrlList[]` 内元素）含 `pictureId` / `categoryId` / `baseRoomId` / `imgIndex` / `imgTitle` /
> `link` / `bigImgWaterLink` / `source` / `diffPositionUrls[]` / `videoUrl` / `videoImageUrl` / `code` / `categoryId` / `rank` 等，
> 均原样透传。`diffPositionUrls[]` 元素含 `position` / `picUrl` / `group`。

#### 4.1.4 `hotelTopImage` 顶部图

| 字段 | 类型 | 说明 |
|---|---|---|
| `total` | number | 顶部图总数 |
| `imgUrlList[]` | array | 图片列表，元素含 `imgUrl` / `group` / `pictureId` / `urlType` |
| `hotelImageCountTitle` | string | 「查看全部 N 张相片」文案（含数量，供应侧原文） |

#### 4.1.5 `placeInfoList` 周边 POI

数组，元素为 POI 分组：

| 字段 | 类型 | 说明 |
|---|---|---|
| `mainType` | number | 主类型（如 5 = 交通） |
| `id` | number | 分组 ID |
| `name` | string | 分组名（如「交通」） |
| `places[]` | array | 该分组下的 POI 列表 |

`places[]` 元素含 `name` / `distance` / `distanceDesc` / `tagNames[]` / `id` / `url` / `poiType` / `imageUrl` /
`lat` / `lng` / `arrivalType`（`WALK`/`DRIVE` 等）/ `sinkDistanceText` / `icon`，均原样透传。

#### 4.1.6 `lowCarbonInfo` 低碳信息

| 字段 | 类型 | 说明 |
|---|---|---|
| `lowCarbonHotel` | number | 是否低碳酒店（0/1） |
| `reducedCarbonEmission` | number | 减少碳排放量 |
| `isSustainableTravel` | boolean | 是否可持续旅行 |
| `descLists` | array? | 描述列表，可为 `null` |

---

### 4.2 酒店相册

`GET /api/v1/hotels/{hotelId}/album`

| 项 | 值 |
|---|---|
| 路径参数 | `hotelId`：酒店 ID，必填 |
| 鉴权 | `Authorization` Bearer |
| 错误 | `UNAUTHORIZED`；`INVALID_PARAM`（`hotelId` 空白）；`HOTEL_NOT_FOUND`（无该酒店相册数据） |

**响应 200** —— `data` 含单个字段 `hotelAlbumList`：

```json
{
  "code": "OK",
  "requestId": "req_4f05...",
  "data": {
    "hotelAlbumList": [
      {
        "categoryName": "酒店上傳",
        "total": 66,
        "categoryType": 1,
        "imgTabList": [ "...": "分类 tab 列表，见下" ]
      },
      {
        "categoryName": "用戶上傳",
        "total": 20,
        "categoryType": 2,
        "imgTabList": [ "...": "分类 tab 列表，见下" ]
      }
    ]
  }
}
```

| 字段 | 类型 | 说明 |
|---|---|---|
| `hotelAlbumList[]` | array | 相册分组：`categoryType=1` 酒店上传、`categoryType=2` 用户上传 |
| `hotelAlbumList[].categoryName` | string | 分组名（供应侧原文：酒店上傳 / 用戶上傳） |
| `hotelAlbumList[].total` | number | 该分组图片总数 |
| `hotelAlbumList[].categoryType` | number | 1 = 酒店上传，2 = 用户上传 |
| `hotelAlbumList[].imgTabList[]` | array | 分类 tab，元素含 `categoryName` / `total` / `subImgUrlList[]` / `categoryId` / `rank` / `type` / `pictureTypeName` |

`imgTabList[].subImgUrlList[]` 元素（图片分组）含 `total` / `typeName` / `code` / `imgUrlList[]`；
`imgUrlList[]` 元素（单张图片）字段与 §4.1.3 图片明细一致（`pictureId` / `link` / `diffPositionUrls[]` / `pictureSizeInfo` 等）。

---

## 5. 错误码

| code | HTTP | 场景 |
|---|---|---|
| `UNAUTHORIZED` | 401 | 未携带/无效 `Authorization` |
| `INVALID_PARAM` | 400 | `hotelId` 空白；`params.field=hotelId` |
| `HOTEL_NOT_FOUND` | 404 | 无该 `hotelId` 的详情/相册数据（区别于路由级 `ROUTE_NOT_FOUND`） |

---

## 6. 存储与数据流

- **存储**：`hotel_details`（详情页主表，8 块分列，JSON 载荷列 + `gray_hit_version` 标量）与
  `hotel_albums`（相册表，按 `category_type` 拆行，`img_tab_list_json` 存分类 tab）。
  详见 Flyway 迁移 `V907__hotel_detail_schema.sql` 与种子 `V908__hotel_detail_seed.sql`、
  `V909__hotel_detail_seed_placeholder.sql`。
- **数据流**：供应侧同步 → 落库（JSON 载荷列原样序列化）→ 服务端按 `hotelId` 读取并反序列化 → 原样下发。
- **种子编码口径**：JSON 载荷列用 `X'...'` 十六进制字面量写入（UTF-8 字节转 hex），**不用 SQL 字符串字面量**。
  原因：JSON 里含 `\n` / `\"` 等反斜杠转义，而 MySQL（无 `NO_BACKSLASH_ESCAPES`）会把字符串字面量里的
  反斜杠当转义符折叠，破坏 JSON 结构；`X'...'` 十六进制写法在 MySQL 与 H2 下行为一致，彻底规避该问题。
- **样例数据（占位复用）**：供应侧契约样本仅提供 `hotelId=134113418`（深圳羅湖戴斯精選溫德姆酒店·筍崗地鐵站店）
  一家的 `getHotelDetail.json` / `getHotelAlbum.json`。`V908` 落该真实样本，`V909` 为其余 33 家列表酒店
  复用其详情/相册内容作为占位，待日后拿到各酒店真实供应侧样本后按 `hotel_id` 逐家覆盖替换。
  因此当前任意列表酒店都可打开详情/相册页，但除 134113418 外的内容为占位数据，
  前端展示时不应把这些占位文案当作该酒店的准确信息。

---

## 7. 与供应侧契约的映射

| 本项目响应字段 | 供应侧契约（`hotel-detail/*.json`） | 落地策略 |
|---|---|---|
| `data.hotelPolicyInfo` | `data.hotelPolicyInfo` | 原样透传（JSON 载荷） |
| `data.hotelDescriptionInfo` | `data.hotelDescriptionInfo` | 原样透传 |
| `data.hotelImagePop` | `data.hotelImagePop` | 原样透传 |
| `data.hotelTopImage` | `data.hotelTopImage` | 原样透传 |
| `data.placeInfoList` | `data.placeInfoList` | 原样透传 |
| `data.lowCarbonInfo` | `data.lowCarbonInfo` | 原样透传 |
| `data.dsaInfo` | `data.dsaInfo` | 原样透传 |
| `data.grayHitVersion` | `data.grayHitVersion` | 标量列存储 |
| `data.hotelAlbumList` | `data.hotelAlbumList` | 按 `categoryType` 拆行，`imgTabList` 原样透传 |

> 供应侧 `ResponseStatus`（`Timestamp`/`Ack`/`Errors`/`Extension`）**不下发**——本项目统一响应包
> （`code`/`requestId`/`data`/`params`）已在网关层归一，前端无需感知供应侧的 `ResponseStatus` 结构。

---

## 8. 前端落地（v1.1，2026-11-29）

| 项 | 落地方式 |
|---|---|
| 页面 | `HotelDetailPage`（路由 `/hotel-detail?hotelId=&checkInAt=&checkOutAt=&guestCount=`，query 传参，路由级懒加载独立 chunk 4.36KB gzip） |
| 数据流 | `useHotelDetail` / `useHotelAlbum`（相册弹层打开才请求）；**酒店基础信息（名称/星级/评分/地址/价格）不在详情接口里**，取自列表接口缓存（queryKey 相同直接命中，直达 URL 时补一次列表请求） |
| 透传渲染 | 名称/政策/描述/POI/图片标题均 `data-notranslate` 原样展示（繁体原文），不补默认值；缺块（null）整区不渲染 |
| 设计稿取舍 | 特色标签（新開業等）与熱門設施在供应侧 JSON 中不存在（仅出现于用户评论），**不伪造**；房型价格列表是实时报价域（走 `/orders/quotes` 询价流程），详情页以「房间实拍」（imagePop「房間」分类图）+「查看房型与实时价格」CTA 跳 checkout 替代 |
| 接口嵌套陷阱 | detail 与 album 两个接口的图片嵌套顺序**相反**：detail 是 `imgTabs[].imgUrlList[]（分组）→ subImgUrlList[]（图）`，album 是 `imgTabList[].subImgUrlList[]（分组）→ imgUrlList[]（图）`；前端类型分开定义（`DetailImgTab` / `AlbumImgTab`），互不复用 |
| 入口 | 列表卡片新增「查看详情」按钮（与「预订」并排）跳详情页 |
| 覆盖用例 | 前端 `hotel-detail-page.test.tsx` 7 例（基础信息/头图计数/POI 展开/政策折叠与 recommendKeys/CTA 跳转参数/HOTEL_NOT_FOUND/缺块降级）；全量 **72 例全绿**，首屏 71.46KB gzip 不受影响 |
