export function formatMoney(value) {
  if (value === null || value === undefined || value === '') return ''
  return `¥${value}`
}

/**
 * ACP 金额（整数「分」）→ 两位小数字符串（8900 → "89.00"）。
 *
 * 迭代5 协议口径：对外金额一律整数分，禁止浮点、禁止字符串。
 * 展示时必须整除 100 并补两位小数，不能直接拼接 amount/100（会得到 89 或 89.000000001）。
 * 注意：本函数只做数字转换，不加货币符号，需要符号用 formatCentsMoney。
 */
export function formatCents(cents) {
  const n = Number(cents)
  if (!Number.isFinite(n)) return ''
  return (n / 100).toFixed(2)
}

/** ACP 金额（整数分）→ "¥89.00" */
export function formatCentsMoney(cents) {
  const text = formatCents(cents)
  return text === '' ? '' : `¥${text}`
}

export function formatTime(value) {
  if (!value) return ''
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) return value

  const pad = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(
    d.getHours()
  )}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}