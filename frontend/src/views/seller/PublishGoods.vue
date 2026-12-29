<template>
  <div class="wrap">
    <div class="header-bar">
      <h3>{{ isEdit ? '编辑商品' : '发布商品' }}</h3>
    </div>

    <form class="form" @submit.prevent="onSubmit">
      <div class="row">
        <label>商品名称</label>
        <input v-model.trim="form.name" placeholder="请输入商品名称" />
      </div>

      <!-- 商品款式：同一商品有不同颜色/尺寸时，一个款式填一行 -->
      <div class="row">
        <label>商品款式</label>
        <div class="spec-mode">
          <button
            type="button"
            class="mode-btn"
            :class="{ active: !form.multiSpec }"
            @click="setSpecMode(false)"
          >单一款式</button>
          <button
            type="button"
            class="mode-btn"
            :class="{ active: form.multiSpec }"
            @click="setSpecMode(true)"
          >多种款式</button>
        </div>
        <div class="tip">
          {{ form.multiSpec
            ? '同一件商品有不同颜色、尺寸，价格或库存不一样时选这个，下面每个款式单独填价格和库存。'
            : '整件商品只有一种，价格和库存直接填在下面。' }}
        </div>
      </div>

      <!-- 单一款式：价格、库存直接填 -->
      <template v-if="!form.multiSpec">
        <div class="row">
          <label>价格(元)</label>
          <input
            v-model="form.price"
            type="number" min="0" step="0.01"
            placeholder="请输入价格，如 99.99"
          />
        </div>

        <div class="row">
          <label>库存数量</label>
          <!-- 编辑时库存不可在此修改：后端 update 接口不收库存，库存走列表页的「修改」 -->
          <input
            v-model.number="form.stock"
            type="number" min="1"
            placeholder="请输入库存数量，至少为 1"
            :disabled="isEdit"
          />
          <div class="tip" v-if="isEdit">库存不在这里改，请回商品列表点库存后面的「修改」。</div>
        </div>
      </template>

      <!-- 多种款式：价格、库存由下面各款式算出来，不再让人填 -->
      <div class="row" v-if="form.multiSpec">
        <label>价格和库存</label>
        <div class="summary">
          <span>共 <b>{{ form.skus.length }}</b> 个款式</span>
          <span>最低价 <b>{{ skuSummary.price === '' ? '未填' : `¥${skuSummary.price}` }}</b></span>
          <span>总库存 <b>{{ skuSummary.stock }}</b></span>
        </div>
        <div class="tip">这三个数是按下面每个款式自动算的，要改价格或库存，请改下面每一行。</div>
      </div>

      <!-- 款式清单：每行是一个可单独下单的款式 -->
      <div class="row" v-if="form.multiSpec">
        <label>款式清单（一行一个款式）</label>
        <div class="sku-table-wrap">
          <table class="sku-table">
            <thead>
              <tr>
                <th style="width:32%">款式</th>
                <th style="width:13%">代号</th>
                <th style="width:15%">价格(元)</th>
                <th style="width:12%">库存</th>
                <th style="width:20%">商品编号</th>
                <th style="width:8%"></th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(s, i) in form.skus" :key="i">
                <td>
                  <input v-model.trim="s.specInput" placeholder="如 颜色=黑" />
                </td>
                <td>
                  <input
                    v-model.trim="s.code"
                    placeholder="如 BK"
                    maxlength="8"
                    @input="s.code = String(s.code || '').toUpperCase()"
                  />
                </td>
                <td>
                  <input v-model="s.price" type="number" min="0" step="0.01" placeholder="89.00" />
                </td>
                <td>
                  <input v-model.number="s.stock" type="number" min="0" placeholder="0" />
                </td>
                <td class="sku-no">{{ skuNoPreview(s) }}</td>
                <td class="row-ops">
                  <a class="op" @click="duplicateSkuRow(i)">复制</a>
                  <a class="op danger" v-if="form.skus.length > 1" @click="removeSkuRow(i)">删</a>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="sku-foot">
          <div class="tip">
            款式写法：<b>颜色=黑；容量=500ml</b>（不同项用分号隔开）。代号是自己定的短标记，用来区分款式，
            比如黑色填 <b>BK</b>、白色填 <b>WH</b>，只能用大写字母或数字。
          </div>
          <el-button size="small" class="add-btn" @click="addSkuRow">+ 再加一个款式</el-button>
        </div>
      </div>

      <!-- ⚠️ 替换为级联选择器 -->
      <div class="row">
        <label>所属类别</label>
        <el-cascader
          v-model="form.categoryId"
          :options="categoryList"
          :props="cascaderProps"
          placeholder="请选择二级商品类别"
          style="width: 100%"
          clearable
        />
      </div>

      <!-- 多图上传区域 -->
      <div class="row">
        <label>商品图片（最多 9 张）</label>
        <input type="file" accept="image/jpeg,image/png,image/webp" multiple @change="onFile" />
        <div class="tip">支持 JPG/PNG/WebP，单张不超过 5MB，第一张将作为主图</div>
        
        <div class="preview-list" v-if="form.images.length > 0">
          <div class="preview-item" v-for="(img, index) in form.images" :key="index">
            <img :src="img" />
            <div class="delete-btn" @click="removeImage(index)">×</div>
            <div class="main-tag" v-if="index === 0">主图</div>
          </div>
        </div>
      </div>

      <!-- 富文本编辑器 -->
      <div class="row">
        <label>商品描述（可以加粗、插图片）</label>
        <div style="border: 1px solid #dcdfe6; border-radius: 4px; z-index: 100;">
          <Toolbar :editor="editorRef" :defaultConfig="toolbarConfig" mode="default" style="border-bottom: 1px solid #dcdfe6;" />
          <Editor 
            v-model="form.description" 
            :defaultConfig="editorConfig" 
            mode="default" 
            style="height: 300px; overflow-y: hidden;" 
            @onCreated="handleCreated" 
          />
        </div>
      </div>

      <div class="row">
        <button type="submit" class="submit-btn" :disabled="loading">
          {{ loading ? '提交中...' : (isEdit ? '保存修改' : '立即发布') }}
        </button>
      </div>
    </form>
    <p v-if="msg" class="msg" :class="{ err: isErr }">{{ msg }}</p>
  </div>
