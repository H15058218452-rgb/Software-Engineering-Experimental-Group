<template>
  <div class="wrap">
    <div class="bar">
      <h3>商品管理</h3>
      <div>
        <el-button type="primary" @click="loadData">刷新列表</el-button>
        <el-button type="success" @click="$router.push('/seller/publish')">+ 发布新商品</el-button>
      </div>
    </div>

    <!-- 多商品列表 -->
    <el-table :data="productList" style="width: 100%" border v-loading="loading">
      <el-table-column label="图片" width="100" align="center">
        <template #default="{ row }">
          <img :src="row.image || '/no-image.svg'" style="width: 60px; height: 60px; object-fit: contain;" />
        </template>
      </el-table-column>
      
      <el-table-column prop="name" label="商品名称" min-width="150" show-overflow-tooltip />
      
      <el-table-column prop="categoryName" label="所属类别" width="110">
        <template #default="{ row }">
          {{ row.categoryName || '-' }}
        </template>
      </el-table-column>
      
      <el-table-column prop="price" label="价格" width="90">
        <template #default="{ row }">¥{{ row.price }}</template>
      </el-table-column>
      
      <!-- 库存列 -->
      <el-table-column label="库存" width="170" align="center">
        <template #default="{ row }">
          <span :style="{ color: row.stock === 0 ? 'red' : 'green', fontWeight: 'bold' }">
            {{ row.stock }}
          </span>
          <el-button link type="primary" size="small" @click="openStockDialog(row)">修改</el-button>
          <el-button link type="success" size="small" @click="openRestockDialog(row)">补货</el-button>
        </template>
      </el-table-column>

      <el-table-column label="状态" width="140" align="center">
        <template #default="{ row }">
          <!-- B.1-5：商品只有「在售 / 已下架」两态，下架原因单独打标签 -->
          <el-tag size="small" :type="isOnSale(row) ? 'success' : 'info'">{{ isOnSale(row) ? '在售' : '已下架' }}</el-tag>
          <el-tag v-if="!isOnSale(row) && offShelfReasonText(row.offShelfReason)" size="small" type="warning" style="margin-left: 4px;">
            {{ offShelfReasonText(row.offShelfReason) }}
          </el-tag>
        </template>
      </el-table-column>

      <!-- ⚠️ 去掉了 fixed="right"，让表格自己正常撑开 -->
      <el-table-column label="操作" width="230">
        <template #default="{ row }">
          <div class="actions">
            <!-- 在售：只能下架，不能删除 -->
            <template v-if="isOnSale(row)">
              <el-button size="small" type="danger" @click="operate(row, 'off-shelf')">下架</el-button>
            </template>
            <!-- 已下架：库存 > 0 才能重新上架（B.1-5） -->
            <template v-else>
              <el-button v-if="row.stock > 0" size="small" type="success" @click="operate(row, 'shelf-on')">重新上架</el-button>
              <el-button v-else size="small" type="info" disabled>库存为0</el-button>
            </template>

            <el-button size="small" type="primary" @click="goToEdit(row)">编辑</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <!-- 修改库存弹窗 -->
    <el-dialog v-model="stockDialog.visible" :title="stockDialog.multi ? '修改库存（按款式）' : '修改库存'" :width="stockDialog.multi ? '640px' : '300px'">
      <!-- 单一款式：沿用原来的整件库存输入 -->
      <template v-if="!stockDialog.multi">
        <el-input-number v-model="stockDialog.stock" :min="0" style="width: 100%;" />
      </template>

      <!-- 多款式：后端要求每个款式传 skuNo，逐个改 -->
      <template v-else>
        <div class="stock-tip">这个商品有 {{ stockDialog.skus.length }} 个款式，库存要按款式分别改。</div>
        <el-table :data="stockDialog.skus" size="small" border>
          <el-table-column label="款式" min-width="150">
            <template #default="{ row }">
              {{ specText(row.specJson) || row.skuNo }}
              <div class="sku-sub">{{ row.skuNo }}</div>
            </template>
          </el-table-column>
          <el-table-column label="当前库存" width="80" align="center">
            <template #default="{ row }">{{ row.stock }}</template>
          </el-table-column>
          <el-table-column label="改为" width="160" align="center">
            <template #default="{ row }">
              <el-input-number v-model="row.newStock" :min="0" size="small" controls-position="right" />
            </template>
          </el-table-column>
        </el-table>
      </template>

      <template #footer>
        <el-button @click="stockDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="stockDialog.saving" @click="confirmStock">确定</el-button>
      </template>
    </el-dialog>

    <!-- 补货弹窗：复用既有 POST /product/restock（单款式整件补货 / 多款式按 skuNo 逐个补货） -->
    <RestockDialog v-model="restockDialog.visible" :product="restockDialog.product" @success="loadData" />
  </div>
</template>

<script setup>
import { ref, onMounted, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getProductList, operateProduct, updateStock, getGoodsDetail } from '@/api/seller'
import RestockDialog from './RestockDialog.vue'

const router = useRouter()
const productList = ref([])
const loading = ref(false)

const stockDialog = reactive({
  visible: false,
  productId: '',
  stock: 0,
  oldStock: 0,
  // 多款式商品：skus 带 newStock（弹窗内编辑），saving 防重复提交
  multi: false,
  skus: [],
  saving: false
})

