<!--
  补货弹窗（迭代 6 · 个性化功能 2.2 配套）：
  卖家端复用既有 POST /api/product/restock 接口补货，不新增后端接口 / 字段。

  - 单款式商品：填一个补货数量即可（后端按唯一 SKU 处理，可不传 skuNo）。
  - 多款式商品：先调详情拿每条 SKU，按款式分别填补货数量；后端要求多规格必须传 skuNo。
  - 补货只增加库存、不改变上下架状态；已下架商品补货后需到「历史管理」点「重新上架」。
  - 缺货期间有买家订阅「到货提醒」的，后端会在库存 0→>0 时自动把订阅置为「已到货」。
-->
<template>
  <el-dialog
    :model-value="modelValue"
    :title="multi ? '补货（按款式）' : '补货'"
    :width="multi ? '640px' : '400px'"
    @update:model-value="handleVisible"
  >
    <div v-loading="loadingDetail" class="restock-body">
      <p class="restock-hint">
        补货只增加库存，不改变商品上下架状态；已下架商品补货后请到「历史管理」重新上架。
        缺货期间有买家订阅了到货提醒的，补货后会由系统自动标记为「已到货」。
      </p>

      <template v-if="!loadingDetail">
        <!-- 多款式：按款式填补货数量，只提交填了数量的款式 -->
        <template v-if="multi">
          <div class="restock-tip">这个商品有 {{ skus.length }} 个款式，请按款式填写要补的数量。</div>
          <el-table :data="skus" size="small" border>
            <el-table-column label="款式" min-width="150">
              <template #default="{ row }">
                {{ specText(row.specJson) || row.skuNo }}
                <div class="sku-sub">{{ row.skuNo }}</div>
              </template>
            </el-table-column>
            <el-table-column label="当前库存" width="80" align="center">
              <template #default="{ row }">{{ row.stock }}</template>
            </el-table-column>
            <el-table-column label="补货数量" width="160" align="center">
              <template #default="{ row }">
                <el-input-number v-model="row.quantity" :min="0" :step="1" :precision="0" size="small" controls-position="right" />
              </template>
            </el-table-column>
          </el-table>
        </template>

        <!-- 单款式：沿用整件商品补货数量 -->
        <template v-else>
          <div class="restock-tip">{{ productName }} 当前库存：{{ currentStock }}</div>
          <el-input-number v-model="quantity" :min="1" :step="1" :precision="0" style="width: 100%;" />
        </template>
      </template>
    </div>

    <template #footer>
      <el-button @click="handleVisible(false)">取消</el-button>
      <el-button type="primary" :loading="saving" @click="confirm">确定补货</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, computed, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { getGoodsDetail, restockProduct } from '@/api/seller'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  product: { type: Object, default: null }
})
const emit = defineEmits(['update:modelValue', 'success'])

const loadingDetail = ref(false)
const saving = ref(false)
const skus = ref([])
const quantity = ref(1)
const currentStock = ref(0)
// 详情请求序号：关掉弹窗或换商品后，丢弃迟到的返回，避免把上个商品的数据串过来
const batchSeq = ref(0)

const multi = computed(() => skus.value.length > 1)
const productName = computed(() => props.product?.name || '该商品')

// specJson 是 {"颜色":"黑","容量":"500ml"}，拼成「颜色=黑；容量=500ml」
const specText = (spec) => {
  if (!spec || typeof spec !== 'object') return ''
  return Object.keys(spec).map((k) => `${k}=${spec[k]}`).join('；')
}

const handleVisible = (visible) => {
  if (!visible) {
    batchSeq.value++
    loadingDetail.value = false
  }
  emit('update:modelValue', visible)
}

const loadDetail = async (productId) => {
  const seq = ++batchSeq.value
  skus.value = []
  quantity.value = 1
  currentStock.value = Number(props.product?.stock || 0)
  loadingDetail.value = true
  try {
    const res = await getGoodsDetail(productId)
    if (seq !== batchSeq.value) return
    const list = res.data?.skus || []
    if (list.length > 1) {
      skus.value = list.map((s) => ({
        skuNo: s.skuNo,
        specJson: s.specJson || {},
        stock: Number(s.stock ?? 0),
        quantity: 0
      }))
    } else if (list.length === 1) {
      currentStock.value = Number(list[0].stock ?? 0)
    }
  } catch (e) {
    // 详情拉不到就按整件商品补货；真提交多款式商品时后端会提示，不静默吞掉
    ElMessage.warning('款式信息没拿到，暂按整件商品补货')
  } finally {
    if (seq === batchSeq.value) loadingDetail.value = false
  }
}

watch(
  () => props.modelValue,
  (visible) => {
    if (!visible) return
    const productId = props.product?.id
    if (!productId) return
    loadDetail(productId)
  },
  { immediate: true }
)

// 多款式提交到一半失败：同步最新库存，把已经补成功的行数量清零，避免重复提交
const syncAfterFailure = async (productId) => {
  try {
    const res = await getGoodsDetail(productId)
    const latest = new Map((res.data?.skus || []).map((s) => [s.skuNo, Number(s.stock ?? 0)]))
    skus.value.forEach((s) => {
      if (latest.has(s.skuNo)) {
        const now = latest.get(s.skuNo)
        if (now > s.stock) s.quantity = 0
        s.stock = now
      }
    })
  } catch (_) {}
}

const confirm = async () => {
  const productId = props.product?.id
  if (!productId) return

  if (multi.value) {
    const targets = skus.value.filter((s) => Number(s.quantity) > 0)
    if (targets.length === 0) {
      ElMessage.info('请填写至少一个款式的补货数量')
      return
    }
    saving.value = true
    try {
      for (const s of targets) {
        await restockProduct(productId, Number(s.quantity), s.skuNo)
      }
      ElMessage.success(`已补货 ${targets.length} 个款式`)
      emit('success')
      handleVisible(false)
    } catch (e) {
      ElMessage.error(e.message || '补货失败')
      await syncAfterFailure(productId)
    } finally {
      saving.value = false
    }
    return
  }

  const qty = Number(quantity.value)
  if (!qty || qty < 1) {
    ElMessage.info('补货数量至少为 1')
    return
  }
  saving.value = true
  try {
    await restockProduct(productId, qty)
    ElMessage.success('补货成功')
    emit('success')
    handleVisible(false)
  } catch (e) {
    ElMessage.error(e.message || '补货失败')
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.restock-body { min-height: 80px; }
.restock-hint { margin: 0 0 10px; font-size: 12px; color: #909399; line-height: 1.7; }
.restock-tip { margin-bottom: 8px; font-size: 13px; color: #606266; }
.sku-sub { font-size: 12px; color: #909399; font-family: Consolas, Monaco, monospace; }
</style>
