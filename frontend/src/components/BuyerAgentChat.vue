<!--
  买家端智能体问答入口（A4-1 / A4-2）。
  头部「问智能体」按钮打开，调用 POST /api/agent/chat。
  仅登录买家可用：未登录点击时提示并跳转登录页，避免公网匿名调用生成式 AI 服务。
-->
<template>
  <el-dialog
    v-model="visible"
    class="agent-chat-dialog"
    width="560px"
    top="6vh"
    append-to-body
    :close-on-click-modal="false"
    @opened="focusInput"
  >
    <template #header>
      <div class="chat-head">
        <div>
          <div class="chat-title">问智能体</div>
          <div class="chat-sub">基于商城在售商品回答，价格与库存以商品页为准</div>
        </div>
        <button class="new-chat" type="button" @click="resetChat">新对话</button>
      </div>
    </template>

    <div ref="scrollRef" class="chat-body">
      <div v-for="(m, idx) in messages" :key="idx" class="msg" :class="m.role">
        <div class="bubble">
          <div class="text">{{ m.text }}</div>
          <div v-if="m.products && m.products.length" class="product-list">
            <div
              v-for="p in m.products"
              :key="p.productId"
              class="product-card"
              @click="goProduct(p.productId)"
            >
              <img :src="getImageUrl(p.imageUrl)" alt="" @error="onImgError" />
              <div class="p-info">
                <div class="p-name">{{ p.name }}</div>
                <div class="p-meta">
                  <span class="p-price">{{ formatCentsMoney(p.priceCents) }}</span>
                  <span class="p-stock">库存 {{ p.stock ?? 0 }}</span>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>
      <div v-if="loading" class="msg assistant">
        <div class="bubble typing">正在思考…</div>
      </div>
    </div>

    <div class="chat-input">
      <el-input
        ref="inputRef"
        v-model="input"
        type="textarea"
        :rows="2"
        maxlength="200"
        show-word-limit
        placeholder="比如：有适合新生的台灯吗？"
        @keydown.enter.exact.prevent="send"
        @keydown.enter.shift.stop
      />
      <el-button type="danger" :loading="loading" :disabled="!input.trim()" @click="send">
        发送
      </el-button>
    </div>
    <div class="chat-tip">Enter 发送，Shift + Enter 换行 · 回答由 AI 生成，请以商品页信息为准</div>
  </el-dialog>
</template>

