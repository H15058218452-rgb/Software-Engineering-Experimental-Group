/* ============================================================================
 * 买家端接口层（迭代 4：支付 / 收货地址 / 物流 / 售后）
 * ----------------------------------------------------------------------------
 * 全部接口直连后端，不含任何 Mock 分支（正式版本）。
 * 路径与字段已按后端实际实现对齐（backend: OrderController / AddressController /
 * AfterSaleController / CartController / FavoriteController），
 * 与《接口契约》文档不一致的地方在注释里标了「后端实际」。
 * ========================================================================== */
import request from '@/utils/request'

/* ============================================================================
 * 字段适配：后端 DTO → 页面沿用的字段名
 * 页面（Cart.vue / Favorites.vue）读的是 name / image / available，
 * 后端返回的是 productName / imageUrl，在这里统一转一次，页面不用改。
 * ========================================================================== */
function adaptCartItem(i) {
  return {
    cartId: i.cartId,
    productId: String(i.productId),
    // 迭代5 多规格：一个商品可有多条购物车行，必须带 skuNo 才能定位具体规格
    skuNo: i.skuNo || '',
    // 规格键值对象（单规格默认 SKU 为 null），页面据此展示规格文案
    specJson: i.specJson || null,
    name: i.productName,
    image: i.imageUrl,
    price: i.price,
    stock: i.stock,
    quantity: Number(i.quantity),
    subtotal: i.subtotal,
    available: i.available !== false,
    statusText: i.productStatusText,
    // 勾选态来自服务端 cart.selected；后端给的是 0/1，也可能给布尔，两种都认
    selected: i.selected === undefined || i.selected === null
      ? undefined
      : !!(i.selected === true || Number(i.selected) === 1),
    // 行级 acpCartId：顶层缺失时用它兜底，保证 cart_id 一定能拿到
    acpCartId: i.acpCartId || ''
  }
}

function adaptCartList(res) {
  const items = (res && res.items) || []
  return {
    total: res?.itemCount ?? items.length,
    // 后端 selectedAmount = 已勾选项合计，口径与页面一致
    totalAmount: res?.selectedAmount ?? '0.00',
    // 之前漏了这个字段，导致购物车页 acpCartId 永远为空、A2-5 的
    //「前端只持久化 cart_id」实际没生效
    acpCartId: res?.acpCartId || items.find(i => i.acpCartId)?.acpCartId || '',
    list: items.map(adaptCartItem)
  }
}

// 迭代6 选题3：收藏项新增分组与降价快照字段，统一在这里补全
function adaptFavoriteItem(i) {
  return {
    favoriteId: i.favoriteId,
    productId: String(i.productId),
    name: i.productName,
    image: i.imageUrl,
    price: i.price,
    available: i.available !== false,
    createdAt: i.createdAt,
    productStatus: i.productStatus,
    productStatusText: i.productStatusText,
    // groupId=null 表示未分组；兼容后端缺字段的过渡情况
    groupId: i.groupId ?? null,
    groupName: i.groupName ?? null,
    snapshotPrice: i.snapshotPrice ?? null,
    priceDropped: i.priceDropped === true,
    priceDropAmount: i.priceDropAmount ?? null
  }
}

function adaptFavoriteList(res) {
  return {
    page: res?.page ?? 1,
    pageSize: res?.pageSize ?? 10,
    total: res?.total ?? 0,
    list: ((res && res.list) || []).map(adaptFavoriteItem)
  }
}

// ================= 账号相关 =================
// 买家登录：后端返回 { token, buyer }
export function login(data) {
  return request.post('/buyer/login', data)
}

// 买家注册
export function register(data) {
  return request.post('/buyer/register', data)
}

// ================= 商品相关 =================
// 商品列表：{ page, pageSize, categoryId, keyword }（后端只返回在售且有库存的商品）
export function getProductList(params) {
  return request.get('/buyer/products', { params })
}

// 商品详情：含 images 图库与 description 富文本
export function getProductDetail(id) {
  return request.get(`/buyer/products/${id}`)
}

// 两级分类树
export function getCategories() {
  return request.get('/category/tree')
}

// ================= 收藏（B.2-1 / 迭代6 选题3） =================
// 后端实际路径：/api/buyer/favorites（复数）
// 迭代6：可选 groupId（须为本人分组）；不传/不填即未分组（由后端决定）
export function addFavorite(productId, groupId) {
  const body = { productId: Number(productId) }
  if (groupId !== undefined && groupId !== null && groupId !== '') body.groupId = Number(groupId)
  return request.post('/buyer/favorites', body)
}

