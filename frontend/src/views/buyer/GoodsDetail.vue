<template>
  <div class="goods-page">
    <!-- 主头部（公共组件） -->
    <BuyerHeader />

    <!-- 面包屑 -->
    <div class="breadcrumb">
      <router-link to="/buyer/goods">首页</router-link>
      <span class="sep">/</span>
      <span>商品详情</span>
    </div>

    <!-- 主体 -->
    <main class="main">
      <div v-if="loading" class="state">加载中...</div>
      <div v-else-if="error" class="state error">{{ error }}</div>
      <div v-else-if="!product" class="state">商品不存在或已删除</div>

      <div v-else class="detail-card">
        <div class="detail-card-body">
          <!-- 左：商品图库（轮播） -->
          <div class="product-gallery">
            <el-carousel v-if="product.images && product.images.length > 0" height="460px" :autoplay="false">
              <el-carousel-item v-for="(img, index) in product.images" :key="index">
                <div class="carousel-img-wrap">
                  <img
                    :src="getImageUrl(img, product.categoryId, product.name)"
                    alt="商品图片"
                    @load="handleImageLoad($event, product.categoryId, product.name)"
                    @error="handleImageError($event, product.categoryId, product.name)"
                  />
                </div>
              </el-carousel-item>
            </el-carousel>
            <!-- 没有图时显示分类商品示意图 -->
            <div v-else class="carousel-img-wrap">
              <img :src="getImageUrl('', product.categoryId, product.name)" alt="商品图片" />
            </div>
          </div>

          <!-- 右：商品信息 -->
          <div class="product-info">
            <h1 class="product-name">{{ product.name }}</h1>
            <div class="product-price">{{ displayPrice }}</div>

            <div class="product-meta">
              <span class="meta-item">分类：{{ product.categoryName || '未分类' }}</span>
              <span class="meta-item">库存：{{ displayStock }} 件</span>
              <span class="meta-item">状态：{{ getStatusText(product.status) }}</span>
            </div>

            <!-- 迭代5 多规格：商品详情返回 skus 时按规格选择，加购必须带 skuNo；单规格不展示此区域 -->
            <div v-if="hasSpecs" class="spec-row">
              <span class="qty-label">规格</span>
              <div class="spec-options">
                <button
                  v-for="s in product.skus"
                  :key="s.skuNo"
                  type="button"
                  class="spec-option"
                  :class="{ active: selectedSkuNo === s.skuNo, 'is-soldout': Number(s.stock) <= 0 }"
                  :title="Number(s.stock) <= 0 ? '该规格缺货，选中后可订阅到货提醒' : ''"
                  @click="selectSku(s)"
                >
                  {{ formatSpec(s.specJson) || s.skuNo }}
                  <span v-if="Number(s.stock) <= 0" class="spec-soldout">缺货</span>
                </button>
              </div>
            </div>

            <!-- 异常提示（商品状态已收敛为在售 / 已下架两态） -->
            <div v-if="!isOnSale" class="tips error-tip">
              商品已下架，暂时无法购买
            </div>
            <div v-else-if="hasSpecs && !selectedSku" class="tips spec-tip">
              请先选择商品规格
            </div>
            <div v-else-if="Number(displayStock) <= 0" class="tips error-tip">
              该规格已售罄
            </div>

            <!-- 迭代6 选题4：按当前规格展示到货提醒 / 已订阅 / 已到货 -->
            <!-- 多规格未选时整块不展示；单规格可直接对唯一 SKU 订阅 -->
            <div v-if="showNotifyArea" class="notify-row">
              <!-- 已到货：有库存可直接买；若补货后再次缺货，提供「重新提醒」 -->
              <template v-if="notifyStatus === 1">
                <span class="arrived-badge">已到货</span>
                <span v-if="currentStock > 0" class="notify-hint">该规格已补货，可以直接加入购物车</span>
                <template v-else>
                  <span class="notify-hint">当前再次缺货，可重新订阅到货提醒</span>
                  <button
                    type="button"
                    class="notify-btn"
                    :disabled="notifySubmitting"
                    @click="handleSubscribeNotify()"
                  >
                    {{ notifySubmitting ? '提交中...' : '重新提醒' }}
                  </button>
                </template>
              </template>

              <!-- 当前缺货 -->
              <template v-else-if="currentStock <= 0">
                <template v-if="notifyState && notifyState.subscribed">
                  <span class="subscribed-tag">已订阅到货提醒</span>
                  <span class="notify-hint">卖家补货后会在这里显示「已到货」</span>
                  <button
                    type="button"
                    class="notify-link"
                    :disabled="notifySubmitting"
                    @click="handleCancelNotify"
                  >
                    取消提醒
                  </button>
                </template>
                <template v-else>
                  <button
                    type="button"
                    class="notify-btn"
                    :disabled="notifySubmitting"
                    @click="handleSubscribeNotify()"
                  >
                    {{ notifySubmitting ? '提交中...' : '到货提醒' }}
                  </button>
                  <span class="notify-hint">该规格暂时缺货，订阅后补货会提示「已到货」</span>
                </template>
              </template>
            </div>

            <!-- 购买数量（同款可买多件，单条上限 99 件） -->
            <div class="qty-row">
              <span class="qty-label">数量</span>
              <el-input-number
                v-model="quantity"
                :min="1"
                :max="maxQuantity"
                :disabled="!canBuy"
                size="default"
              />
              <span class="qty-tip">单次最多 {{ maxQuantity }} 件，加入购物车后可再修改</span>
            </div>

            <!-- 操作区：详情页只做「加入购物车」，不提供立即购买旁路 -->
            <div class="btn-row">
              <button class="buy-btn" :disabled="!canBuy || adding" @click="handleAddCart">
                {{ addBtnText }}
              </button>
              <button
                class="fav-btn"
                :class="{ 'is-fav': isFavorited }"
                @click="handleFavorite"
              >
                {{ isFavorited ? '已收藏' : '收藏' }}
              </button>
            </div>
          </div>
        </div>
      </div>
    </main>

    <!-- 商品图文详情（富文本） -->
    <section v-if="product && product.description" class="detail-section">
      <div class="detail-tabs">
        <span class="tab active">商品详情</span>
      </div>
      <div class="detail-content">
        <!-- 注意：v-html 渲染富文本 -->
        <div class="rich-text" v-html="product.description"></div>
      </div>
    </section>

    <!-- 底部 -->
    <BuyerFooter />
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { resolveProductImage, handleProductImageError, handleProductImageLoad, rememberProductMeta } from '@/utils/productImage'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getProductDetail,
  addToCart,
  addFavorite,
  removeFavorite,
  getFavoriteList,
  checkStockNotify,
  subscribeStockNotify,
  cancelStockNotify
} from '@/api/buyer'
import { STORAGE_KEYS } from '@/constants/storageKeys'
import { formatMoney, formatSpec } from '@/utils/format'
import { pushPendingCart } from '@/utils/pendingCart'
import BuyerHeader from '@/components/BuyerHeader.vue'

