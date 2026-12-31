<template>
  <div class="notify-page">
    <!-- 主头部（公共组件） -->
    <BuyerHeader />

    <!-- 面包屑 -->
    <div class="breadcrumb">
      <router-link to="/buyer/goods">首页</router-link>
      <span class="sep">/</span>
      <span>我的到货提醒</span>
    </div>

    <!-- 主体 -->
    <main class="main">
      <div class="head-row">
        <h2 class="page-title">我的到货提醒</h2>
        <span class="page-tip">缺货商品补货后会在这里显示「已到货」</span>
      </div>

      <!-- 状态筛选：全部 / 待到货(0) / 已到货(1) -->
      <div class="tabs-row">
        <button
          v-for="tab in statusTabs"
          :key="tab.label"
          type="button"
          class="status-tab"
          :class="{ active: query.status === tab.value }"
          @click="switchStatus(tab.value)"
        >
          {{ tab.label }}
        </button>
      </div>

      <div v-if="loading" class="state">加载中...</div>

      <div v-else-if="list.length === 0" class="state empty">
        <el-empty :description="emptyText" />
        <el-button type="danger" @click="router.push('/buyer/goods')">去逛逛</el-button>
      </div>

      <template v-else>
        <div class="notify-list">
          <div
            v-for="item in list"
            :key="itemKey(item)"
            class="notify-item"
            :class="{ 'is-off': isDeleted(item) }"
          >
            <!-- 商品图 -->
            <div class="item-image" @click="goDetail(item)">
              <img
                v-if="item.imageUrl"
                :src="getImageUrl(item.imageUrl, categoryOf(item), item.productName)"
                alt="商品图片"
                @load="handleImageLoad($event, categoryOf(item), item.productName)"
                @error="handleImageError($event, categoryOf(item), item.productName)"
              />
              <span v-else class="item-image-ph">{{ (item.productName || '商').slice(0, 1) }}</span>
            </div>

            <!-- 商品信息 -->
            <div class="item-main">
              <div class="item-title-row">
                <h3
                  class="item-name"
                  :class="{ clickable: !isDeleted(item) }"
                  @click="goDetail(item)"
                >
                  {{ item.productName || '商品已删除' }}
                </h3>
                <span class="status-tag" :class="item.status === 1 ? 'arrived' : 'waiting'">
                  {{ item.statusText || (item.status === 1 ? '已到货' : '待到货') }}
                </span>
              </div>
              <!-- specText 由后端拼好（如「颜色: 蓝色」）；为空即无规格信息的单规格商品 -->
              <div class="item-spec">
                <template v-if="item.specText">规格：{{ item.specText }}</template>
                <template v-else>单规格</template>
              </div>
              <div class="item-price-row">
                <span class="item-price">{{ moneyText(item.price) }}</span>
                <span v-if="item.stock > 0" class="item-stock">库存 {{ item.stock }} 件</span>
                <span v-else class="item-stock">暂时缺货</span>
              </div>
            </div>

            <!-- 时间 -->
            <div class="item-time">
              <div class="time-line">
                <span class="time-label">订阅时间</span>
                <span>{{ item.subscribedAt ? formatTime(item.subscribedAt) : '—' }}</span>
              </div>
              <div class="time-line">
                <span class="time-label">到货时间</span>
                <span :class="{ 'arrived-time': item.status === 1 && item.arrivedAt }">
                  {{ item.arrivedAt ? formatTime(item.arrivedAt) : '—' }}
                </span>
              </div>
            </div>

            <!-- 操作 -->
            <div class="item-op">
              <el-button size="small" :disabled="isDeleted(item)" @click="goDetail(item)">查看商品</el-button>
              <el-button
                size="small"
                type="danger"
                plain
                :loading="cancelingKey === itemKey(item)"
                @click="handleCancel(item)"
              >
                取消提醒
              </el-button>
            </div>
          </div>
        </div>

        <!-- 分页 -->
        <div class="pagination-wrap">
          <el-pagination
            background
            layout="prev, pager, next"
            :total="total"
            :page-size="query.pageSize"
            :current-page="query.page"
            @current-change="handlePageChange"
          />
        </div>
      </template>
    </main>

    <!-- 底部 -->
    <BuyerFooter />
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { resolveProductImage, handleProductImageError, handleProductImageLoad, categoryOfItem, fillMissingCategory } from '@/utils/productImage'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getStockNotifies, cancelStockNotify, getProductDetail } from '@/api/buyer'
import { formatTime } from '@/utils/format'
import BuyerHeader from '@/components/BuyerHeader.vue'

const router = useRouter()

const loading = ref(false)
const list = ref([])
const total = ref(0)
const cancelingKey = ref('')

// 状态筛选：value=null 全部；0 待到货；1 已到货（对应后端 status 参数）
const statusTabs = [
  { label: '全部', value: null },
  { label: '待到货', value: 0 },
  { label: '已到货', value: 1 }
]

const query = reactive({
  status: null,
  page: 1,
  pageSize: 10
})

const emptyText = computed(() => {
  if (query.status === 0) return '暂无待到货的提醒'
  if (query.status === 1) return '暂无已到货的提醒'
  return '还没有订阅任何到货提醒'
})

function itemKey(item) {
  return `${item.productId}-${item.skuNo || ''}`
}

// 商品已删除：后端兜底 productName=商品已删除、price=null，页面禁用跳转
function isDeleted(item) {
  return item.price === null || item.price === undefined
}

// 到货提醒接口不返回 categoryId：先取接口自带/本地缓存，缺失的由 fillMissingCategory 现查补全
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

