<template>
  <div class="cart-page">
    <!-- 主头部（公共组件） -->
    <BuyerHeader />

    <!-- 面包屑 -->
    <div class="breadcrumb">
      <router-link to="/buyer/goods">首页</router-link>
      <span class="sep">/</span>
      <span>购物车</span>
    </div>

    <!-- 主体 -->
    <main class="main">
      <div class="cart-card">
        <div class="title-row">
          <h2 class="page-title">我的购物车</h2>
          <span class="page-tip">共 {{ cartList.length }} 条（上限 50 条）</span>
        </div>

        <div v-if="loading" class="state">加载中...</div>

        <div v-else-if="cartList.length === 0" class="state empty">
          <el-empty description="购物车还是空的，去挑几件喜欢的商品吧" />
          <el-button type="danger" @click="router.push('/buyer/goods')">去逛逛</el-button>
        </div>

        <template v-else>
          <!-- 列表表头 -->
          <div class="cart-head">
            <span class="col-check"></span>
            <span class="col-goods">商品</span>
            <span class="col-price">单价</span>
            <span class="col-qty">数量</span>
            <span class="col-subtotal">小计</span>
            <span class="col-op">操作</span>
          </div>

          <!-- 列表行 -->
          <div
            v-for="item in cartList"
            :key="item.cartId || `${item.productId}-${item.skuNo || ''}`"
            class="cart-row"
            :class="{ 'row-off': !item.available }"
          >
            <span class="col-check">
              <!-- 已下架商品禁用勾选，结算时不可提交；勾选态写回服务端（cart.selected） -->
              <el-checkbox
                v-model="item.checked"
                :disabled="!item.available"
                @change="handleCheckChange(item)"
              />
            </span>

            <span class="col-goods">
              <span class="thumb">
                <!-- 购物车接口未强制返回图片，有则展示、无则占位，避免裂图 -->
                <img
                  v-if="coverOf(item)"
                  :src="getImageUrl(coverOf(item), categoryOf(item), item.name)"
                  alt="商品图片"
                  @load="handleImageLoad($event, categoryOf(item), item.name)"
                  @error="handleImageError($event, categoryOf(item), item.name)"
                />
                <span v-else class="thumb-ph">{{ (item.name || '商').slice(0, 1) }}</span>
              </span>
              <span class="goods-text">
                <span class="goods-name" @click="goDetail(item.productId)">{{ item.name }}</span>
                <!-- 迭代5 多规格：同一商品不同规格各占一行，展示规格便于区分 -->
                <span v-if="specOf(item)" class="spec-text">{{ specOf(item) }}</span>
                <span class="tag-row">
                  <el-tag v-if="!item.available" size="small" type="info">已下架</el-tag>
                </span>
              </span>
            </span>

            <span class="col-price">{{ formatMoney(item.price) }}</span>

            <span class="col-qty">
              <el-input-number
                v-model="item.quantity"
                :min="1"
                :max="99"
                :disabled="!item.available"
                size="small"
                @change="handleQuantityChange(item)"
              />
            </span>

            <span class="col-subtotal">{{ formatMoney(item.subtotal) }}</span>

            <span class="col-op">
              <el-button link type="danger" @click="handleRemove(item)">移除</el-button>
            </span>
          </div>

          <!-- 结算栏 -->
          <div class="cart-foot">
            <div class="foot-left">
              <el-button :disabled="!hasChecked || converting" @click="handleToFavorite">
                {{ converting ? '处理中...' : '批量转收藏' }}
              </el-button>
              <span class="checked-tip">已选 {{ checkedList.length }} 件（合计只统计在售商品）</span>
            </div>
            <div class="foot-right">
              <span class="total-label">合计：</span>
              <span class="total-price">{{ formatMoney(checkedAmount) }}</span>
              <button class="checkout-btn" :disabled="!hasChecked" @click="handleCheckout">
                去结算
              </button>
            </div>
          </div>
        </template>
      </div>
    </main>

    <!-- 底部 -->
    <BuyerFooter />
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { resolveProductImage, handleProductImageError, handleProductImageLoad, categoryOfItem, fillMissingCategory } from '@/utils/productImage'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getCartList,
  getProductDetail,
  updateCartQuantity,
  updateCartSelected,
  removeCartItem,
  cartToFavorite
} from '@/api/buyer'
import { formatMoney, formatSpec } from '@/utils/format'
import { saveCheckoutSelection } from '@/utils/cartSession'
import BuyerHeader from '@/components/BuyerHeader.vue'

const router = useRouter()

const loading = ref(false)
const converting = ref(false)
const cartList = ref([])
// 迭代5 A2-5：Web 车对应的 ACP cart_id（cart_ 开头），结算时只持久化它
const acpCartId = ref('')

