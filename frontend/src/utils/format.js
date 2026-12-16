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

/**
 * 规格对象 → 可读文本。
 * 后端 specJson 形如 {"颜色":"黑","容量":"128G"}，单规格默认 SKU 为 null。
 * 返回 "" 表示没有规格（单规格），页面据此判断是否需要展示/校验规格。
 */
export function formatSpec(specJson) {
  if (!specJson || typeof specJson !== 'object') return ''
  return Object.entries(specJson)
    .filter(([, v]) => v !== null && v !== undefined && String(v).trim() !== '')
    .map(([k, v]) => `${k}：${v}`)
    .join(' / ')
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