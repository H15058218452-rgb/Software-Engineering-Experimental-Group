/* ============================================================
 * 购物车 → 结算页 的跨页标识（迭代5 · A2-5）
 *
 * 后端口径（李炫苇 #22779，R-08 方案 A）：
 *   Web 加购/改量/删除/转收藏后，按 buyerId 找到或创建 acp_cart，
 *   并把 Web 车商品行重建到 acp_cart_item（sku_no = P-{productId}，变体暂不支持），
 *   响应里带 acpCartId（cart_ 开头）。智能体 GET /carts/{acpCartId} 读到同一批 line_items。
 *   注意：原 cartId 是 Web 购物车「行 id」，与 acpCartId 不是一回事，别混用。
 *
 * 因此前端只持久化 acpCartId：
 *   - 它是「这车商品」的唯一标识，跨页、跨端（智能体）引用；
 *   - 勾选是瞬时状态，不再进 sessionStorage，随路由 query（?ids=1,2）传给结算页，
 *     刷新仍在，但不落存储；
 *   - 后端没给 acpCartId 时自动回退旧格式，结算不会断。
 *
 * /carts 是服务端接口（Bearer ACP Key），浏览器不持有该凭据，前端不直接调。
 * ============================================================ */
import { STORAGE_KEYS } from '@/constants/storageKeys'

/** 后端是否已返回 acpCartId（李炫苇 bc0ec6b 起为 true；字段缺失时自动回退） */
export const ACP_CART_READY = true

/**
 * 读取结算选中信息。
 * @returns {{ cartId: string, productIds: string[] }}
 */
export function readCheckoutSelection() {
  const empty = { cartId: '', productIds: [] }
  try {
    const raw = sessionStorage.getItem(STORAGE_KEYS.PENDING_CHECKOUT)
    if (!raw) return empty
    const parsed = JSON.parse(raw)
    return {
      cartId: parsed?.cartId ? String(parsed.cartId) : '',
      productIds: Array.isArray(parsed?.productIds) ? parsed.productIds.map(String) : []
    }
  } catch (e) {
    return empty
  }
}

/**
 * 写入结算选中信息。
 * 有 acpCartId 时只写 cartId（A2-5 口径）；没有（后端未升级）时退回旧格式 productIds。
 * @param {{ cartId?: string, productIds?: string[] }} payload
 */
export function saveCheckoutSelection({ cartId = '', productIds = [] } = {}) {
  const payload =
    ACP_CART_READY && cartId ? { cartId: String(cartId) } : { productIds: productIds.map(String) }
  try {
    sessionStorage.setItem(STORAGE_KEYS.PENDING_CHECKOUT, JSON.stringify(payload))
  } catch (e) {
    /* 忽略存储异常，结算页会退化为空清单 */
  }
}

/** 清空结算选中信息（下单成功后调用） */
export function clearCheckoutSelection() {
  sessionStorage.removeItem(STORAGE_KEYS.PENDING_CHECKOUT)
}

/**
 * 解析结算页 ?ids=1,2 形式的勾选商品（瞬时状态，不持久化）。
 * @returns {string[]}
 */
export function parseSelectionIds(raw) {
  const text = Array.isArray(raw) ? raw.join(',') : raw || ''
  return String(text)
    .split(',')
    .map(s => s.trim())
    .filter(Boolean)
}
