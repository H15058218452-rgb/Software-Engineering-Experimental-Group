/* ============================================================
 * 购物车 → 结算页 的跨页标识（迭代5 · A2-5）
 *
 * 后端口径（李炫苇 #22779，R-08 方案 A）：
 *   Web 加购/改量/删除/转收藏后，按 buyerId 找到或创建 acp_cart，
 *   并把 Web 车商品行重建到 acp_cart_item，响应里带 acpCartId（cart_ 开头）。
 *   智能体 GET /carts/{acpCartId} 读到同一批 line_items。
 *   注意：原 cartId 是 Web 购物车「行 id」，与 acpCartId 不是一回事，别混用。
 *
 * 所以这里只持久化 acpCartId，一个字段，没有别的：
 *   - 结算范围由服务端 cart.selected 决定（勾选时已调 PUT 落库），
 *     不再用 sessionStorage 存商品列表，也不再用 ?ids= 传；
 *   - 换设备/刷新后购物车页与结算页看到的是同一批勾选商品。
 *
 * /carts 是服务端接口（Bearer ACP Key），浏览器不持有该凭据，前端不直接调。
 * ============================================================ */
import { STORAGE_KEYS } from '@/constants/storageKeys'

/**
 * 读取结算上下文。
 * @returns {{ cartId: string }}
 */
export function readCheckoutSelection() {
  try {
    const raw = sessionStorage.getItem(STORAGE_KEYS.PENDING_CHECKOUT)
    if (!raw) return { cartId: '' }
    const parsed = JSON.parse(raw)
    return { cartId: parsed?.cartId ? String(parsed.cartId) : '' }
  } catch (e) {
    return { cartId: '' }
  }
}

/**
 * 写入结算上下文。只放 acpCartId，不放商品列表。
 * @param {{ cartId?: string }} payload
 */
export function saveCheckoutSelection({ cartId = '' } = {}) {
  try {
    sessionStorage.setItem(
      STORAGE_KEYS.PENDING_CHECKOUT,
      JSON.stringify({ cartId: String(cartId || '') })
    )
  } catch (e) {
    /* 忽略存储异常：结算页会退化为读后端响应自带的 acpCartId */
  }
}

/** 清空结算上下文（下单成功后调用） */
export function clearCheckoutSelection() {
  sessionStorage.removeItem(STORAGE_KEYS.PENDING_CHECKOUT)
}