</template>

<script setup>
import { reactive, ref, computed, watchEffect, onMounted, shallowRef, onBeforeUnmount } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { publishProduct, updateGoods, getGoodsDetail, uploadImage, getCategoryTree } from '@/api/seller'
// ⚠️ 引入 WangEditor 组件和样式
import '@wangeditor/editor/dist/css/style.css'
import { Editor, Toolbar } from '@wangeditor/editor-for-vue'

const route = useRoute()
const router = useRouter()
const isEdit = computed(() => !!route.params.id)
const loading = ref(false)
const msg = ref('')
const isErr = ref(false)
const categoryList = ref([])

// ⚠️ 级联选择器配置
const cascaderProps = {
  value: 'id',
  label: 'name',
  children: 'children',
  emitPath: false // 关键：只返回选中的二级 ID，不返回层级数组
}

// skus：一行 = 一条独立 SKU（规格键值 + 规格码 + 价格 + 库存）
const newSkuRow = () => ({ specInput: '', code: '', price: '', stock: 0, origSkuNo: '' })

const form = reactive({
  name: '',
  price: '',
  stock: 1,
  categoryId: '',
  images: [],
  description: '',
  multiSpec: false,
  skus: [newSkuRow()]
})

/* ---------------- 规格明细：解析、编码、汇总 ---------------- */

// 「颜色=黑;容量=500ml」→ { 颜色: '黑', 容量: '500ml' }
const parseSpec = (text) => {
  const spec = {}
  String(text || '')
    .split(/[;；,，]/)
    .map((seg) => seg.trim())
    .filter(Boolean)
    .forEach((seg) => {
      const idx = seg.search(/[=:：]/)
      if (idx <= 0) return
      const key = seg.slice(0, idx).trim()
      const val = seg.slice(idx + 1).trim()
      if (key && val) spec[key] = val
    })
  return spec
}

// 与后端 normalizeSpec 同口径：键/值去空格后不能为空，键≤20、值≤50，总项数≤10
const specKeyCount = (row) => Object.keys(parseSpec(row.specInput)).length

// 规格重复校验：后端按 specJson 判重，同一商品两个款式不能是同一组规格
const specSignature = (row) => {
  const spec = parseSpec(row.specInput)
  return Object.keys(spec).sort().map((k) => `${k}=${spec[k]}`).join(';')
}