export function removeFavorite(productId) {
  return request.delete(`/buyer/favorites/${encodeURIComponent(productId)}`)
}

// 收藏列表：页面传 { page, size, groupId }，后端参数名是 pageSize；
// groupId 不传=全部、0=未分组、>0=指定分组
export function getFavoriteList(params = {}) {
  const query = {
    page: Number(params.page) || 1,
    pageSize: Number(params.size || params.pageSize) || 10
  }
  if (params.groupId !== undefined && params.groupId !== null && params.groupId !== '') {
    query.groupId = Number(params.groupId)
  }
  return request.get('/buyer/favorites', { params: query }).then(adaptFavoriteList)
}

// ================= 收藏分组（迭代6 选题3，需买家登录） =================
// 收藏分组概览：{ totalCount, ungroupedCount, priceDroppedCount, list:[{groupId,name,favoriteCount,...}] }
export function getFavoriteGroups() {
  return request.get('/buyer/favorite-groups')
}

// 新建分组：body { name }
export function createFavoriteGroup(data) {
  return request.post('/buyer/favorite-groups', { name: String(data?.name ?? '').trim() })
}

// 重命名分组：body { name }
export function renameFavoriteGroup(groupId, data) {
  return request.put(`/buyer/favorite-groups/${encodeURIComponent(groupId)}`, {
    name: String(data?.name ?? '').trim()
  })
}

// 删除分组：组内收藏回到未分组（不会取消收藏）
export function deleteFavoriteGroup(groupId) {
  return request.delete(`/buyer/favorite-groups/${encodeURIComponent(groupId)}`)
}

// 移动收藏到分组：groupId 传 null 表示移回未分组
export function moveFavoriteGroup(productId, groupId) {
  return request.put(`/buyer/favorites/${encodeURIComponent(productId)}/group`, {
    groupId: groupId === undefined || groupId === null ? null : Number(groupId)
  })
}

// ================= 到货提醒（迭代6 选题4，需买家登录） =================
// 列表项字段统一转一下：后端已按契约返回，这里只做兜底与类型归一
function adaptStockNotifyItem(i) {
  return {
    notifyId: i.notifyId,
    productId: String(i.productId),
    productName: i.productName || '商品已删除',
    imageUrl: i.imageUrl || '',
    skuNo: i.skuNo || '',
    specText: i.specText || '',
    price: i.price ?? null,
    stock: Number(i.stock ?? 0),
    productStatus: i.productStatus,
    productStatusText: i.productStatusText || '',
    available: i.available === true,
    status: Number(i.status),
    statusText: i.statusText || (Number(i.status) === 1 ? '已到货' : '待到货'),
    subscribedAt: i.subscribedAt || '',
    arrivedAt: i.arrivedAt || null
  }
}

function adaptStockNotifyList(res) {
  return {
    page: res?.page ?? 1,
    pageSize: res?.pageSize ?? 10,
    total: res?.total ?? 0,
    list: ((res && res.list) || []).map(adaptStockNotifyItem)
  }
}

// 我的到货提醒列表：params { status(0/1，不传=全部), page, pageSize }
export function getStockNotifies(params = {}) {
  const query = {
    page: Number(params.page) || 1,
    pageSize: Number(params.pageSize || params.size) || 10
  }
  if (params.status !== undefined && params.status !== null && params.status !== '') {
    query.status = Number(params.status)
  }
  return request.get('/buyer/stock-notifies', { params: query }).then(adaptStockNotifyList)
}

// 订阅到货提醒：多规格必须带 skuNo；单规格可省略由后端解析
export function subscribeStockNotify(productId, skuNo = '') {
  const body = { productId: Number(productId) }
  if (skuNo) body.skuNo = skuNo
  return request.post('/buyer/stock-notifies', body).then(adaptStockNotifyItem)
}

// 取消到货提醒：DELETE /buyer/stock-notifies/{productId}?skuNo=xxx
export function cancelStockNotify(productId, skuNo = '') {
  const config = {}
  if (skuNo) config.params = { skuNo }
  return request.delete(`/buyer/stock-notifies/${encodeURIComponent(productId)}`, config)
}

// 查询当前规格订阅状态：{ subscribed, status, statusText, stock, arrivedAt }
export function checkStockNotify(productId, skuNo = '') {
  const params = { productId: Number(productId) }
  if (skuNo) params.skuNo = skuNo
  return request.get('/buyer/stock-notifies/check', { params })
}

