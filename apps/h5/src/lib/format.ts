// 整数千分位。金额格式化仍由 AmountLine 负责，这里只用于评价数、间数等展示计数。
export function groupDigits(value: number): string {
  return String(Math.trunc(value)).replace(/\B(?=(\d{3})+(?!\d))/g, ',')
}