// 逐段检查款式输入，返回人话错误（空串表示没问题）；parseSpec 本身会吞掉重复键所以单独在这里查
const checkSpecInput = (text) => {
  const segs = String(text || '').split(/[;；,，]/).map((s) => s.trim()).filter(Boolean)
  const keys = new Set()
  for (const seg of segs) {
    const idx = seg.search(/[=:：]/)
    if (idx <= 0) return '请按「颜色=黑」这样写，键和值都要有'
    const key = seg.slice(0, idx).trim()
    const val = seg.slice(idx + 1).trim()
    if (!key || !val) return '请按「颜色=黑」这样写，键和值都要有'
    if (key.length > 20) return `规格名「${key}」太长了，最多 20 个字`
    if (val.length > 50) return `规格值「${val}」太长了，最多 50 个字`
    if (keys.has(key)) return `规格「${key}」写了两遍，同一个款式每项只写一次`
    keys.add(key)
  }
  if (keys.size > 10) return '一个款式最多写 10 项规格'
  if (keys.size === 0) return '请填写款式，例如 颜色=黑'
  return ''
}

// SKU 编码预览：P-{productId}-{代号}；发布时商品还没 id，只提示保存后生成
// 编辑时已有编码的行显示真实 skuNo（改规格/代号不会改编码），新加的行仍按当前代号预览
const skuNoPreview = (row) => {
  if (row.origSkuNo) return row.origSkuNo
  const code = String(row.code || '').trim().toUpperCase()
  if (isEdit.value && route.params.id) return `P-${route.params.id}-${code || '待填代号'}`
  return code ? `保存后生成（…-${code}）` : '保存后自动生成'
}

// 切换「单一款式 / 多种款式」：切回单一款式时清掉汇总来的价格，避免留下不属于它的数字
const setSpecMode = (v) => {
  if (form.multiSpec === v) return
  form.multiSpec = v
  if (!v) form.price = ''
}

// 多规格时，商品级价格/库存由明细汇总，避免两套数字打架
const skuSummary = computed(() => {
  const rows = form.skus || []
  const prices = rows
    .map((r) => Number(r.price))
    .filter((n) => Number.isFinite(n) && n > 0)
  const stock = rows.reduce((sum, r) => sum + (Number(r.stock) || 0), 0)
  return {
    price: prices.length ? Math.min(...prices) : '',
    stock
  }
})

watchEffect(() => {
  if (!form.multiSpec) return
  const s = skuSummary.value
  form.price = s.price === '' ? '' : String(s.price)
  form.stock = s.stock
})

const addSkuRow = () => { form.skus.push(newSkuRow()) }

const removeSkuRow = (index) => {
  if (form.skus.length <= 1) return
  form.skus.splice(index, 1)
}

const duplicateSkuRow = (index) => {
  const src = form.skus[index]
  // 复制出来的是新款式：不继承原 skuNo，代号也清空（与后端 seenNo 冲突校验对齐）
  form.skus.splice(index + 1, 0, { ...src, code: '', origSkuNo: '' })
}

/* ---------------- 富文本 ---------------- */

// 初始化富文本编辑器
const editorRef = shallowRef()
const toolbarConfig = {
}
const editorConfig = { 
  placeholder: '请输入商品描述，可加粗排版、图文混排...',
  MENU_CONF: {
    uploadImage: {
      async customUpload(file, insertFn) {
        try {
          const res = await uploadImage(file)
          const url = res.data.url || res.data
          insertFn(url, '图片', url) 
        } catch (error) {
          alert('富文本图片上传失败')
        }
      }
    }
  }
}

const handleCreated = (editor) => {
  editorRef.value = editor
}

onBeforeUnmount(() => {
  if (editorRef.value) {
    editorRef.value.destroy()
  }
})

const flash = (t, err = false) => { msg.value = t; isErr.value = err; setTimeout(() => (msg.value = ''), 2500) }

const onFile = async (e) => {
  const files = e.target.files
  if (!files || files.length === 0) return
  if (form.images.length + files.length > 9) {
    flash('商品图片最多只能上传 9 张', true); e.target.value = ''; return
  }
  const allowedTypes = ['image/jpeg', 'image/png', 'image/webp']
  for (let i = 0; i < files.length; i++) {
    const file = files[i]
    if (!allowedTypes.includes(file.type)) { flash(`图片 ${file.name} 格式不对`, true); continue }
    if (file.size / 1024 / 1024 > 5) { flash(`图片 ${file.name} 大于 5MB`, true); continue }
    try {
      const res = await uploadImage(file)
      form.images.push(res.data.url || res.data)
    } catch { flash('图片上传失败', true) }
  }
  e.target.value = ''
}

const removeImage = (index) => { form.images.splice(index, 1) }

/* ---------------- 校验与提交 ---------------- */

const PRICE_RE = /^\d+(\.\d{1,2})?$/

