// 买家端商品图片统一兜底：
// 真实图片优先；空图、加载失败，或回归测试上传的 1x1 / 8x8 纯色测试图
// 均降级为对应品类的真实商品照片，避免被拉伸成整块黑/红棕色。

const PREFIX = '/product-photos/'
const DEFAULT = '/product-placeholder/default.svg'

// 名称关键词优先，让「蓝牙音箱」这类跨分类商品也能匹配到贴合的照片
const NAME_RULES = [
  [/(手机|phone|iphone)/i, 'phone.jpg'],
  [/(音箱|speaker)/i, 'speaker.jpg'],
  [/(耳机|headphone|耳麦)/i, 'headphone.png'],
  [/(T恤|衬衫|衣|裙|服装|风衣|外套)/i, 'clothes.jpg']
]

// 分类 ID：1 服装 / 3 女装 / 4 男装 / 5 手机 / 6 耳机
const CATEGORY_FILES = {
  1: 'clothes.jpg',
  3: 'clothes.jpg',
  4: 'clothes.jpg',
  5: 'phone.jpg',
  6: 'headphone.png'
}

/** 取分类对应的兜底商品照片路径 */
export function getFallbackImage(categoryId, name) {
  const text = String(name || '')
  for (const [pattern, file] of NAME_RULES) {
    if (pattern.test(text)) return PREFIX + file
  }
  return CATEGORY_FILES[String(categoryId)] ? PREFIX + CATEGORY_FILES[String(categoryId)] : DEFAULT
}

// ============ 商品品类缓存 ============
// 首页/详情接口会返回 categoryId，但收藏、购物车、结算、到货提醒接口不带这个字段，
// 导致这些页面只能落到通用占位图。这里把逛过的商品 productId → categoryId 记在本地，
// 缺失时再按需查一次商品详情补全并回写。

const META_KEY = 'shop_product_meta_v1'
const META_MAX = 400

function readMeta() {
  try {
    const raw = JSON.parse(localStorage.getItem(META_KEY) || '{}')
    return raw && typeof raw === 'object' ? raw : {}
  } catch (e) {
    return {}
  }
}

function writeMeta(map) {
  try {
    localStorage.setItem(META_KEY, JSON.stringify(map))
  } catch (e) {
    /* 隐私模式或配额满时忽略，下次仍可现查 */
  }
}

/** 记住商品列表/详情里的品类信息（列表或单个对象都支持） */
export function rememberProductMeta(items) {
  const list = Array.isArray(items) ? items : (items ? [items] : [])
  const meta = readMeta()
  let changed = false
  for (const it of list) {
    if (!it) continue
    const id = it.productId ?? it.id
    const cid = it.categoryId ?? it.category?.id
    if (id == null || cid == null || cid === '') continue
    meta[String(id)] = { categoryId: cid, name: it.name ?? it.productName ?? '' }
    changed = true
  }
  if (!changed) return
  const keys = Object.keys(meta)
  if (keys.length > META_MAX) {
    for (const k of keys.slice(0, keys.length - META_MAX)) delete meta[k]
  }
  writeMeta(meta)
}

/** 同步读取缓存里的 categoryId（列表首屏渲染用） */
export function getCachedCategoryId(productId) {
  if (productId == null) return undefined
  const item = readMeta()[String(productId)]
  return item ? item.categoryId : undefined
}

/** 列表项品类：优先接口自带，其次查本地缓存 */
export function categoryOfItem(item) {
  return item?.categoryId ?? getCachedCategoryId(item?.productId)
}

/**
 * 给缺少 categoryId 的列表项补全品类：
 * 先查本地缓存，缓存没有的调用 fetchDetail(productId) 现查，拿到后写回 item.categoryId 并缓存。
 * 失败（商品已删除、网络抖动）静默忽略，图片保持通用占位。
 */
export async function fillMissingCategory(items, fetchDetail) {
  if (!Array.isArray(items) || items.length === 0) return
  const meta = readMeta()
  const pending = new Map()
  for (const it of items) {
    if (!it || it.productId == null) continue
    if (it.categoryId != null && it.categoryId !== '') continue
    const cached = meta[String(it.productId)]
    if (cached && cached.categoryId != null) {
      it.categoryId = cached.categoryId
      continue
    }
    pending.set(String(it.productId), it)
  }
  if (pending.size === 0 || typeof fetchDetail !== 'function') return
  // 单页最多现查 10 个商品，避免列表很长时刷出大量请求
  await Promise.all([...pending.values()].slice(0, 10).map(async (it) => {
    try {
      const detail = await fetchDetail(it.productId)
      if (detail && detail.categoryId != null && detail.categoryId !== '') {
        it.categoryId = detail.categoryId
        if (!it.name && detail.name) it.name = detail.name
        rememberProductMeta({ id: it.productId, categoryId: detail.categoryId, name: detail.name || it.name })
      }
    } catch (e) {
      /* 商品已下架/删除时忽略 */
    }
  }))
}

/** 拼接真实图片地址；无图片时返回分类兜底照片 */
export function resolveProductImage(url, categoryId, name) {
  const fallback = getFallbackImage(categoryId, name)
  if (!url || !String(url).trim()) return fallback
  const text = String(url).trim()
  if (text.startsWith('http') || text.startsWith('data:')) return text
  return text.startsWith('/') ? text : '/' + text
}

/** 图片加载失败时降级（dataset 防死循环） */
export function handleProductImageError(e, categoryId, name) {
  const fallback = getFallbackImage(categoryId, name)
  const el = e.target
  if (el.dataset.fallbackApplied === '1' || el.getAttribute('src') === fallback) return
  el.dataset.fallbackApplied = '1'
  el.src = fallback
}

/** 极小纯色测试图能正常解码、不会触发 @error，按尺寸识别并降级 */
export function handleProductImageLoad(e, categoryId, name) {
  if (e.target.naturalWidth <= 16 || e.target.naturalHeight <= 16) {
    handleProductImageError(e, categoryId, name)
  }
}