// ================= 购物车（B.2-2 / 迭代5 多规格） =================
// 后端实际路径：/api/buyer/cart
// 多规格规则：多规格商品必须传 skuNo（不传返回 40001）；单规格不传，由后端自动选唯一 SKU。
export function addToCart(productId, quantity = 1, skuNo = '') {
  const body = {
    productId: Number(productId),
    quantity: Number(quantity)
  }
  if (skuNo) body.skuNo = skuNo
  return request.post('/buyer/cart', body)
}

export function getCartList() {
  return request.get('/buyer/cart').then(adaptCartList)
}

// ⚠️ 后端购物车以 productId + skuNo 定位条目（不是 cartId）：
//    单规格可不传 skuNo；多规格必须传，否则会误改到同商品的其它规格。
export function updateCartQuantity(productId, quantity, skuNo = '') {
  return request.put(`/buyer/cart/${encodeURIComponent(productId)}`, {
    quantity: Number(quantity),
    ...(skuNo ? { skuNo } : {})
  })
}

/**
 * 勾选状态落库（迭代5 A2-5）。
 *
 * 后端 cart 表本来就有 selected 列、PUT 也支持 selected，之前前端把勾选当成纯本地状态，
 * 导致跳结算页要靠 ?ids= 传递、刷新就丢。改为落库后：
 *   - 结算页直接读服务端 selected，前端不需要再传任何商品列表
 *   - 换设备/刷新后勾选态仍在
 *   - 后端 update 内部会顺带刷新 ACP 车，与智能体看到的一致
 */
export function updateCartSelected(productId, selected, skuNo = '') {
  return request.put(`/buyer/cart/${encodeURIComponent(productId)}`, {
    selected: selected ? 1 : 0,
    ...(skuNo ? { skuNo } : {})
  })
}

// 删除：传 ?skuNo= 只删该规格；不传则删除该商品全部规格（兼容旧前端）
export function removeCartItem(productId, skuNo = '') {
  return request.delete(`/buyer/cart/${encodeURIComponent(productId)}`, {
    params: skuNo ? { skuNo } : {}
  })
}

/**
 * 下单（B.2-3 + 迭代 4 地址快照）
 * 建单接口迭代 4 起必须带 addressId：POST /order { addressId, items }
 *   40954 → 客户无收货地址，不能下单（前端先引导新增）
 *   40953 → 地址不属于当前客户
 *   40924 → 库存不足，data.shortage 带缺货清单
 * 返回 { orderNo, status: 15, statusText: '待支付', totalAmount, expireAt }
 */
export async function createOrder({ addressId, items } = {}) {
  if (!addressId) {
    return Promise.reject({ code: 40925, message: '请选择收货地址' })
  }
  return request.post('/order', {
    addressId: String(addressId),
    items: (items || []).map(i => ({
      productId: String(i.productId),
      quantity: Number(i.quantity)
    }))
  })
}

/**
 * 结算下单（B.2-3）
 * ⚠️ 后端没有「一步结算」端点，实际是三段式：
 *    1) POST /buyer/cart/checkout-check   结算前库存校验 → allEnough=false 即 40924
 *    2) POST /order                       建单（addressId + 商品明细，仅 productId）
 *    3) DELETE /buyer/cart/{productId}?skuNo=xxx  已下单条目出车（带 skuNo 精确删规格行）
 *
 * 入参是勾选的购物车行（getCartList 适配后的 item 数组，含 productId/skuNo/specJson）；
 * 仍兼容直接传 productId 数组。
 *
 * 多规格限制：后端 Web 下单接口目前只收 productId，按 SKU 扣库存还是未完成任务，
 * 多规格商品直接走 Web 结算会按商品级价格/库存建单、可能合并两个规格，所以这里先拦截，
 * 等后端支持后再去掉这段（多规格商品当前可走「加购 → 智能体结算」链路）。
 */
