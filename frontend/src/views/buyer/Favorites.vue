<template>
  <div class="fav-page">
    <!-- 主头部（公共组件） -->
    <BuyerHeader />

    <!-- 面包屑 -->
    <div class="breadcrumb">
      <router-link to="/buyer/goods">首页</router-link>
      <span class="sep">/</span>
      <span>我的收藏</span>
    </div>

    <!-- 主体 -->
    <main class="main">
      <div class="panel-head">
        <div class="title-row">
          <h2 class="page-title">我的收藏</h2>
          <span class="page-tip">共 {{ overview.totalCount }} 件（上限 200 条）</span>
        </div>

        <!-- 迭代6 选题3：有收藏商品降价时顶部提示条（跨全部收藏统计） -->
        <div v-if="overview.priceDroppedCount > 0" class="drop-bar">
          <span class="drop-bar-badge">降</span>
          <span>有 {{ overview.priceDroppedCount }} 件收藏商品已降价</span>
        </div>

        <!-- 分组栏：全部 / 未分组 / 自定义分组（新建 / 改名 / 删除） -->
        <div class="group-bar">
          <div class="group-tabs">
            <button
              type="button"
              class="group-tab"
              :class="{ active: activeGroup === 'all' }"
              @click="switchGroup('all')"
            >
              全部 <span class="cnt">{{ overview.totalCount }}</span>
            </button>
            <button
              type="button"
              class="group-tab"
              :class="{ active: activeGroup === 'ungrouped' }"
              @click="switchGroup('ungrouped')"
            >
              未分组 <span class="cnt">{{ overview.ungroupedCount }}</span>
            </button>

            <!-- 自定义分组：整颗胶囊可点击切换，长按（或右键）弹出「改名 / 删除」 -->
            <button
              v-for="g in groups"
              :key="g.groupId"
              type="button"
              class="group-tab custom-tab"
              :class="{ active: activeGroup === g.groupId, pressing: pressingGroupId === g.groupId }"
              :title="'点击查看该分组，长按（或右键）可改名 / 删除'"
              @click="onGroupClick(g)"
              @pointerdown="onGroupPressStart($event, g)"
              @pointermove="onGroupPressMove"
              @pointerup="onGroupPressEnd"
              @pointerleave="onGroupPressCancel"
              @pointercancel="onGroupPressCancel"
              @contextmenu.prevent="onGroupContextMenu($event, g)"
            >
              <span class="group-tab-name">{{ g.name }}</span>
              <span class="cnt">{{ g.favoriteCount }}</span>
            </button>
          </div>
          <div class="group-actions">
            <span v-if="groups.length" class="group-hint">长按分组可改名 / 删除</span>
            <el-button size="small" class="new-group-btn" @click="openCreateDialog">+ 新建分组</el-button>
          </div>
        </div>
      </div>

      <div v-if="loading" class="state">加载中...</div>

      <div v-else-if="favList.length === 0" class="state empty">
        <el-empty :description="emptyText" />
        <el-button type="danger" @click="router.push('/buyer/goods')">去逛逛</el-button>
      </div>

      <template v-else>
        <div class="fav-grid">
          <div
            v-for="item in favList"
            :key="item.productId"
            class="fav-card"
            :class="{ 'is-off': !item.available }"
            @click="goDetail(item.productId)"
          >
            <div class="fav-image">
              <!-- 收藏接口未强制返回图片，有则展示、无则占位，避免裂图 -->
              <img
                v-if="coverOf(item)"
                :src="getImageUrl(coverOf(item), categoryOf(item), item.name)"
                alt="商品图片"
                @load="handleImageLoad($event, categoryOf(item), item.name)"
                @error="handleImageError($event, categoryOf(item), item.name)"
              />
              <span v-else class="fav-image-ph">{{ (item.name || '商').slice(0, 1) }}</span>
              <!-- 已下架：置灰并标注 -->
              <span v-if="!item.available" class="off-tag">已下架</span>
              <!-- 迭代6：收藏后降价标识 -->
              <span v-if="item.priceDropped" class="drop-tag">已降价</span>
            </div>
            <div class="fav-info">
              <h3 class="fav-name">{{ item.name || '商品已删除' }}</h3>

              <!-- 降价时：现价 + 收藏时价（划线）+ 降幅；未降价只展示现价 -->
              <div v-if="item.priceDropped" class="fav-price-block">
                <div class="fav-price-row">
                  <span class="fav-price">{{ moneyText(item.price) }}</span>
                  <span class="fav-old-price">收藏时价 {{ moneyText(item.snapshotPrice) }}</span>
                </div>
                <div class="fav-drop-amount">降幅 {{ moneyText(item.priceDropAmount) }}</div>
              </div>
              <div v-else class="fav-price">{{ moneyText(item.price) }}</div>

              <div class="fav-group-line">
                <span v-if="item.groupName" class="fav-group-name">{{ item.groupName }}</span>
                <span v-else class="fav-group-name muted">未分组</span>
              </div>

              <div class="fav-op">
                <!-- 移入分组：未分组(0) + 各分组；切换后调移动接口并刷新 -->
                <el-select
                  :model-value="groupValue(item)"
                  size="small"
                  class="group-select"
                  title="移入分组"
                  @click.stop
                  @change="val => handleMoveGroup(item, val)"
                >
                  <!-- 后端 Long 统一序列化为字符串（如 groupId: "4"），这里转成数字与 groupValue 对齐，否则下拉只显示原始 id 不显示分组名 -->
                  <el-option :value="0" label="未分组" />
                  <el-option v-for="g in groups" :key="g.groupId" :value="Number(g.groupId)" :label="g.name" />
                </el-select>
                <el-button link type="danger" @click.stop="handleRemove(item)">取消收藏</el-button>
              </div>
            </div>
          </div>
        </div>

        <!-- 分页器 -->
        <div class="pagination-wrap">
          <el-pagination
            background
            layout="prev, pager, next"
            :total="total"
            :page-size="queryParams.size"
            :current-page="queryParams.page"
            @current-change="handlePageChange"
          />
        </div>
      </template>
    </main>

    <!-- 底部 -->
    <BuyerFooter />

    <!-- 新建 / 重命名分组弹窗 -->
    <el-dialog
      v-model="groupDialog.visible"
      :title="groupDialog.mode === 'create' ? '新建分组' : '重命名分组'"
      width="420px"
      append-to-body
      @closed="resetGroupDialog"
    >
      <div class="group-dialog-body">
        <el-input
          v-model="groupDialog.name"
          maxlength="20"
          show-word-limit
          placeholder="请输入分组名称（1~20 个字符）"
          @keyup.enter="submitGroupDialog"
        />
        <p class="group-dialog-tip">最多创建 20 个分组；名称不能是「全部」「未分组」，也不能与已有分组重名。</p>
      </div>
      <template #footer>
        <el-button @click="groupDialog.visible = false">取消</el-button>
        <el-button type="danger" :loading="groupDialog.submitting" @click="submitGroupDialog">确定</el-button>
      </template>
    </el-dialog>

    <!-- 分组长按（或右键）操作菜单：改名 / 删除 -->
    <div
      v-if="groupMenu.visible"
      ref="groupMenuRef"
      class="group-menu"
      :style="{ left: groupMenu.x + 'px', top: groupMenu.y + 'px' }"
      @pointerdown.stop
      @contextmenu.prevent
    >
      <button type="button" class="group-menu-item" @click="onMenuRename">改名</button>
      <button type="button" class="group-menu-item danger" @click="onMenuDelete">删除</button>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import { resolveProductImage, handleProductImageError, handleProductImageLoad, categoryOfItem, fillMissingCategory } from '@/utils/productImage'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getFavoriteList,
  getProductDetail,
  removeFavorite,
  getFavoriteGroups,
  createFavoriteGroup,
  renameFavoriteGroup,
  deleteFavoriteGroup,
  moveFavoriteGroup
} from '@/api/buyer'
import BuyerHeader from '@/components/BuyerHeader.vue'