const route = useRoute()
const router = useRouter()

const productId = route.params.id
const product = ref(null)
const loading = ref(false)
const error = ref('')

const quantity = ref(1)
const adding = ref(false)
const isFavorited = ref(false)

// 迭代6 选题4：到货提醒状态
// notifyState 来自 GET /buyer/stock-notifies/check：{ subscribed, status(0待到货/1已到货), statusText, stock, arrivedAt }
const notifyState = ref(null)
const notifySubmitting = ref(false)
// 请求序号：快速切换规格时丢弃过期响应，避免状态串到别的规格上
let notifyReqSeq = 0

const isLoggedIn = computed(() => !!localStorage.getItem(STORAGE_KEYS.BUYER_TOKEN))

// 商品是否在售：迭代 3 起只有「在售 / 已下架」两态，0 = 在售
const isOnSale = computed(() => Number(product.value?.status) === 0)

// 迭代5 多规格：后端对「多规格商品」返回 skus（单规格默认 SKU 返回空数组）
const hasSpecs = computed(
  () => Array.isArray(product.value?.skus) && product.value.skus.length > 0
)
// 当前选中的 SKU 编码；多规格商品必须选择后才能加购（后端不传会返回 40001）
const selectedSkuNo = ref('')
const selectedSku = computed(() => {
  if (!hasSpecs.value || !selectedSkuNo.value) return null
  return product.value.skus.find(s => s.skuNo === selectedSkuNo.value) || null
})