export async function checkoutCart(items, addressId) {
  const rows = (items || [])
    .map(i => (i && typeof i === 'object' ? i : { productId: String(i) }))
    .filter(i => i.productId)
    .map(i => ({
      productId: String(i.productId),
      skuNo: i.skuNo || '',
      specJson: i.specJson || null
    }))
  if (rows.length === 0) {
    return Promise.reject({ code: 40925, message: '请先勾选要结算的商品' })
  }
  if (!addressId) {
    return Promise.reject({ code: 40925, message: '请选择收货地址' })
  }
  if (rows.some(r => r.specJson && Object.keys(r.specJson).length > 0)) {
    return Promise.reject({
      code: 40925,
      message: '多规格商品暂不支持网页结算（后端按 SKU 下单未开放），请取消勾选该商品后再结算，或改用智能体下单'
    })
  }

  const productIds = [...new Set(rows.map(r => r.productId))]

  // 1) 库存校验
  const check = await request.post('/buyer/cart/checkout-check', {
    productIds: productIds.map(Number)
  })
  if (check && check.allEnough === false) {
    const shortage = (check.items || [])
      .filter(i => i.enough === false)
      .map(i => ({
        productId: String(i.productId),
        name: i.productName,
        stock: i.stock,
        quantity: i.quantity
      }))
    return Promise.reject({
      code: 40924,
      message: '部分商品库存不足',
      data: { shortage }
    })
  }

  // 2) 取数量后建单
  const cart = await request.get('/buyer/cart')
  const qtyMap = new Map(
    ((cart && cart.items) || []).map(i => [String(i.productId), i.quantity])
  )
  const orderItems = productIds
    .filter(id => qtyMap.has(id))
    .map(id => ({ productId: id, quantity: qtyMap.get(id) }))

  if (orderItems.length === 0) {
    return Promise.reject({ code: 40925, message: '购物车中没有可结算的商品' })
  }

  const order = await request.post('/order', { addressId: String(addressId), items: orderItems })

  // 3) 出车（后端下单不会自动清购物车）：按 productId + skuNo 精确删除对应行
  await Promise.all(
    rows.map(r => removeCartItem(r.productId, r.skuNo).catch(() => {}))
  )

  return {
    orderNo: order?.orderNo,
    status: order?.status,
    statusText: order?.statusText,
    totalAmount: order?.totalAmount,
    expireAt: order?.expireAt
  }
}

// 购物车多件转收藏（B.2-4）：后端路径 /buyer/cart/to-favorites，返回 { moved, skipped }
export async function cartToFavorite(productIds) {
  const res = await request.post('/buyer/cart/to-favorites', {
    productIds: (productIds || []).map(Number)
  })
  return { converted: res?.moved ?? 0, skipped: res?.skipped ?? 0 }
}

// ================= 订单（B.1） =================
// 我的订单（含已取消，按下单时间倒序）：参数名是 page + size
export function getMyOrderList(params = {}) {
  return request.get('/order/my', {
    params: {
      page: Number(params.page) || 1,
      size: Number(params.size) || 10
    }
  })
}

export function getOrderDetail(orderNo) {
  return request.get(`/order/${encodeURIComponent(orderNo)}`)
}

// 取消订单（C.1-04）：客户可取消 15 / 18 / 20 / 30；40921 状态不符、40923 已终态
// 已支付（18 及之后）取消会按原支付渠道退款，库存回补
export function cancelOrder(orderNo, reason = '') {
  return request.post(`/order/${encodeURIComponent(orderNo)}/cancel`, { reason })
}

// 确认收货（C.1-07）：仅「开始发货」40 可调，成功进入「交易完成」50 终态
export function receiveOrder(orderNo) {
  return request.post(`/order/${encodeURIComponent(orderNo)}/receive`)
}

// ================= 支付（C.1 · 挑战需求 C） =================
/* 支付渠道枚举：一次只能选一个，不支持组合支付（40942 渠道不支持） */
export const PAY_CHANNELS = [
  { value: 'BANK_CARD', label: '银行卡' },
  { value: 'CREDIT_CARD', label: '信用卡' },
  { value: 'ALIPAY', label: '支付宝' },
  { value: 'WECHAT', label: '微信' }
]

/**
 * 发起支付 POST /api/order/{orderNo}/pay
 * 返回 { paymentNo, orderNo, channel, amount, payUrl, expireAt }
 * 规则：仅 15 可发起（40941）；重复发起返回原 paymentNo（40943 防重复支付）
 * 金额由服务端生成，前端不传
 */
export function createPayment(orderNo, channel) {
  return request.post(`/order/${encodeURIComponent(orderNo)}/pay`, { channel })
}

/**
 * 查询支付结果 GET /api/order/{orderNo}/pay
 * 返回 { orderStatus, statusText, paymentNo, channel, amount, paidAt }
 * 前端在支付返回页轮询本接口，成功后刷新订单
 */
export function getPaymentResult(orderNo) {
  return request.get(`/order/${encodeURIComponent(orderNo)}/pay`)
}

// ================= 收货地址（C.2-01） =================
// 列表：默认地址排最前，其余按创建时间倒序；单客户最多 10 条（40952）
export function getAddressList() {
  return request.get('/address')
}

// 新增：receiver / phone / region / detail 四项必填（40925），手机号须 11 位数字
export function createAddress(data) {
  return request.post('/address', data)
}

// 修改：字段全部可选，传了才覆盖；非本人 40953、不存在 40951
export function updateAddress(addressId, data) {
  return request.put(`/address/${encodeURIComponent(addressId)}`, data)
}