// 补货弹窗：与「修改库存」并存，入口对应既有 POST /product/restock
const restockDialog = reactive({
  visible: false,
  product: null
})

const openRestockDialog = (row) => {
  restockDialog.product = row
  restockDialog.visible = true
}

// 款式显示：specJson 是 {"颜色":"黑","容量":"500ml"}，拼成「颜色=黑；容量=500ml」
const specText = (spec) => {
  if (!spec || typeof spec !== 'object') return ''
  return Object.keys(spec).map((k) => `${k}=${spec[k]}`).join('；')
}

// B.1-5：商品状态收敛为两态。后端仍是 0 在售 / 1 手动冻结 / 2 交易中 / 3 已下架，
// 冻结与交易中属迭代 2 遗留，按 B 口径一律视为「在售」。
const isOnSale = (row) => Number(row.status) !== 3

// 已下架原因：后端暂未下发 offShelfReason 字段，拿到就展示，拿不到就不显示
const offShelfReasonText = (reason) => ({
  SOLD: '已售',
  SOLD_OUT: '库存耗尽',
  MANUAL: '手动下架'
}[reason] || '')

const loadData = async () => {
  loading.value = true
  try {
    const res = await getProductList({ page: 1, pageSize: 100 })
    // 商品管理只列在售商品；已下架的统一在「历史管理」里看
    if (res.code === 0) productList.value = (res.data.list || []).filter(isOnSale)
  } catch (e) {
    ElMessage.error('获取列表失败')
  } finally {
    loading.value = false
  }
}

const stockSeq = ref(0)

const openStockDialog = async (row) => {
  const seq = ++stockSeq.value
  stockDialog.productId = row.id
  stockDialog.stock = row.stock
  stockDialog.oldStock = row.stock
  stockDialog.multi = false
  stockDialog.skus = []
  stockDialog.visible = true

  // 列表接口不带 skus，多款式商品要靠详情拿到每条 SKU，逐个按 skuNo 调库存
  try {
    const res = await getGoodsDetail(row.id)
    // 用户已经关掉弹窗或点了别的商品：丢弃这次迟到的结果，避免误改
    if (seq !== stockSeq.value || !stockDialog.visible) return
    const skus = res.data?.skus || []
    if (skus.length > 1) {
      stockDialog.multi = true
      stockDialog.skus = skus.map((s) => ({
        skuNo: s.skuNo,
        specJson: s.specJson || {},
        stock: s.stock ?? 0,
        newStock: s.stock ?? 0
      }))
    }
  } catch (e) {
    // 详情拉不到就按单一款式处理；真提交多款式商品时后端会 400 并提示，不静默吞掉
    ElMessage.warning('款式信息没拿到，暂按整件商品库存处理')
  }
}

const confirmStock = async () => {
  stockDialog.saving = true
  try {
    if (stockDialog.multi) {
      // 只提交改过的款式；每条带 skuNo，后端按 skuNo 调
      const changed = stockDialog.skus.filter((s) => Number(s.newStock) !== Number(s.stock))
      if (changed.length === 0) {
        ElMessage.info('库存没有变化')
        return
      }
      for (const s of changed) {
        await updateStock(stockDialog.productId, s.newStock, s.stock, s.skuNo)
      }
      ElMessage.success(`已更新 ${changed.length} 个款式的库存`)
    } else {
      await updateStock(stockDialog.productId, stockDialog.stock, stockDialog.oldStock)
      ElMessage.success('库存修改成功')
    }
    stockDialog.visible = false
    loadData()
  } catch (error) {
    ElMessage.error(error.message || '修改失败')
    // 成功改了前面几条后某条失败：重载列表，同时把弹窗里的旧值与后端同步，避免重复提交已成功项
    loadData()
    try {
      const detail = await getGoodsDetail(stockDialog.productId)
      const skus = detail.data?.skus || []
      if (stockDialog.multi && skus.length > 1) {
        const latest = new Map(skus.map((s) => [s.skuNo, s.stock ?? 0]))
        stockDialog.skus.forEach((s) => {
          if (latest.has(s.skuNo)) {
            s.stock = latest.get(s.skuNo)
            s.newStock = latest.get(s.skuNo)
          }
        })
      }
    } catch (_) {}
  } finally {
    stockDialog.saving = false
  }
}

const operate = async (row, action) => {
  loading.value = true
  try {
    await operateProduct(action, { productId: row.id })
    ElMessage.success(action === 'shelf-on' ? '已重新上架' : '已下架')
    loadData()
  } catch (error) {
    ElMessage.error(error.message || '操作失败')
  } finally {
    loading.value = false
  }
}

const goToEdit = (row) => router.push(`/seller/publish/${row.id}`)

onMounted(() => loadData())
</script>

<style scoped>
.wrap { padding: 20px; background: #f5f7fa; min-height: 100vh; width: 100%; box-sizing: border-box; }
.bar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 20px; }
.stock-tip { margin-bottom: 10px; font-size: 13px; color: #909399; }
.sku-sub { font-size: 12px; color: #909399; font-family: Consolas, Monaco, monospace; }

/* 强制按钮在一行内，不换行 */
.actions { 
  display: flex; 
  gap: 5px; 
  flex-wrap: nowrap; 
  align-items: center;
}
/* 让按钮小一点，防止宽度不够 */
.actions :deep(.el-button) {
  padding: 5px 8px;
}
</style>