// 价格：选中规格后显示该规格价格；未选时显示多规格起价
const displayPrice = computed(() => {
  if (selectedSku.value) return formatMoney(selectedSku.value.price)
  if (hasSpecs.value) {
    const prices = product.value.skus
      .map(s => Number(s.price))
      .filter(n => Number.isFinite(n))
    return prices.length ? `${formatMoney(Math.min(...prices))} 起` : formatMoney(product.value?.price)
  }
  return formatMoney(product.value?.price)
})

// 库存：选中规格后显示该规格库存；未选时显示多规格合计库存
const displayStock = computed(() => {
  if (selectedSku.value) return Number(selectedSku.value.stock ?? 0)
  if (hasSpecs.value) {
    return product.value.skus.reduce((sum, s) => sum + Number(s.stock || 0), 0)
  }
  return Number(product.value?.stock ?? 0)
})

// 判断是否能购买：在售且（多规格已选规格 / 单规格商品库存 > 0）
const canBuy = computed(() => {
  if (!isOnSale.value) return false
  if (hasSpecs.value) return !!selectedSku.value && Number(selectedSku.value.stock || 0) > 0
  return Number(product.value?.stock) > 0
})

// 可购数量上限：当前规格库存（单规格取商品库存）与单条 99 件取小
const maxQuantity = computed(() => {
  const stock = hasSpecs.value
    ? (selectedSku.value ? Number(selectedSku.value.stock || 0) : 1)
    : Number(product.value?.stock ?? 1)
  return Math.max(1, Math.min(99, stock > 0 ? stock : 1))
})

const addBtnText = computed(() => {
  if (adding.value) return '加入中...'
  if (!isOnSale.value) return '已下架'
  if (hasSpecs.value && !selectedSku.value) return '请选择规格'
  if (Number(displayStock.value) <= 0) return '已售罄'
  return '加入购物车'
})

// 当前选中规格库存（未选规格的多规格商品在展示提醒区前已被拦截）
const currentStock = computed(() => Number(displayStock.value || 0))

// 到货提醒状态：null 未查询，0 待到货，1 已到货
const notifyStatus = computed(() => (notifyState.value ? notifyState.value.status : null))

// 是否展示到货提醒区域：在售 &&（单规格或已选规格）&&（缺货 或 已到货）
const showNotifyArea = computed(() => {
  if (!product.value || !isOnSale.value) return false
  if (hasSpecs.value && !selectedSkuNo.value) return false
  if (notifyStatus.value === 1) return true
  return currentStock.value <= 0
})

// 选择规格：切换后如果数量超过该规格库存，自动收敛到上限。
// 迭代6：缺货规格也允许选中（选中后用于订阅到货提醒，加购仍由 canBuy 拦截）。
function selectSku(sku) {
  if (!sku?.skuNo || selectedSkuNo.value === sku.skuNo) return
  selectedSkuNo.value = sku.skuNo
  if (quantity.value > maxQuantity.value) quantity.value = maxQuantity.value
  // 规格切换后订阅状态按规格独立，先清空再按新规格查一次
  notifyState.value = null
  loadNotifyState()
}

// 状态映射：两态口径
function getStatusText(status) {
  return Number(status) === 0 ? '在售' : '已下架'
}

// 处理图片：真实图片优先，空图/坏图/测试色块降级分类示意图
function getImageUrl(url, categoryId, name) {
  return resolveProductImage(url, categoryId, name)
}
function handleImageError(e, categoryId, name) {
  handleProductImageError(e, categoryId, name)
}
function handleImageLoad(e, categoryId, name) {
  handleProductImageLoad(e, categoryId, name)
}

