/**
 * 供应侧透传内容的短语词典（SDK translatePhrase 的 en 数据源）。
 *
 * 覆盖「可枚举」的后端下发文本：政策块标题、POI 组名/标签、相册分类、图片标题、评分标签。
 * key 是供应侧繁体原文（透传数据不变量），value 是各语言译文。
 * 自由长句（政策描述、酒店简介、distanceDesc）不可枚举，不在此表——
 * 英文场景保持原文，中文场景由字级繁转简归一（见 t2s.ts），长句多语言化走供应侧数据同步。
 */
export const phrases: Record<string, Record<string, string>> = {
  // 政策块标题（getHotelDetail.hotelPolicyInfo.*.title）
  '入住及退房時間': { 'en-US': 'Check-in & check-out' },
  '可接待旅客': { 'en-US': 'Accepted guests' },
  '小童政策': { 'en-US': 'Children policy' },
  '嬰兒床及加床': { 'en-US': 'Crib & extra bed' },
  '早餐': { 'en-US': 'Breakfast' },
  '按金政策': { 'en-US': 'Deposit policy' },
  '寵物': { 'en-US': 'Pets' },
  '服務型動物': { 'en-US': 'Service animals' },
  '年齡限制': { 'en-US': 'Age restriction' },
  '於酒店付款': { 'en-US': 'Pay at the hotel' },

  // 周边 POI 组名（placeInfoList[].name）
  '交通': { 'en-US': 'Transportation' },
  '景點': { 'en-US': 'Attractions' },
  '餐膳': { 'en-US': 'Dining' },
  '購物': { 'en-US': 'Shopping' },

  // POI 标签（places[].tagNames[]）
  '地鐵站': { 'en-US': 'Metro station' },
  '巴士站': { 'en-US': 'Bus station' },
  '市區公園': { 'en-US': 'Urban park' },
  '公園': { 'en-US': 'Park' },
  '粵菜': { 'en-US': 'Cantonese' },
  '西餐': { 'en-US': 'Western food' },
  '商場': { 'en-US': 'Shopping mall' },
  '購物商場': { 'en-US': 'Shopping mall' },
  '著名品牌': { 'en-US': 'Famous brands' },
  '珠寶腕錶': { 'en-US': 'Jewelry & watches' },

  // 相册分类（hotelImagePop.imgTabs[].categoryName / hotelAlbumList[].categoryName）
  '所有': { 'en-US': 'All' },
  '精選': { 'en-US': 'Featured' },
  '外觀': { 'en-US': 'Exterior' },
  '房間': { 'en-US': 'Rooms' },
  '餐飲': { 'en-US': 'Dining' },
  '休閒及娛樂': { 'en-US': 'Leisure & entertainment' },
  '商業設施': { 'en-US': 'Business facilities' },
  '公共區域': { 'en-US': 'Public areas' },
  '其他': { 'en-US': 'Others' },
  '酒店上傳': { 'en-US': 'By hotel' },
  '用戶上傳': { 'en-US': 'By guests' },

  // 图片标题（imgTitle）
  '酒店外觀': { 'en-US': 'Hotel exterior' },
  '大堂吧': { 'en-US': 'Lobby bar' },
  '娛樂設施': { 'en-US': 'Entertainment facilities' },
  '洗衣服務': { 'en-US': 'Laundry service' },
  '健身室': { 'en-US': 'Fitness room' },
  '餐廳': { 'en-US': 'Restaurant' },
  '棋牌室': { 'en-US': 'Game room' },
  '宴會廳': { 'en-US': 'Banquet hall' },

  // 评分标签（HotelSummary.scoreLabel，服务端下发）
  '極好': { 'en-US': 'Fabulous' },
  '非常好': { 'en-US': 'Wonderful' },
  '很好': { 'en-US': 'Very good' },
  '完美': { 'en-US': 'Exceptional' },

  // 政策模板句（供应侧 policy content，连锁酒店政策高度模板化，跨酒店复用；变体随数据补充）
  '此住宿歡迎來自所有國家／地區的住客入住': { 'en-US': 'This property welcomes all guests, regardless of nationality.' },
  '所有年齡的小童均可入住此住宿。': { 'en-US': 'Children of all ages are welcome at this property.' },
  '如0至17歲小童不需額外床位，可免費入住。': { 'en-US': 'Children aged 0–17 stay free when using existing bedding.' },
  '加床及嬰兒床政策或會因房型而異。請參閱房型詳情了解更多。': { 'en-US': 'Extra bed and crib policies vary by room type. See room details for more information.' },
  '請聯絡住宿查詢是否有額外早餐提供。如有，您可在住宿付費並享用。': { 'en-US': 'Contact the property to check whether breakfast is available. If offered, you can pay and enjoy it on site.' },
  '選項：自助餐': { 'en-US': 'Option: Buffet' },
  '菜式：西式，中式，當地美食': { 'en-US': 'Cuisine: Western, Chinese, local' },
  '營業時間：[週一 - 週日] 07:00-10:00 營業中': { 'en-US': 'Opening hours: [Mon–Sun] 07:00–10:00' },
  '不允許攜帶寵物': { 'en-US': 'Pets are not allowed' },
  '不允許攜帶服務型動物': { 'en-US': 'Service animals are not allowed' },
  '住宿無需按金': { 'en-US': 'No deposit required' },
  '全日24小時': { 'en-US': '24 hours' },
  '新增小童': { 'en-US': 'Add child' },

  // 政策条目 title（content[].title，以冒号结尾的标签）
  '入住時間：': { 'en-US': 'Check-in time: ' },
  '退房時間：': { 'en-US': 'Check-out time: ' },
  '按金': { 'en-US': 'Deposit' },
}

/**
 * 半结构化模式句（en）：数值捕获类文本的正则翻译，配合 phrases 词典两级查找。
 * 只收录「句式稳定、仅数值/时间变化」的供应侧模式；自由长句不在此列
 * （多语言化的终局是供应侧数据同步，前端不做机器翻译）。
 */
export const patterns: { re: RegExp; build: (...groups: string[]) => string }[] = [
  { re: /^查看全部(\d+)張相片$/, build: (n) => `View all ${n} photos` },
  { re: /^開業年份：(.+)$/, build: (v) => `Year opened: ${v}` },
  { re: /^客房數量：(.+)$/, build: (v) => `Rooms: ${v}` },
  {
    re: /^(?:步行|行車)距離([\d<.]+)(米|公里)（約(\d+)分鐘）$/,
    build: (dist, unit, min) => `${dist} ${unit === '米' ? 'm' : 'km'} (approx. ${min} min ${unit === '米' ? 'on foot' : 'by car'})`,
  },
  {
    re: /^距離您的搜尋地點(步行|行車)([\d.]+)(米|公里)$/,
    build: (mode, dist, unit) => `${dist} ${unit === '米' ? 'm' : 'km'} from your search location ${mode === '步行' ? 'on foot' : 'by car'}`,
  },
  { re: /^前台辦公時間：(.+)$/, build: (v) => `Front desk hours: ${v}` },
  { re: /^(\d{1,2}:\d{2})後$/, build: (t) => `after ${t}` },
  { re: /^(\d{1,2}:\d{2})前$/, build: (t) => `before ${t}` },
  { re: /^僅年滿(\d+)歲之入住登記人可辦理登記入住手續。$/, build: (n) => `Check-in is only available for guests aged ${n} and above.` },
  { re: /^可入住人數：\s*(\d+)位成人$/, build: (n) => `Capacity: ${n} adults` },
]