const router = useRouter()

const loading = ref(false)
const favList = ref([])
const total = ref(0)
const groups = ref([])

// 分组概览计数（由 GET /buyer/favorite-groups 返回，跨全部收藏统计）
const overview = reactive({
  totalCount: 0,
  ungroupedCount: 0,
  priceDroppedCount: 0
})

// 当前筛选：'all' 全部 | 'ungrouped' 未分组 | number 指定分组 id
const activeGroup = ref('all')

const queryParams = ref({
  page: 1,
  size: 10
})

// 空态文案：没有任何收藏 vs 当前分组暂无收藏
const emptyText = computed(() => {
  if (activeGroup.value === 'all') return '还没有收藏任何商品'
  if (Number(overview.totalCount) === 0) return '还没有收藏任何商品'
  return '该分组暂无收藏'
})

// 兼容后端可能的不同图片字段命名
function coverOf(item) {
  return item?.image || item?.mainImage || item?.imageUrl || item?.cover || ''
}

// 收藏接口不返回 categoryId：先取接口自带/本地缓存，缺失的由 fillMissingCategory 现查补全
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

// 金额展示：价格可能为 null（商品已删除），统一保留两位小数
function moneyText(value) {
  if (value === null || value === undefined || value === '') return '—'
  const n = Number(value)
  if (!Number.isFinite(n)) return '—'
  return `¥${n.toFixed(2)}`
}

