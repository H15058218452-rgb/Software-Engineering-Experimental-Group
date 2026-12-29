// 买家端商品图片统一兜底：
// 真实图片优先；空图、加载失败，或回归测试上传的 1x1 / 8x8 纯色测试图
// 均降级为对应分类的商品示意图，避免被拉伸成整块黑/红棕色。

const PREFIX = '/product-placeholder/'
const DEFAULT = 'default.svg'

// 名称关键词优先，让「蓝牙音箱」这类跨分类商品也能匹配到贴合的示意图
const NAME_RULES = [
  [/(手机|phone|iphone)/i, 'phone.svg'],
  [/(音箱|speaker)/i, 'speaker.svg'],
  [/(耳机|headphone|耳麦)/i, 'headphone.svg'],
  [/(T恤|衬衫|衣|裙|服装|风衣|外套)/i, 'clothes.svg']
]

// 分类 ID：1 服装 / 3 女装 / 4 男装 / 5 手机 / 6 耳机
const CATEGORY_FILES = {
  1: 'clothes.svg',
  3: 'clothes.svg',
  4: 'clothes.svg',
  5: 'phone.svg',
  6: 'headphone.svg'
}

/** 取分类对应的默认商品示意图路径 */
export function getFallbackImage(categoryId, name) {
  const text = String(name || '')
  for (const [pattern, file] of NAME_RULES) {
    if (pattern.test(text)) return PREFIX + file
  }
  return PREFIX + (CATEGORY_FILES[String(categoryId)] || DEFAULT)
}

/** 拼接真实图片地址；无图片时返回分类默认示意图 */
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