async function loadDetail() {
  if (!productId) return router.push('/buyer/goods')
  loading.value = true
  error.value = ''
  try {
    // 请求详情
    const res = await getProductDetail(productId)
    product.value = res
    // 记住商品品类，供收藏/购物车等不返回 categoryId 的接口兜底用
    rememberProductMeta(res)
    // 兼容后端可能的图片字段
    if (!product.value.images && product.value.imageUrl) {
      product.value.images = [product.value.imageUrl]
    }
    // 详情就绪后按当前规格查一次订阅状态（多规格未选时不发请求）
    notifyState.value = null
    loadNotifyState()
  } catch (e) {
    error.value = e.message || '加载失败'
  } finally {
    loading.value = false
  }
}

// 查询当前商品是否已被收藏。
// 对齐后端契约：收藏上限 200 条，但分页接口 pageSize 上限 100，所以按每页 100 最多翻 2 页
async function loadFavoriteState() {
  if (!isLoggedIn.value || !productId) return
  try {
    for (let page = 1; page <= 2; page++) {
      const res = await getFavoriteList({ page, size: 100 })
      const list = res?.list || []
      if (list.some(item => String(item.productId) === String(productId))) {
        isFavorited.value = true
        return
      }
      // 当前页不足 100 条，说明已经翻完
      if (list.length < 100) break
    }
    isFavorited.value = false
  } catch (e) {
    /* 收藏状态查询失败不影响主流程，静默处理 */
  }
}

// 未登录统一引导登录，并记住回跳页面
function redirectToLogin() {
  router.push({ path: '/buyer/login', query: { redirect: route.fullPath } })
}

// ================= 迭代6 选题4：到货提醒 =================
// 查询当前规格订阅状态；未登录不调用（点击按钮时再引导登录）
async function loadNotifyState() {
  const seq = ++notifyReqSeq
  if (!isLoggedIn.value || !product.value || !isOnSale.value) {
    notifyState.value = null
    return
  }
  if (hasSpecs.value && !selectedSkuNo.value) {
    notifyState.value = null
    return
  }
  try {
    const skuNo = hasSpecs.value ? selectedSkuNo.value : ''
    const res = await checkStockNotify(productId, skuNo)
    if (seq !== notifyReqSeq) return
    notifyState.value = res || null
  } catch (e) {
    // 订阅状态查询失败不影响详情主流程，按未订阅展示
    if (seq === notifyReqSeq) notifyState.value = null
  }
}

// 当前规格对应的 skuNo（单规格留空，由后端解析唯一 SKU）
function currentSkuNo() {
  return hasSpecs.value ? selectedSkuNo.value : ''
}

// 订阅到货提醒 / 重新提醒
async function handleSubscribeNotify() {
  if (notifySubmitting.value) return
  if (!isLoggedIn.value) {
    ElMessage.warning('请先登录后再订阅到货提醒')
    redirectToLogin()
    return
  }
  if (hasSpecs.value && !selectedSkuNo.value) {
    ElMessage.warning('请先选择商品规格')
    return
  }
  notifySubmitting.value = true
  try {
    await subscribeStockNotify(productId, currentSkuNo())
    ElMessage.success('已订阅到货提醒，卖家补货后会显示「已到货」')
    await loadNotifyState()
  } catch (e) {
    // 40001 有库存/请指定规格、40401 规格不存在等：直接展示后端 message
    ElMessage.error(e.message || '订阅到货提醒失败')
    // 库存或规格可能已变化，重新核对一次状态
    loadNotifyState()
  } finally {
    notifySubmitting.value = false
  }
}

// 取消到货提醒（二次确认）
async function handleCancelNotify() {
  if (notifySubmitting.value) return
  try {
    await ElMessageBox.confirm('确定取消该规格的到货提醒吗？取消后卖家补货将不再提示。', '取消提醒', {
      confirmButtonText: '确定取消',
      cancelButtonText: '再想想',
      type: 'warning'
    })
  } catch {
    return
  }
  notifySubmitting.value = true
  try {
    await cancelStockNotify(productId, currentSkuNo())
    ElMessage.success('已取消到货提醒')
    await loadNotifyState()
  } catch (e) {
    ElMessage.error(e.message || '取消到货提醒失败')
    loadNotifyState()
  } finally {
    notifySubmitting.value = false
  }
}