// 卡片上「移入分组」下拉的当前值：未分组映射为 0
function groupValue(item) {
  return item.groupId === null || item.groupId === undefined ? 0 : Number(item.groupId)
}

async function loadGroups() {
  const res = (await getFavoriteGroups()) || {}
  groups.value = Array.isArray(res.list) ? res.list : []
  overview.totalCount = Number(res.totalCount ?? 0)
  overview.ungroupedCount = Number(res.ungroupedCount ?? 0)
  overview.priceDroppedCount = Number(res.priceDroppedCount ?? 0)
}

async function loadFavorites() {
  const params = {
    page: queryParams.value.page,
    size: queryParams.value.size
  }
  if (activeGroup.value === 'ungrouped') params.groupId = 0
  else if (activeGroup.value !== 'all') params.groupId = activeGroup.value
  const res = await getFavoriteList(params)
  favList.value = res?.list || []
  total.value = res?.total || 0
  // 补全缺失的品类，让兜底图能匹配到对应品类的真实照片
  fillMissingCategory(favList.value, getProductDetail)
}

// 同时刷新分组概览与收藏列表（删除 / 移动 / 收藏变化后用）
async function refreshAll() {
  try {
    await Promise.all([loadGroups(), loadFavorites()])
  } catch (e) {
    ElMessage.error(e.message || '获取收藏数据失败')
  }
}