// 已勾选且在售的条目（已下架不可勾选，天然被排除）
const checkedList = computed(() => cartList.value.filter(item => item.checked && item.available))
const hasChecked = computed(() => checkedList.value.length > 0)

// 规格文案（单规格行为空串）；页面用它展示规格、判断是否多规格行
function specOf(item) {
  return formatSpec(item?.specJson)
}

// 合计只累加在售且已勾选的商品（与后端 totalAmount 口径一致）
const checkedAmount = computed(() => {
  const sum = checkedList.value.reduce((acc, item) => {
    return acc + Number(item.price || 0) * Number(item.quantity || 0)
  }, 0)
  return sum.toFixed(2)
})

// 兼容后端可能的不同图片字段命名
function coverOf(item) {
  return item?.image || item?.mainImage || item?.imageUrl || item?.cover || ''
}

// 购物车接口不返回 categoryId：先取接口自带/本地缓存，缺失的由 fillMissingCategory 现查补全
function categoryOf(item) {
  return categoryOfItem(item)
}

function getImageUrl(url, categoryId, name) {
  return resolveProductImage(url, categoryId, name)
}
function handleImageError(e, categoryId, name) {
  handleProductImageError(e, categoryId, name)
}
function handleImageLoad(e, categoryId, name) {
  handleProductImageLoad(e, categoryId, name)
}

// 加载购物车：补齐勾选态、缺货标红态与本地小计
async function loadCart() {
  loading.value = true
  try {
    const res = await getCartList()
    const list = res?.list || []
    // acpCartId 可能在响应顶层，也可能挂在每行上（后端两种都给，这里都兜住）
    acpCartId.value = res?.acpCartId || list[0]?.acpCartId || ''
    cartList.value = list.map(item => ({
      ...item,
      // 勾选态以服务端 cart.selected 为准（后端一直有这个字段，之前前端没用）；
      // 老数据 selected 可能缺失，退化按「在售即可勾选」
      checked: item.selected === undefined || item.selected === null
        ? !!item.available
        : !!item.selected,
      subtotal: item.subtotal ?? (Number(item.price || 0) * Number(item.quantity || 0)).toFixed(2)
    }))
    // 补全缺失的品类，让兜底图能匹配到对应品类的真实照片
    fillMissingCategory(cartList.value, getProductDetail)
  } catch (e) {
    ElMessage.error(e.message || '获取购物车失败')
    cartList.value = []
  } finally {
    loading.value = false
  }
}

// 修改数量：成功后本地重算小计，失败回滚到服务端数据
// ⚠️ 后端购物车条目以 productId + skuNo 定位（不是 cartId）；多规格必须带 skuNo
async function handleQuantityChange(item) {
  const target = Number(item.quantity)
  try {
    await updateCartQuantity(item.productId, target, item.skuNo)
    item.subtotal = (Number(item.price || 0) * target).toFixed(2)
  } catch (e) {
    ElMessage.error(e.message || '修改数量失败')
    await loadCart()
  }
}

// 勾选变化：写回服务端，失败回滚 UI（避免页面显示"已选"但后端没记住）
async function handleCheckChange(item) {
  const target = !!item.checked
  try {
    await updateCartSelected(item.productId, target, item.skuNo)
  } catch (e) {
    item.checked = !target
    ElMessage.error(e.message || '更新勾选状态失败')
  }
}

// 移除单条（后端以 productId + skuNo 定位，只移除当前规格）
async function handleRemove(item) {
  try {
    await removeCartItem(item.productId, item.skuNo)
    ElMessage.success('已移除该商品')
    await loadCart()
  } catch (e) {
    ElMessage.error(e.message || '移除失败')
  }
}

// 批量转收藏（B.2-4）：后端按商品ID处理
async function handleToFavorite() {
  // 同一商品不同规格在车里是多行，转收藏按商品维度去重
  const ids = [...new Set(checkedList.value.map(item => item.productId))]
  if (ids.length === 0) return ElMessage.warning('请先勾选要转收藏的商品')

  try {
    await ElMessageBox.confirm(
      `将选中的 ${ids.length} 件商品转为收藏？转换成功后这些商品会从购物车移除。`,
      '批量转收藏',
      { confirmButtonText: '确定', cancelButtonText: '取消', type: 'warning' }
    )
  } catch (e) {
    return // 用户取消
  }

  converting.value = true
  try {
    const res = await cartToFavorite(ids)
    const count = res?.converted ?? ids.length
    ElMessage.success(`已转收藏 ${count} 件商品`)
    await loadCart()
  } catch (e) {
    ElMessage.error(e.message || '转收藏失败')
    // 收藏已达 200 条上限等情况，刷新保持与后端一致
    if (e.code === 40931) await loadCart()
  } finally {
    converting.value = false
  }
}