// 加入购物车
async function handleAddCart() {
  if (!canBuy.value || adding.value) return

  // 多规格商品必须先选规格；单规格不传 skuNo，由后端自动选唯一 SKU
  const skuNo = selectedSkuNo.value || ''
  if (hasSpecs.value && !skuNo) {
    ElMessage.warning('请先选择商品规格')
    return
  }

  // 1. 未登录：先存临时加购，登录成功后自动恢复（B.2-2 组内拟定）
  if (!isLoggedIn.value) {
    const result = pushPendingCart(productId, quantity.value, skuNo)
    if (!result.ok) return ElMessage.warning(result.reason)
    ElMessage.warning('请先登录，登录后将自动把该商品加入购物车')
    redirectToLogin()
    return
  }

  // 2. 已登录：直接加购
  adding.value = true
  try {
    await addToCart(productId, quantity.value, skuNo)
    ElMessage.success('已加入购物车')
  } catch (e) {
    ElMessage.error(e.message || '加入购物车失败')
    // 40001 规格不合法/已下架，重新拉详情让用户重选规格
    if (e.code === 40001) {
      selectedSkuNo.value = ''
      loadDetail()
    }
    // 数量超限 / 购物车已满 / 商品已下架，刷新详情保证展示的是最新状态
    if ([40931, 40932, 40926].includes(e.code)) loadDetail()
  } finally {
    adding.value = false
  }
}

// 收藏 / 取消收藏
async function handleFavorite() {
  if (!isLoggedIn.value) {
    ElMessage.warning('请先登录后再收藏')
    return redirectToLogin()
  }
  try {
    if (isFavorited.value) {
      await removeFavorite(productId)
      isFavorited.value = false
      ElMessage.success('已取消收藏')
    } else {
      await addFavorite(productId)
      isFavorited.value = true
      ElMessage.success('收藏成功')
    }
  } catch (e) {
    if (e.code === 40931) {
      ElMessage.warning('收藏已达 200 条上限，请先到「我的收藏」清理后再收藏')
    } else {
      ElMessage.error(e.message || '操作失败，请重试')
    }
  }
}

onMounted(() => {
  loadDetail()
  loadFavoriteState()
})
</script>

<style scoped>
.goods-page {
  min-height: 100vh; display: flex; flex-direction: column;
  background: #f5f5f5; font-family: -apple-system, BlinkMacSystemFont, 'PingFang SC', sans-serif;
  color: #333;
}