// 款式清单逐行校验，返回错误文案或空串
const validateSkus = () => {
  if (!form.multiSpec) return ''

  const seenCodes = new Set()
  const seenSpecs = new Set()
  for (let i = 0; i < form.skus.length; i++) {
    const row = form.skus[i]
    const at = `第 ${i + 1} 行款式`

    const specErr = checkSpecInput(row.specInput)
    if (specErr) return `${at}：${specErr}`

    // 后端按 specJson 判重：两个款式填成同一组规格会直接 400
    const sig = specSignature(row)
    if (seenSpecs.has(sig)) return `${at}：和上面的款式规格重复了，每个款式要不一样`
    seenSpecs.add(sig)

    const code = String(row.code || '').trim().toUpperCase()
    if (!code) return `${at}：请填代号，例如黑色填 BK`
    if (!/^[A-Z0-9]{1,20}$/.test(code)) return `${at}：代号只能用大写字母或数字，最长 20 位，例如 BK`
    if (seenCodes.has(code)) return `${at}：代号 ${code} 和上面的款式重复了，每个款式要不一样`
    seenCodes.add(code)

    const priceStr = String(row.price ?? '')
    if (!priceStr) return `${at}：请填写这个款式的价格`
    if (!PRICE_RE.test(priceStr) || Number(priceStr) <= 0) return `${at}：价格要大于 0，最多两位小数`

    const stock = Number(row.stock)
    if (!Number.isInteger(stock) || stock < 0) return `${at}：库存要填 0 或正整数`
  }
  return ''
}

const onSubmit = async () => {
  if (!form.name) { flash('请填写商品名称', true); return }

  // 多规格：先逐行校验，错误定位到具体行，避免只报一句「价格未填」
  const skuError = validateSkus()
  if (skuError) { flash(skuError, true); return }

  if (!form.price) { flash(form.multiSpec ? '请在下面每个款式里填写价格' : '请填写价格', true); return }
  const priceStr = String(form.price)
  if (!PRICE_RE.test(priceStr) || Number(priceStr) <= 0) {
    flash('价格必须大于0，且最多两位小数', true); return
  }
  // 单规格时才在此校验库存；多规格由各行库存汇总，库存允许为 0（归零自动下架）
  if (!form.multiSpec && !isEdit.value && (!form.stock || form.stock < 1)) {
    flash('库存必须大于等于1', true); return
  }

  if (!form.categoryId) { flash('请选择商品类别', true); return }
  if (form.images.length === 0) { flash('请至少上传一张商品图片', true); return }
  
  if (!form.description || form.description === '<p><br></p>') {
    flash('请填写商品描述', true); return
  }

  // 组装 skus：后端按 code 拼 sku_no（P-{productId}-{code}），编辑时把已有 skuNo 原样回传
  // 注意：回填行保留 origSkuNo，改规格/改代号都靠它匹配到原 SKU，不能拿当前输入框的值临时拼
  const skus = form.multiSpec
    ? form.skus.map((row) => {
        const item = {
          code: String(row.code || '').trim().toUpperCase(),
          specJson: parseSpec(row.specInput),
          price: Number(row.price),
          stock: Number(row.stock)
        }
        if (isEdit.value && route.params.id) {
          // 老行回传原始 skuNo；新加的行没有原值，交给后端按 code 生成
          if (row.origSkuNo) item.skuNo = row.origSkuNo
        }
        return item
      })
    : []

  loading.value = true
  try {
    const payload = { ...form, skus }
    if (isEdit.value) {
      await updateGoods(route.params.id, payload)
    } else {
      await publishProduct(payload)
    }
    flash(isEdit.value ? '保存成功' : '发布成功')
    setTimeout(() => router.push('/seller/goods'), 600)
  } catch (e) {
    flash(e.message || '操作失败', true)
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  try {
    const catRes = await getCategoryTree()
    if (catRes.code === 0) categoryList.value = catRes.data || []
  } catch (e) { console.error('获取分类失败', e) }

  if (!isEdit.value) return
  try {
    const res = await getGoodsDetail(route.params.id)
    if (res.code === 0 && res.data) {
      const d = res.data
      form.name = d.name || ''
      form.price = d.price == null ? '' : String(d.price)
      form.stock = d.stock ?? 0
      // 后端 categoryId 是字符串，级联选择器的 value 是数字，需转一次才能回显
      form.categoryId = d.categoryId == null || d.categoryId === '' ? '' : Number(d.categoryId)
      form.description = d.description || ''
      form.images = Array.isArray(d.images) && d.images.length > 0
        ? [...d.images]
        : (d.image ? [d.image] : [])

      // 已有变体：回填规格明细；specJson 是中文键名对象，转回「键=值;键=值」
      if (Array.isArray(d.skus) && d.skus.length > 0) {
        form.multiSpec = true
        form.skus = d.skus.map((s) => {
          const spec = s.specJson || {}
          const specInput = Object.keys(spec).map((k) => `${k}=${spec[k]}`).join(';')
          const code = String(s.skuNo || '').split('-').slice(2).join('-')
          // origSkuNo 记住详情里真实的 skuNo（如 P-6-BK），编辑提交时原样回传，
          // 这样改了规格或代号也能匹配到原来那条 SKU，而不是被后端当成新建
          return { specInput, code: code.toUpperCase(), price: s.price ?? '', stock: s.stock ?? 0, origSkuNo: s.skuNo || '' }
        })
      }
    } else {
      flash('商品详情加载失败', true)
    }
  } catch (e) {
    flash(e.message || '商品详情加载失败', true)
  }
})
</script>