// 删除：删默认地址时自动把最近创建的一条设为默认
export function deleteAddress(addressId) {
  return request.delete(`/address/${encodeURIComponent(addressId)}`)
}

// 设为默认：同客户其他地址默认标记自动清除
export function setDefaultAddress(addressId) {
  return request.put(`/address/${encodeURIComponent(addressId)}/default`)
}

// ================= 物流（C.2-04） =================
/**
 * 查询物流 GET /api/order/{orderNo}/logistics
 * 返回 { logisticsNo, carrier, status, statusText, traces: [{ time, desc }] }
 * status 枚举：SHIPPED 已发货 / IN_TRANSIT 运输中 / SIGNED 已签收
 * 未发货（状态 < 40）报 40971；订单只有一个物流单号，不拆包裹
 */
export function getLogistics(orderNo) {
  return request.get(`/order/${encodeURIComponent(orderNo)}/logistics`)
}

// ================= 售后（C.3） =================
/**
 * 发起售后 POST /api/after-sale（按商品维度，逐件申请）
 * 入参 { orderNo, productId, quantity, title, description, images }
 * 40962 订单状态不符（仅 40/50）、40963 数量超购买数、40964 已有进行中、
 * 40965 累计超 3 次、40968 图片超限
 */
export function createAfterSale(data) {
  return request.post('/after-sale', data)
}

// 我的售后单列表：参数 page + size（只能看到自己的）
export function getMyAfterSaleList(params = {}) {
  return request.get('/after-sale/my', {
    params: {
      page: Number(params.page) || 1,
      size: Number(params.size) || 10,
      // status 选填：后端支持按状态过滤时生效，不传即全部
      ...(params.status ? { status: params.status } : {})
    }
  })
}

// 售后单详情：买家只能看自己的（40967）
export function getAfterSaleDetail(afterSaleNo) {
  return request.get(`/after-sale/${encodeURIComponent(afterSaleNo)}`)
}

/**
 * 拉取某个订单关联的全部售后单。
 *
 * 背景：GET /api/order/{orderNo} 的返回体里没有 afterSales 字段（后端 OrderView 不含售后），
 * 前端若直接用 order.afterSales 判断「是否已有进行中的售后」，会永远判定为「没有」，
 * 导致订单详情一直显示「申请售后」、申请页的拦截提示与 3 次上限全部失效。
 * 所以这里改用「我的售后」列表接口按订单号过滤：逐页拉取直到取完或到上限。
 */
export async function getOrderAfterSaleList(orderNo, { size = 100, maxPages = 10 } = {}) {
  const target = String(orderNo)
  const all = []
  for (let page = 1; page <= maxPages; page += 1) {
    let res
    try {
      res = await getMyAfterSaleList({ page, size })
    } catch (e) {
      // 售后列表拉取失败不阻断订单详情，但要让调用方知道判定不完整
      if (page === 1) throw e
      break
    }
    const list = res?.list || []
    all.push(...list)
    const total = Number(res?.total || 0)
    if (list.length < size || all.length >= total) break
  }
  return all.filter(a => String(a.orderNo) === target)
}

// 客户撤销售后：仅「待处理」可撤销（40966），撤销后不可恢复
export function cancelAfterSale(afterSaleNo) {
  return request.post(`/after-sale/${encodeURIComponent(afterSaleNo)}/cancel`)
}

// 售后图片上传：复用统一上传端点，返回图片 URL（最多 5 张、单张 ≤ 2MB、jpg/png/webp）
export async function uploadAfterSaleImage(file) {
  const formData = new FormData()
  formData.append('file', file)
  const res = await request.post('/upload/image', formData)
  const url = typeof res === 'string' ? res : res?.url
  if (!url) return Promise.reject({ code: 50000, message: '图片上传失败' })
  return { url }
}

// ================= 商家智能体问答（A4-1 / A4-2） =================
/**
 * 买家端问答入口 POST /api/agent/chat
 * 入参 { sessionId, message }；不传 sessionId 时后端会自动生成。
 * 返回 { sessionId, reply, products, model }，products 金额单位是分。
 * 匿名可用；已登录时 request 拦截器会自动带 buyer token。
 */
export function chatWithAgent({ sessionId, message } = {}) {
  return request.post(
    '/agent/chat',
    { sessionId, message },
    { timeout: 30000 }
  )
}

// ================= 已下线：购买意向（迭代 3 起由订单取代，仅保留兼容） =================
// 注意：该接口不做 mock，迭代 3 已无买家页面调用
export function submitIntent(data) {
  return request.post('/buyer/intent', data)
}