<script setup>
import { nextTick, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { chatWithAgent } from '@/api/buyer'
import { formatCentsMoney } from '@/utils/format'
import { STORAGE_KEYS } from '@/constants/storageKeys'

const visible = defineModel({ type: Boolean, default: false })
const router = useRouter()

// 合规：智能问答仅对已登录买家开放，公网匿名用户不提供生成式 AI 服务
watch(visible, (opened) => {
  if (opened && !localStorage.getItem(STORAGE_KEYS.BUYER_TOKEN)) {
    visible.value = false
    ElMessage.warning('请先登录后再使用智能问答')
    router.push('/buyer/login')
  }
})

const SESSION_KEY = 'buyer_agent_session_id'
const input = ref('')
const loading = ref(false)
const scrollRef = ref(null)
const inputRef = ref(null)
const sessionId = ref(getOrCreateSessionId())
const messages = ref([
  {
    role: 'assistant',
    text: '你好，我是商城智能体，可以帮你找商品、看价格和库存。想问什么？'
  }
])

function getOrCreateSessionId() {
  let id = sessionStorage.getItem(SESSION_KEY)
  if (!id) {
    id =
      typeof crypto !== 'undefined' && crypto.randomUUID
        ? crypto.randomUUID()
        : `${Date.now()}-${Math.random().toString(16).slice(2)}`
    sessionStorage.setItem(SESSION_KEY, id)
  }
  return id
}

function resetChat() {
  sessionId.value =
    typeof crypto !== 'undefined' && crypto.randomUUID
      ? crypto.randomUUID()
      : `${Date.now()}-${Math.random().toString(16).slice(2)}`
  sessionStorage.setItem(SESSION_KEY, sessionId.value)
  messages.value = [
    {
      role: 'assistant',
      text: '你好，我是商城智能体，可以帮你找商品、看价格和库存。想问什么？'
    }
  ]
  input.value = ''
  nextTick(() => inputRef.value?.focus())
}

function focusInput() {
  nextTick(() => inputRef.value?.focus())
}

function scrollToBottom() {
  nextTick(() => {
    if (scrollRef.value) {
      scrollRef.value.scrollTop = scrollRef.value.scrollHeight
    }
  })
}

async function send() {
  const text = input.value.trim()
  if (!text || loading.value) return

  messages.value.push({ role: 'user', text })
  input.value = ''
  loading.value = true
  scrollToBottom()

  try {
    const res = await chatWithAgent({ sessionId: sessionId.value, message: text })
    if (res?.sessionId) {
      sessionId.value = res.sessionId
      sessionStorage.setItem(SESSION_KEY, res.sessionId)
    }
    messages.value.push({
      role: 'assistant',
      text: res?.reply || '没有获得回复，请换个问法试试。',
      products: res?.products || []
    })
  } catch (e) {
    messages.value.push({
      role: 'assistant',
      text: e?.message || '服务暂时不可用，请稍后再试。'
    })
  } finally {
    loading.value = false
    scrollToBottom()
  }
}

function goProduct(productId) {
  if (!productId) return
  visible.value = false
  router.push(`/buyer/goods/detail/${productId}`)
}

function getImageUrl(url) {
  if (!url || String(url).trim() === '') {
    return '/no-image.svg'
  }
  const path = String(url)
  if (path.startsWith('http')) return path
  // 交给 vite 的 /uploads、/api 代理或生产环境 Nginx 同源处理，避免写死 localhost:8080
  return path.startsWith('/') ? path : `/${path}`
}

function onImgError(e) {
  if (e.target.src.includes('placeholder.com')) return
  e.target.src = '/no-image.svg'
}

watch(visible, val => {
  if (val) scrollToBottom()
})
</script>

<style scoped>
.chat-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}
.chat-title {
  font-size: 17px;
  font-weight: 700;
  color: #1f2937;
}
.chat-sub {
  margin-top: 4px;
  font-size: 12px;
  color: #8a94a6;
}
.new-chat {
  border: none;
  background: transparent;
  color: #e60012;
  font-size: 12px;
  cursor: pointer;
  padding: 2px 0;
  white-space: nowrap;
}
.chat-body {
  height: 360px;
  overflow-y: auto;
  padding: 8px 4px 4px;
  background: #fafbfc;
  border-radius: 8px;
}
.msg {
  display: flex;
  margin: 10px 4px;
}
.msg.user {
  justify-content: flex-end;
}
.bubble {
  max-width: 84%;
  padding: 10px 12px;
  border-radius: 10px;
  background: #fff;
  border: 1px solid #edf0f4;
  color: #333;
  font-size: 13px;
  line-height: 1.6;
}
.msg.user .bubble {
  background: #e60012;
  border-color: #e60012;
  color: #fff;
}
.text {
  white-space: pre-wrap;
  word-break: break-word;
}
.typing {
  color: #8a94a6;
}
.product-list {
  margin-top: 8px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.product-card {
  display: flex;
  gap: 8px;
  padding: 6px;
  border: 1px solid #edf0f4;
  border-radius: 8px;
  background: #fff;
  cursor: pointer;
}
.product-card:hover {
  border-color: #e60012;
}
.product-card img {
  width: 44px;
  height: 44px;
  object-fit: cover;
  border-radius: 6px;
  background: #f2f3f5;
  flex: 0 0 44px;
}
.p-info {
  min-width: 0;
  flex: 1;
}
.p-name {
  font-size: 12px;
  color: #333;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.p-meta {
  display: flex;
  gap: 8px;
  margin-top: 3px;
  font-size: 11px;
}
.p-price {
  color: #e60012;
  font-weight: 700;
}
.p-stock {
  color: #8a94a6;
}
.chat-input {
  display: flex;
  gap: 8px;
  align-items: flex-end;
  margin-top: 10px;
}
.chat-input :deep(.el-textarea) {
  flex: 1;
}
.chat-tip {
  margin-top: 6px;
  font-size: 11px;
  color: #9aa3b2;
}
</style>

<style>
.agent-chat-dialog {
  max-width: 92vw;
}
.agent-chat-dialog .el-dialog__body {
  padding: 0 20px 16px;
}
</style>