// 切换分组：页码重置为 1，按 groupId 重新请求列表
async function switchGroup(value) {
  if (activeGroup.value === value) return
  activeGroup.value = value
  queryParams.value.page = 1
  loading.value = true
  try {
    await loadFavorites()
  } catch (e) {
    ElMessage.error(e.message || '获取收藏列表失败')
    favList.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

// 取消收藏：成功后刷新列表与分组计数，避免整页刷新
async function handleRemove(item) {
  try {
    await removeFavorite(item.productId)
    ElMessage.success('已取消收藏')
    // 若当前页只剩这一条且不是第一页，回退一页
    if (favList.value.length === 1 && queryParams.value.page > 1) {
      queryParams.value.page -= 1
    }
    await refreshAll()
  } catch (e) {
    ElMessage.error(e.message || '取消收藏失败')
  }
}

// 移动收藏到分组 / 移回未分组
async function handleMoveGroup(item, val) {
  const target = val === 0 || val === null || val === undefined ? null : val
  if ((item.groupId ?? null) === target) return
  try {
    await moveFavoriteGroup(item.productId, target)
    ElMessage.success(target === null ? '已移到未分组' : '已移入分组')
    await refreshAll()
  } catch (e) {
    ElMessage.error(e.message || '移动分组失败')
  }
}

// ================= 分组长按 / 右键操作菜单（改名 / 删除） =================
// 需求：分组胶囊不再平铺「改名 / 删除」小字（会挤压换行、最后一个显示不全），
// 改为长按（触屏/鼠标按住约 500ms）或右键该分组，就近弹出改名 / 删除菜单。
const LONG_PRESS_MS = 500
const groupMenuRef = ref(null)
const groupMenu = reactive({ visible: false, x: 0, y: 0, group: null })
const pressingGroupId = ref(null)
let pressTimer = null
let pressStart = { x: 0, y: 0 }
let pressTarget = null
let longPressFired = false // 长按已触发：忽略随后的 click，避免顺带切分组

function clearGroupPress() {
  if (pressTimer) {
    clearTimeout(pressTimer)
    pressTimer = null
  }
  pressingGroupId.value = null
  pressTarget = null
}

// 长按计时器到点后调用：按按钮位置定位菜单，靠近视口右/下边缘时翻转到内侧
function openGroupMenu(target, g) {
  const btn = target && target.closest ? target.closest('.group-tab') : null
  const rect = btn ? btn.getBoundingClientRect() : null
  const menuW = 112
  const menuH = 84
  let x = rect ? rect.left : 8
  let y = rect ? rect.bottom + 6 : 8
  x = Math.min(Math.max(8, x), window.innerWidth - menuW - 8)
  if (y + menuH > window.innerHeight - 8) {
    y = Math.max(8, (rect ? rect.top - menuH - 6 : 8))
  }
  groupMenu.group = g
  groupMenu.x = x
  groupMenu.y = y
  groupMenu.visible = true
  // 用 document 的 pointerdown 关闭（而不是 click）：长按抬起后的 click 不会误关菜单
  document.addEventListener('pointerdown', onDocPointerDown, true)
}

function closeGroupMenu() {
  groupMenu.visible = false
  groupMenu.group = null
  document.removeEventListener('pointerdown', onDocPointerDown, true)
}

function onDocPointerDown(e) {
  const el = groupMenuRef.value
  if (el && el.contains(e.target)) return
  closeGroupMenu()
}

function onGroupPressStart(e, g) {
  // 只响应鼠标左键 / 触摸 / 触控笔
  if (e.pointerType === 'mouse' && e.button !== 0) return
  clearGroupPress()
  longPressFired = false
  pressingGroupId.value = g.groupId
  pressStart = { x: e.clientX, y: e.clientY }
  pressTarget = e.target
  pressTimer = setTimeout(() => {
    pressTimer = null
    longPressFired = true
    pressingGroupId.value = null
    openGroupMenu(pressTarget, g)
  }, LONG_PRESS_MS)
}

function onGroupPressMove(e) {
  // 按住后手指/鼠标移动超过 10px 视为滚动或拖拽，取消长按
  if (!pressTimer) return
  const dx = e.clientX - pressStart.x
  const dy = e.clientY - pressStart.y
  if (Math.hypot(dx, dy) > 10) onGroupPressCancel()
}

function onGroupPressEnd() {
  const fired = longPressFired
  clearGroupPress()
  // click 在 pointerup 后同步派发，这里用宏任务延后复位标记
  if (fired) setTimeout(() => { longPressFired = false }, 0)
}

function onGroupPressCancel() {
  const fired = longPressFired
  clearGroupPress()
  if (fired) setTimeout(() => { longPressFired = false }, 0)
}

// 右键（桌面端快捷方式）：直接弹菜单，不走长按计时
function onGroupContextMenu(e, g) {
  clearGroupPress()
  openGroupMenu(e.target, g)
}

// 点击分组：长按 / 右键触发过菜单的这一次不切换分组
function onGroupClick(g) {
  if (longPressFired) return
  switchGroup(g.groupId)
}

function onMenuRename() {
  const g = groupMenu.group
  closeGroupMenu()
  if (g) openRenameDialog(g)
}

function onMenuDelete() {
  const g = groupMenu.group
  closeGroupMenu()
  if (g) handleDeleteGroup(g)
}

onBeforeUnmount(() => {
  clearGroupPress()
  closeGroupMenu()
})

// ================= 分组弹窗 =================
const groupDialog = reactive({
  visible: false,
  mode: 'create', // create | rename
  targetId: null,
  name: '',
  submitting: false
})

function resetGroupDialog() {
  groupDialog.mode = 'create'
  groupDialog.targetId = null
  groupDialog.name = ''
  groupDialog.submitting = false
}

function openCreateDialog() {
  resetGroupDialog()
  groupDialog.visible = true
}

function openRenameDialog(g) {
  resetGroupDialog()
  groupDialog.mode = 'rename'
  groupDialog.targetId = g.groupId
  groupDialog.name = g.name || ''
  groupDialog.visible = true
}

// 新建 / 重命名提交：前端先做一轮校验，后端 message 直接展示
async function submitGroupDialog() {
  if (groupDialog.submitting) return
  const name = String(groupDialog.name || '').trim()
  if (name.length < 1 || name.length > 20) {
    ElMessage.warning('分组名称长度需为 1~20 个字符')
    return
  }
  if (name === '全部' || name === '未分组') {
    ElMessage.warning('分组名称不可使用「全部」或「未分组」')
    return
  }
  groupDialog.submitting = true
  try {
    if (groupDialog.mode === 'create') {
      await createFavoriteGroup({ name })
      ElMessage.success('已创建分组')
    } else {
      await renameFavoriteGroup(groupDialog.targetId, { name })
      ElMessage.success('分组已重命名')
    }
    groupDialog.visible = false
    await refreshAll()
  } catch (e) {
    ElMessage.error(e.message || '保存分组失败')
  } finally {
    groupDialog.submitting = false
  }
}

// 删除分组：二次确认，组内收藏回到未分组（不会取消收藏）
async function handleDeleteGroup(g) {
  try {
    await ElMessageBox.confirm(
      `删除分组「${g.name}」后，组内收藏将移到未分组，不会取消收藏。`,
      '删除分组',
      { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning' }
    )
  } catch {
    return
  }
  try {
    await deleteFavoriteGroup(g.groupId)
    ElMessage.success('分组已删除')
    if (activeGroup.value === g.groupId) {
      activeGroup.value = 'all'
      queryParams.value.page = 1
    }
    await refreshAll()
  } catch (e) {
    ElMessage.error(e.message || '删除分组失败')
  }
}

function handlePageChange(page) {
  queryParams.value.page = page
  loadFavorites().catch(e => ElMessage.error(e.message || '获取收藏列表失败'))
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function goDetail(productId) {
  router.push(`/buyer/goods/detail/${productId}`)
}

onMounted(() => {
  loading.value = true
  Promise.all([loadGroups(), loadFavorites()])
    .catch(e => ElMessage.error(e.message || '获取收藏数据失败'))
    .finally(() => {
      loading.value = false
    })
})
</script>

<style scoped>
.fav-page {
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
.panel-head { background: #fff; padding: 30px 40px 0; }
.title-row {
  display: flex; align-items: baseline; justify-content: space-between;
}
.page-title { font-size: 20px; margin: 0; font-weight: 500; }
.page-tip { font-size: 12px; color: #999; }

/* 迭代6：降价提示条 */
.drop-bar {
  display: flex; align-items: center; gap: 8px; margin-top: 16px;
  padding: 10px 14px; background: #fff5f5; border: 1px solid #ffd6d6;
  color: #e60012; font-size: 13px; border-radius: 2px;
}
.drop-bar-badge {
  display: inline-flex; align-items: center; justify-content: center;
  width: 20px; height: 20px; background: #e60012; color: #fff;
  font-size: 12px; border-radius: 50%; flex: none;
}

/* 迭代6：分组栏 */
.group-bar {
  display: flex; align-items: flex-start; justify-content: space-between; gap: 16px;
  margin-top: 18px; padding: 16px 0; border-top: 1px solid #f0f0f0;
}
.group-tabs { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; flex: 1; min-width: 0; }
.group-tab {
  height: 32px; padding: 0 14px; font-size: 13px; color: #333;
  background: #fff; border: 1px solid #ddd; border-radius: 16px;
  cursor: pointer; transition: all 0.15s; white-space: nowrap;
}
.group-tab:hover { border-color: #e60012; color: #e60012; }
.group-tab.active { border-color: #e60012; color: #e60012; background: #fff5f5; font-weight: 500; }
.group-tab .cnt { color: #999; font-size: 12px; margin-left: 2px; }
.group-tab.active .cnt { color: #e60012; }

/* 自定义分组：纯胶囊按钮（不再内嵌改名/删除小字），长按/右键弹操作菜单 */
.group-tab.custom-tab {
  display: inline-flex; align-items: center; gap: 2px; flex: none;
  max-width: 180px;
  user-select: none; -webkit-user-select: none; -webkit-touch-callout: none;
  touch-action: manipulation;
}
.group-tab.custom-tab .group-tab-name {
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.group-tab.custom-tab .cnt { flex: none; }
/* 按住期间轻微回缩，提示正在触发长按（不影响短按点击切换） */
.group-tab.custom-tab.pressing { transform: scale(0.96); border-color: #e60012; }

.group-actions { display: flex; align-items: center; gap: 12px; flex: none; }
.group-hint { font-size: 12px; color: #bbb; white-space: nowrap; }
.new-group-btn { flex: none; }

/* 长按 / 右键操作菜单 */
.group-menu {
  position: fixed; z-index: 3000; min-width: 112px; padding: 4px 0;
  background: #fff; border: 1px solid #f0f0f0; border-radius: 8px;
  box-shadow: 0 6px 20px rgba(0, 0, 0, 0.12);
  user-select: none; -webkit-user-select: none;
}
.group-menu-item {
  display: block; width: 100%; padding: 9px 16px; border: none; background: none;
  text-align: left; font-size: 13px; color: #333; cursor: pointer;
}
.group-menu-item:hover { background: #f5f5f5; color: #e60012; }
.group-menu-item.danger { color: #e60012; }
.group-menu-item.danger:hover { background: #fff5f5; }

.state { text-align: center; padding: 80px 0; color: #999; background: #fff; }
.empty { display: flex; flex-direction: column; align-items: center; gap: 20px; }

/* 收藏卡片网格（与商品列表卡片保持一致） */
.fav-grid {
  display: grid; grid-template-columns: repeat(4, 1fr); gap: 20px;
  background: #fff; padding: 24px 40px 10px;
}
.fav-card {
  background: #fff; cursor: pointer; transition: transform 0.2s, box-shadow 0.2s;
  display: flex; flex-direction: column; border: 1px solid #f2f2f2;
}
.fav-card:hover { transform: translateY(-4px); box-shadow: 0 8px 24px rgba(0,0,0,0.08); }

.fav-image {
  position: relative; width: 100%; aspect-ratio: 1; background: #fafafa;
  display: flex; justify-content: center; align-items: center;
}
.fav-image img { width: 100%; height: 100%; object-fit: contain; }
.fav-image-ph { color: #e0e0e0; font-size: 56px; font-weight: 500; user-select: none; }
/* 已下架：图片整体置灰 */
.fav-card.is-off .fav-image img { opacity: 0.45; }
/* 已下架：名称与价格同步弱化，和购物车里「已下架」的处理保持一致 */
.fav-card.is-off .fav-name,
.fav-card.is-off .fav-price,
.fav-card.is-off .fav-image-ph { color: #c0c0c0; }
.off-tag {
  position: absolute; left: 0; top: 0; background: rgba(0,0,0,0.55); color: #fff;
  font-size: 12px; padding: 4px 10px; letter-spacing: 1px;
}
/* 已降价角标 */
.drop-tag {
  position: absolute; right: 0; top: 0; background: #e60012; color: #fff;
  font-size: 12px; padding: 4px 10px; font-weight: 500;
}

.fav-info { padding: 16px; display: flex; flex-direction: column; flex: 1; }
.fav-name {
  font-size: 15px; color: #333; margin: 0 0 10px; font-weight: 500;
  display: -webkit-box; -webkit-line-clamp: 2; line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden;
}
.fav-price-row { display: flex; align-items: baseline; gap: 8px; flex-wrap: wrap; }
.fav-price { color: #e60012; font-size: 18px; font-weight: bold; margin-top: auto; }
.fav-old-price { color: #999; font-size: 12px; text-decoration: line-through; }
.fav-drop-amount { color: #e60012; font-size: 12px; margin-top: 4px; }
.fav-group-line { margin-top: 8px; font-size: 12px; color: #999; }
.fav-group-name {
  display: inline-block; padding: 1px 8px; background: #f5f5f5; color: #666;
  border-radius: 2px; max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.fav-group-name.muted { color: #bbb; }

.fav-op { margin-top: 10px; display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.group-select { width: 108px; }

/* 分页 */
.pagination-wrap {
  display: flex; justify-content: center; margin-top: 0;
  background: #fff; padding: 20px 40px 30px;
}

/* 分组弹窗 */
.group-dialog-body { padding: 4px 0; }
.group-dialog-tip { margin: 10px 0 0; font-size: 12px; color: #999; line-height: 1.6; }

/* 底部 */

/* 响应式调整（与商品列表一致） */
@media (max-width: 1024px) { .fav-grid { grid-template-columns: repeat(3, 1fr); } }
@media (max-width: 768px) { .fav-grid { grid-template-columns: repeat(2, 1fr); } .group-hint { display: none; } }
</style>