// 结算（C.2-02 / A2-5）：先跳「确认订单」页选收货地址，再完成库存校验 + 建单
// 前端只持久化 acpCartId；勾选态已经在服务端 cart.selected 里，不再随 query 传商品列表
function handleCheckout() {
  const ids = checkedList.value.map(item => item.productId)
  if (ids.length === 0) return ElMessage.warning('请先勾选要结算的商品')

  // 多规格限制：后端 Web 下单接口目前只收 productId，按 SKU 扣库存未实现；
  // 多规格商品先拦在购物车，避免按商品级价格/库存下错单（可走「加购 → 智能体结算」）。
  if (checkedList.value.some(item => specOf(item))) {
    return ElMessage.warning(
      '多规格商品暂不支持网页结算（后端按 SKU 下单未开放），请取消勾选该商品后再结算，或改用智能体结算'
    )
  }

  saveCheckoutSelection({ cartId: acpCartId.value })
  router.push('/buyer/checkout')
}

function goDetail(productId) {
  router.push(`/buyer/goods/detail/${productId}`)
}

onMounted(() => {
  loadCart()
})
</script>

<style scoped>
.cart-page {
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
  flex: 1; max-width: 1200px; width: 100%; margin: 0 auto; padding: 0 20px 40px;
  box-sizing: border-box;
}
.cart-card { background: #fff; padding: 30px 40px; min-height: 500px; }

.title-row { display: flex; align-items: baseline; justify-content: space-between; margin-bottom: 24px; }
.page-title { font-size: 20px; margin: 0; font-weight: 500; }
.page-tip { font-size: 12px; color: #999; }

.state { text-align: center; padding: 60px 0; color: #999; }
.empty { display: flex; flex-direction: column; align-items: center; gap: 20px; }

/* 列表：表头 + 行 */
.cart-head, .cart-row {
  display: flex; align-items: center; gap: 12px;
}
.cart-head {
  font-size: 13px; color: #999; padding: 0 0 12px; border-bottom: 1px solid #f0f0f0;
}
.cart-row {
  padding: 18px 0; border-bottom: 1px solid #f5f5f5; font-size: 14px;
}
.cart-row.row-off { color: #bbb; }

.col-check { width: 32px; flex: 0 0 32px; display: flex; align-items: center; }
.col-goods { flex: 1; display: flex; align-items: center; gap: 14px; min-width: 0; }
.col-price { width: 110px; flex: 0 0 110px; }
.col-qty { width: 140px; flex: 0 0 140px; }
.col-subtotal { width: 110px; flex: 0 0 110px; color: #e60012; font-weight: 500; }
/* 表头「小计」保持浅灰，避免整行表头被价格色抢掉 */
.cart-head .col-subtotal { color: #999; font-weight: normal; }
.col-op { width: 70px; flex: 0 0 70px; text-align: right; }

.thumb {
  width: 80px; height: 80px; flex: 0 0 80px; background: #fafafa;
  display: flex; align-items: center; justify-content: center;
}
.thumb img { width: 100%; height: 100%; object-fit: contain; }
.thumb-ph { color: #ccc; font-size: 24px; }
.goods-text { display: flex; flex-direction: column; gap: 8px; min-width: 0; }
.goods-name {
  font-size: 15px; color: #333; cursor: pointer;
  overflow: hidden; text-overflow: ellipsis; display: -webkit-box;
  -webkit-line-clamp: 2; line-clamp: 2; -webkit-box-orient: vertical;
}
.goods-name:hover { color: #e60012; }
.spec-text { font-size: 12px; color: #999; line-height: 1.4; }
.tag-row { display: flex; align-items: center; gap: 10px; }

/* 结算栏 */
.cart-foot {
  display: flex; align-items: center; justify-content: space-between;
  padding: 24px 0 0; margin-top: 10px;
}
.foot-left { display: flex; align-items: center; gap: 16px; }
.checked-tip { font-size: 13px; color: #999; }
.foot-right { display: flex; align-items: center; gap: 14px; }
.total-label { font-size: 14px; color: #666; }
.total-price { font-size: 26px; color: #e60012; font-weight: bold; }
.checkout-btn {
  width: 140px; height: 46px; border: none; background: #e60012; color: #fff;
  font-size: 16px; cursor: pointer; transition: background 0.2s;
}
.checkout-btn:hover:not(:disabled) { background: #c5000f; }
.checkout-btn:disabled { background: #ccc; cursor: not-allowed; }

/* 底部 */
</style>