function moneyText(value) {
  if (value === null || value === undefined || value === '') return '—'
  const n = Number(value)
  if (!Number.isFinite(n)) return '—'
  return `¥${n.toFixed(2)}`
}

async function loadList() {
  loading.value = true
  try {
    const params = { page: query.page, pageSize: query.pageSize }
    if (query.status !== null) params.status = query.status
    const res = await getStockNotifies(params)
    list.value = res?.list || []
    total.value = res?.total || 0
    // 补全缺失的品类，让兜底图能匹配到对应品类的真实照片
    fillMissingCategory(list.value, getProductDetail)
  } catch (e) {
    ElMessage.error(e.message || '获取到货提醒失败')
    list.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

// 切换状态筛选：页码重置为 1
function switchStatus(value) {
  if (query.status === value) return
  query.status = value
  query.page = 1
  loadList()
}

function handlePageChange(page) {
  query.page = page
  loadList()
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function goDetail(item) {
  if (isDeleted(item)) {
    ElMessage.info('商品已下架或已删除')
    return
  }
  router.push(`/buyer/goods/detail/${item.productId}`)
}

// 取消提醒：二次确认后删除记录（待到货、已到货都允许）
async function handleCancel(item) {
  if (cancelingKey.value) return
  const key = itemKey(item)
  try {
    await ElMessageBox.confirm(
      `确定取消对「${item.productName}」的到货提醒吗？取消后卖家补货将不再提示。`,
      '取消提醒',
      { confirmButtonText: '确定取消', cancelButtonText: '再想想', type: 'warning' }
    )
  } catch {
    return
  }
  cancelingKey.value = key
  try {
    await cancelStockNotify(item.productId, item.skuNo || '')
    ElMessage.success('已取消到货提醒')
    // 当前页删空且不是第一页时回退一页
    if (list.value.length === 1 && query.page > 1) query.page -= 1
    await loadList()
  } catch (e) {
    ElMessage.error(e.message || '取消提醒失败')
    await loadList()
  } finally {
    cancelingKey.value = ''
  }
}

onMounted(() => {
  loadList()
})
</script>

<style scoped>
.notify-page {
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
.head-row {
  display: flex; align-items: baseline; justify-content: space-between;
  background: #fff; padding: 30px 40px 0;
}
.page-title { font-size: 20px; margin: 0; font-weight: 500; }
.page-tip { font-size: 12px; color: #999; }

/* 状态标签栏 */
.tabs-row {
  display: flex; gap: 10px; background: #fff; padding: 18px 40px 16px;
  border-bottom: 1px solid #f0f0f0;
}
.status-tab {
  height: 32px; padding: 0 16px; font-size: 13px; color: #333;
  background: #fff; border: 1px solid #ddd; border-radius: 16px;
  cursor: pointer; transition: all 0.15s;
}
.status-tab:hover { border-color: #e60012; color: #e60012; }
.status-tab.active { border-color: #e60012; color: #e60012; background: #fff5f5; font-weight: 500; }

.state { text-align: center; padding: 80px 0; color: #999; background: #fff; }
.empty { display: flex; flex-direction: column; align-items: center; gap: 20px; }

/* 列表 */
.notify-list { background: #fff; padding: 0 40px; }
.notify-item {
  display: flex; align-items: center; gap: 20px;
  padding: 20px 0; border-bottom: 1px solid #f2f2f2;
}
.notify-item:last-child { border-bottom: none; }
.notify-item.is-off .item-image img { opacity: 0.45; }
.notify-item.is-off .item-name { color: #bbb; }

.item-image {
  width: 96px; height: 96px; flex: none; background: #fafafa;
  display: flex; justify-content: center; align-items: center; cursor: pointer;
}
.item-image img { width: 100%; height: 100%; object-fit: contain; }
.item-image-ph { color: #e0e0e0; font-size: 36px; font-weight: 500; user-select: none; }

.item-main { flex: 1; min-width: 0; }
.item-title-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.item-name {
  font-size: 15px; color: #333; font-weight: 500; margin: 0;
  display: -webkit-box; -webkit-line-clamp: 2; line-clamp: 2;
  -webkit-box-orient: vertical; overflow: hidden;
}
.item-name.clickable { cursor: pointer; }
.item-name.clickable:hover { color: #e60012; }

/* 状态标签：已到货高亮 */
.status-tag {
  display: inline-block; padding: 2px 10px; font-size: 12px;
  border-radius: 2px; line-height: 1.6; white-space: nowrap;
}
.status-tag.waiting { color: #999; background: #f5f5f5; border: 1px solid #eee; }
.status-tag.arrived { color: #fff; background: #e60012; font-weight: 500; }

.item-spec { font-size: 12px; color: #999; margin-top: 6px; }
.item-price-row { display: flex; align-items: baseline; gap: 12px; margin-top: 8px; }
.item-price { color: #e60012; font-size: 18px; font-weight: bold; }
.item-stock { font-size: 12px; color: #999; }

.item-time { flex: none; width: 210px; font-size: 12px; color: #999; line-height: 1.9; }
.time-line { display: flex; gap: 8px; }
.time-label { color: #bbb; flex: none; }
.arrived-time { color: #e60012; font-weight: 500; }

.item-op { flex: none; display: flex; flex-direction: column; gap: 8px; align-items: stretch; }
.item-op .el-button + .el-button { margin-left: 0; }

/* 分页 */
.pagination-wrap {
  display: flex; justify-content: center; background: #fff; padding: 20px 40px 30px;
}

/* 底部 */

/* 响应式 */
@media (max-width: 900px) {
  .notify-item { flex-wrap: wrap; }
  .item-time { width: 100%; order: 4; }
  .item-op { order: 5; flex-direction: row; }
}
</style>