<style scoped>
.wrap { background: #fff; padding: 24px; max-width: 760px; border-radius: 8px; }
.header-bar { margin-bottom: 16px; }
.row { margin-bottom: 16px; }
label { display: block; margin-bottom: 6px; color: #666; font-size: 14px; }
input { width: 100%; padding: 8px 10px; border: 1px solid #dcdfe6; box-sizing: border-box; font-size: 14px; border-radius: 4px; }
input:focus { outline: none; border-color: #c7000b; }
input:disabled { background: #f5f7fa; color: #909399; cursor: not-allowed; }
.tip { font-size: 12px; color: #999; margin-top: 5px; }
.preview-list { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 10px; }
.preview-item { position: relative; width: 100px; height: 100px; border: 1px solid #eee; border-radius: 4px; overflow: hidden; }
.preview-item img { width: 100%; height: 100%; object-fit: cover; }
.delete-btn { position: absolute; top: 2px; right: 2px; width: 20px; height: 20px; background: rgba(0, 0, 0, 0.6); color: white; border-radius: 50%; text-align: center; line-height: 18px; cursor: pointer; font-size: 14px; }
.delete-btn:hover { background: red; }
.main-tag { position: absolute; bottom: 0; left: 0; width: 100%; background: rgba(199, 0, 11, 0.8); color: white; font-size: 12px; text-align: center; padding: 2px 0; }
.submit-btn { background: #c7000b; color: #fff; border: none; padding: 10px 28px; font-size: 15px; cursor: pointer; border-radius: 4px; width: 100%; }
.submit-btn:disabled { opacity: .6; cursor: not-allowed; }
.msg { color: #67c23a; margin-top: 10px; text-align: center; }
.msg.err { color: #c7000b; }

/* 商品款式 */
.spec-mode { display: inline-flex; border: 1px solid #dcdfe6; border-radius: 4px; overflow: hidden; }
.mode-btn {
  border: none; background: #fff; color: #606266; cursor: pointer;
  padding: 7px 18px; font-size: 14px; width: auto; border-radius: 0;
}
.mode-btn + .mode-btn { border-left: 1px solid #dcdfe6; }
.mode-btn.active { background: #c7000b; color: #fff; }
.summary {
  display: flex; flex-wrap: wrap; gap: 18px;
  background: #fafafa; border: 1px solid #ebeef5; border-radius: 4px;
  padding: 10px 12px; font-size: 13px; color: #606266;
}
.summary b { color: #303133; }
.sku-table-wrap { border: 1px solid #ebeef5; border-radius: 4px; overflow-x: auto; }
.sku-table { width: 100%; border-collapse: collapse; font-size: 13px; }
.sku-table th { background: #fafafa; color: #606266; font-weight: 500; text-align: left; padding: 8px 6px; border-bottom: 1px solid #ebeef5; white-space: nowrap; }
.sku-table td { padding: 6px; border-bottom: 1px solid #f5f7fa; vertical-align: middle; }
.sku-table tr:last-child td { border-bottom: none; }
.sku-table input { padding: 6px 8px; font-size: 13px; }
.sku-no { color: #909399; font-family: Consolas, Monaco, monospace; font-size: 12px; white-space: nowrap; }
.row-ops { white-space: nowrap; text-align: center; }
.op { color: #c7000b; cursor: pointer; margin-right: 6px; font-size: 12px; }
.op:hover { text-decoration: underline; }
.op.danger { color: #909399; margin-right: 0; }
.sku-foot { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; margin-top: 8px; }
.sku-foot .tip { max-width: 70%; line-height: 1.5; }
</style>
