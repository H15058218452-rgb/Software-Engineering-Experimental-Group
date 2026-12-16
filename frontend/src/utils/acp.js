/* ============================================================
 * ACP（迭代5 · Agent 接入）前端适配层
 *
 * 只放「协议口径 → Web 展示」的转换，不放业务请求：
 *   - 金额一律整数分，展示前走 formatCents / formatCentsMoney
 *   - Cart 与 Checkout 的 totals 字段名不同，故意不合并成一个通用渲染器
 *   - 「Agent 生成」的订单标记：后端字段未定的情况下按多种候选字段兜底
 * ============================================================ */
import { formatCents, formatCentsMoney } from '@/utils/format'

/** 协议版本（与发现文档 supported_versions、请求头 API-Version 保持一致） */
export const ACP_PROTOCOL_VERSION = '2026-11-19'

/** 金额货币，协议只允许 CNY */
export const ACP_CURRENCY = 'CNY'

/**
 * Cart totals：元素是 { type, amount }，例如 { type: 'subtotal', amount: 8900 }
 * 迭代5 明确：Cart 用 type，Checkout 用 label，两套不能复用同一个 DTO/渲染器。
 */
export function normalizeCartTotals(totals) {
  if (!Array.isArray(totals)) return []
  return totals.map(t => ({
    type: t?.type || '',
    label: cartTotalText(t?.type),
    amount: t?.amount,
    amountText: formatCentsMoney(t?.amount)
  }))
}

/** Cart totals 的 type → 中文标签（协议未规定的部分，按语义译） */
function cartTotalText(type) {
  const map = {
    subtotal: '商品合计',
    discount: '优惠',
    shipping: '运费',
    tax: '税费',
    total: '应付合计'
  }
  return map[type] || type || ''
}

/**
 * Checkout totals：元素是 { label, amount }，例如 { label: 'subtotal', amount: 8900 }
 * 与 normalizeCartTotals 分开写是刻意的，别合并。
 */
export function normalizeCheckoutTotals(totals) {
  if (!Array.isArray(totals)) return []
  return totals.map(t => ({
    label: t?.label || '',
    labelText: checkoutTotalText(t?.label),
    amount: t?.amount,
    amountText: formatCentsMoney(t?.amount)
  }))
}

function checkoutTotalText(label) {
  const map = {
    subtotal: '商品合计',
    discount: '优惠',
    shipping: '运费',
    tax: '税费',
    total: '应付合计'
  }
  return map[label] || label || ''
}

/* ---------------- 「Agent 生成」订单标记 ---------------- */

/**
 * 判断订单是否由智能体（ACP complete）生成。
 *
 * 后端 order 表里真正的关联字段是 `checkout_session_id`（migration-k 加的），
 * 但它还没进 OrderView；所以这里按「有没有结算会话 ID」主判，再兼容来源字段：
 *   - checkout_session_id / checkoutSessionId 非空 → agent 单（最可靠）
 *   - source / orderSource ∈ AGENT|ACP → agent 单
 * 杜美芳把字段透出后，这里不用再改。
 */
const AGENT_SOURCE_VALUES = ['AGENT', 'ACP']

export function agentSessionId(order) {
  if (!order) return ''
  const raw = order.checkoutSessionId ?? order.checkout_session_id
  return typeof raw === 'string' ? raw : ''
}

export function isAgentOrder(order) {
  if (!order) return false
  if (agentSessionId(order)) return true
  const raw = order.source ?? order.orderSource
  if (typeof raw !== 'string') return false
  return AGENT_SOURCE_VALUES.includes(raw.trim().toUpperCase())
}

/** 订单来源展示文案：Agent 单标「Agent 生成」，其余为空 */
export function orderSourceText(order) {
  return isAgentOrder(order) ? 'Agent 生成' : ''
}

/**
 * 取订单的 permalink（ACP complete 返回 order.permalink_url，
 * Web 接口若用驼峰则是 permalinkUrl），两者都兼容。
 */
export function orderPermalink(order) {
  if (!order) return ''
  const url = order.permalinkUrl || order.permalink_url
  return typeof url === 'string' ? url : ''
}

/**
 * permalink 是否指向本站：ACP 里是 https://<host>/orders/ORD-xxx，
 * 前端用 /orders/:orderNo 路由接住，所以只取 path 部分即可，不整页跳外链。
 */
export function permalinkPath(order) {
  const url = orderPermalink(order)
  if (!url) return ''
  try {
    const u = new URL(url, window.location.origin)
    return `${u.pathname}${u.search}`
  } catch (e) {
    return url.startsWith('/') ? url : ''
  }
}

/** 金额分转元（无货币符号），供需要纯数字的场景复用 */
export { formatCents }