/* 面包屑 */
.breadcrumb {
  max-width: 1200px; width: 100%; margin: 0 auto; padding: 16px 20px;
  font-size: 13px; color: #999; box-sizing: border-box;
}
.breadcrumb a { color: #666; text-decoration: none; }
.breadcrumb a:hover { color: #e60012; }
.sep { margin: 0 6px; }

/* 主体 */
.main {
  max-width: 1200px; width: 100%; margin: 0 auto; padding: 0 20px 40px; box-sizing: border-box;
}
.state { text-align: center; color: #999; padding: 80px 0; font-size: 16px; }
.state.error { color: #e60012; }

/* 详情卡片 */
.detail-card { background: #fff; }
.detail-card-body { display: flex; gap: 60px; padding: 40px; }

/* 左侧图库 */
.product-gallery { flex: 0 0 460px; width: 460px; background: #fafafa; }
.carousel-img-wrap { width: 100%; height: 100%; display: flex; justify-content: center; align-items: center; }
.carousel-img-wrap img { width: 100%; height: 100%; object-fit: contain; }
/* 覆盖 Element 轮播图默认样式 */
:deep(.el-carousel__container) { height: 460px !important; }

/* 右侧信息 */
.product-info { flex: 1; display: flex; flex-direction: column; text-align: left; }
.product-name { font-size: 24px; font-weight: 500; margin: 0 0 20px; line-height: 1.4; }
.product-price { font-size: 32px; color: #e60012; font-weight: bold; margin-bottom: 20px; }
.product-meta {
  display: flex; gap: 20px; font-size: 14px; color: #666; margin-bottom: 20px;
  padding-bottom: 20px; border-bottom: 1px solid #f0f0f0;
}
.tips { font-size: 14px; color: #e60012; margin-bottom: 16px; background: #fff0f0; padding: 10px; }

/* 规格选择（迭代5 多规格） */
.spec-row { display: flex; align-items: flex-start; gap: 12px; margin-bottom: 20px; }
.spec-row .qty-label { line-height: 34px; }
.spec-options { display: flex; flex-wrap: wrap; gap: 10px; }
.spec-option {
  display: inline-flex; align-items: center; gap: 4px;
  padding: 8px 14px; font-size: 13px; color: #333;
  background: #fff; border: 1px solid #ddd; border-radius: 2px;
  cursor: pointer; transition: all 0.15s;
}
.spec-option:hover:not(:disabled) { border-color: #e60012; color: #e60012; }
.spec-option.active { border-color: #e60012; color: #e60012; background: #fff5f5; }
.spec-option.is-soldout { color: #999; background: #f7f7f7; border-color: #eee; }
/* 迭代6：缺货规格允许选中（用于订阅到货提醒），选中态照常高亮 */
.spec-option.is-soldout.active { border-color: #e60012; color: #e60012; background: #fff5f5; }
.spec-soldout { font-size: 11px; color: #999; }
.tips.spec-tip { color: #999; background: #f7f7f7; }

/* 迭代6：到货提醒区域 */
.notify-row {
  display: flex; align-items: center; flex-wrap: wrap; gap: 10px;
  margin-bottom: 16px; padding: 10px 12px; font-size: 13px;
  background: #fff8f0; border: 1px solid #ffe2c2; border-radius: 2px;
}
.arrived-badge {
  display: inline-block; padding: 2px 10px; background: #e60012; color: #fff;
  font-size: 12px; font-weight: 500; border-radius: 2px;
}
.subscribed-tag { color: #e60012; font-weight: 500; }
.notify-hint { color: #999; font-size: 12px; }
.notify-btn {
  padding: 7px 16px; border: 1px solid #e60012; background: #fff; color: #e60012;
  font-size: 13px; cursor: pointer; border-radius: 2px; transition: all 0.15s;
}
.notify-btn:hover:not(:disabled) { background: #e60012; color: #fff; }
.notify-btn:disabled { opacity: 0.6; cursor: not-allowed; }
.notify-link {
  border: none; background: none; color: #999; font-size: 12px;
  cursor: pointer; text-decoration: underline; padding: 0;
}
.notify-link:hover:not(:disabled) { color: #e60012; }
.notify-link:disabled { opacity: 0.6; cursor: not-allowed; }

/* 数量选择 */
.qty-row { display: flex; align-items: center; gap: 12px; margin-bottom: 20px; }
.qty-label { font-size: 14px; color: #666; }
.qty-tip { font-size: 12px; color: #999; }

/* 操作按钮 */
.btn-row { display: flex; gap: 12px; margin-top: auto; }
.buy-btn {
  width: 200px; height: 50px; border: none; background: #e60012; color: #fff;
  font-size: 16px; cursor: pointer; transition: background 0.2s;
}
.buy-btn:hover:not(:disabled) { background: #c5000f; }
.buy-btn:disabled { background: #ccc; cursor: not-allowed; }
.fav-btn {
  width: 140px; height: 50px; border: 1px solid #ddd; background: #fff; color: #333;
  font-size: 16px; cursor: pointer; transition: all 0.2s;
}
.fav-btn:hover, .fav-btn.is-fav { border-color: #e60012; color: #e60012; }

/* 图文详情 */
.detail-section {
  max-width: 1200px; width: 100%; margin: 0 auto 60px; padding: 0 20px; box-sizing: border-box;
}
.detail-tabs { background: #fff; padding: 0 40px; }
.tab {
  display: inline-block; padding: 18px 0; font-size: 16px;
  color: #333; border-bottom: 2px solid #e60012; font-weight: 500;
}
.detail-content { background: #fff; padding: 30px 40px 40px; }
.rich-text { font-size: 14px; color: #333; line-height: 1.8; }
/* 让富文本里的图片自适应宽度 */
.rich-text :deep(img) { max-width: 100%; height: auto; display: block; margin: 10px 0; }

/* 底部 */
</style>
