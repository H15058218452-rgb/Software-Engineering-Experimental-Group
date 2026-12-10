<!--
  ============================================================
  接口自测页（内部联调工具，不是卖家功能）
  ============================================================

  【怎么打开】
  浏览器直接手输：http://localhost:5173/dev/console
  卖家端左侧菜单里没有入口，只能手输地址；不登录也能打开（故意不加鉴权，
  因为「不带 token 返回 401」本身就是要测的一条）。

  【路由在哪注册的】
  frontend/src/router/seller.js 末尾那条顶层路由 path: '/dev/console'。
  它是顶层路由、不在 /seller 的 children 里，所以不会套卖家布局、不进卖家菜单。
  router/index.js 是 [...buyerRoutes, ...sellerRoutes] 摊开的，不需要改它。

  【用来测什么】
  - Feed 商品：GET /api/agent/feed?page=&size=
  - Cart 购物车：POST /carts、GET/PUT /carts/{id}、POST /carts/{id}/cancel
  - Chat 问答：POST /api/agent/chat
  每栏都能一键复制 curl，粘给别人在自己电脑上复现同一次请求。

  【使用注意】
  1) API Key 填后端登记的 token；留空就发，会返回 401，这是预期结果。
  2) Cart 那栏必须把顶部「后端地址」填成 http://localhost:8080，
     因为 /carts 不带 /api 前缀，vite 只代理 /api/**，不填会打到前端页面上；
     同时后端要允许 localhost:5173 跨域。
  3) Feed / Chat 带 /api，后端地址留空即可走同源代理。

  【迭代结束后怎么删】
  1) 删掉整个目录 frontend/src/views/dev/
  2) 删掉 router/seller.js 末尾那条 /dev/console 路由（连同上面两行注释）
  然后跑一次 vite build，产物里不再有 Console 的 chunk 就说明删干净了。
  ============================================================
-->

<template>
  <div class="page">
    <div class="head">
      <h2>接口自测</h2>
      <span class="note">内部联调工具，不在卖家菜单里，迭代结束后连同 views/dev 一起删掉</span>
    </div>

    <div class="cfg">
      <div class="f">
        <label>API Key</label>
        <input v-model.trim="apiKey" placeholder="Bearer token；留空等于不带鉴权，可用来验 401" />
      </div>
      <div class="f">
        <label>后端地址</label>
        <input v-model.trim="baseUrl" placeholder="留空 = 同源（走 /api 代理）；测 /carts 必须填 http://localhost:8080" />
      </div>
      <div class="f narrow">
        <label>API-Version</label>
        <input v-model.trim="apiVersion" />
      </div>
    </div>

    <div class="tabs">
      <button
        v-for="t in TABS"
        :key="t.key"
        :class="{ on: tab === t.key }"
        @click="tab = t.key"
      >{{ t.label }}</button>
    </div>

    <div class="pane">
      <!-- Feed -->
      <template v-if="tab === 'feed'">
        <div class="row">
          <div class="f tiny">
            <label>page</label>
            <input v-model.number="feedPage" type="number" min="1" />
          </div>
          <div class="f tiny">
            <label>size（上限 100）</label>
            <input v-model.number="feedSize" type="number" min="1" max="100" />
          </div>
        </div>
        <p class="hint">GET /api/agent/feed · 一个 SKU 一条；price 应是整数分（8900 不是 89.00）；九字段缺一即不合格。</p>
      </template>

      <!-- Cart -->
      <template v-else-if="tab === 'cart'">
        <div class="row">
          <div class="f">
            <label>操作</label>
            <select v-model="cartOp">
              <option value="create">创建 POST /carts</option>
              <option value="get">查询 GET /carts/{id}</option>
              <option value="put">修改 PUT /carts/{id}</option>
              <option value="cancel">取消 POST /carts/{id}/cancel</option>
            </select>
          </div>
          <div class="f" v-if="cartOp !== 'create'">
            <label>cart id</label>
            <input v-model.trim="cartId" placeholder="cart_xxx" />
          </div>
        </div>
        <div class="f" v-if="cartOp === 'create' || cartOp === 'put'">
          <label>line_items（JSON，修改时是全量替换）</label>
          <textarea v-model="cartBody" rows="5" spellcheck="false"></textarea>
        </div>
        <p class="hint">/carts 不带 /api，vite 只代理 /api，所以这一栏必须在上方填后端地址；后端还要允许 localhost:5173 跨域。</p>
      </template>

      <!-- Chat -->
      <template v-else>
        <div class="row">
          <div class="f">
            <label>session_id</label>
            <input v-model.trim="chatSessionId" />
            <button class="mini" @click="newSession">换一个</button>
          </div>
          <div class="f">
            <label>product_id（可选，如 P-1002-BK）</label>
            <input v-model.trim="chatProductId" />
          </div>
        </div>
        <div class="f">
          <label>question</label>
          <textarea v-model="chatQuestion" rows="3" placeholder="比如：这个保温杯能装汽水吗"></textarea>
        </div>
        <p class="hint">POST /api/agent/chat · 看回答是否基于 feed 真实数据、是否 3 秒内出字、单轮是否不超过 500 字。</p>
      </template>
    </div>

    <div class="btns">
      <button class="go" :disabled="loading" @click="send">{{ loading ? '请求中…' : '发送请求' }}</button>
      <button @click="copyCurl">复制 curl</button>
    </div>

    <div class="block">
      <div class="block-head"><span>请求</span><a @click="copyCurl">复制</a></div>
      <pre>{{ curlText || '（参数还不完整，先补齐上面的输入框）' }}</pre>
    </div>

    <div class="block">
      <div class="block-head">
        <span>响应</span>
        <span v-if="resp.at" class="meta">
          <b :class="resp.ok ? 'ok' : 'bad'">{{ resp.status || '未发出' }}</b>
          <span>{{ resp.ms }} ms</span>
          <a @click="copyResp">复制</a>
        </span>
      </div>
      <pre v-if="resp.at" class="body">{{ resp.text }}</pre>
      <div v-else class="empty">点「发送请求」后看结果</div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted } from 'vue'

const TABS = [
  { key: 'feed', label: 'Feed 商品' },
  { key: 'cart', label: 'Cart 购物车' },
  { key: 'chat', label: 'Chat 问答' }
]

const KEY_LS = 'dev_console_key'
const BASE_LS = 'dev_console_base'

const apiKey = ref('')
const baseUrl = ref('')
const apiVersion = ref('2026-11-19')

const tab = ref('feed')
const loading = ref(false)

const feedPage = ref(1)
const feedSize = ref(50)

const cartOp = ref('create')
const cartId = ref('')
const cartBody = ref(JSON.stringify([{ id: 'P-1002-BK', quantity: 1 }], null, 2))

const chatSessionId = ref('')
const chatProductId = ref('')
const chatQuestion = ref('')

const resp = ref({ at: 0, status: '', ok: false, ms: 0, text: '' })

const uuid = () => (crypto?.randomUUID ? crypto.randomUUID() : `${Date.now()}-${Math.random().toString(16).slice(2)}`)

const newSession = () => { chatSessionId.value = uuid() }

onMounted(() => {
  apiKey.value = localStorage.getItem(KEY_LS) || ''
  baseUrl.value = localStorage.getItem(BASE_LS) || ''
  newSession()
})

watch(apiKey, (v) => localStorage.setItem(KEY_LS, v || ''))
watch(baseUrl, (v) => localStorage.setItem(BASE_LS, v || ''))

const base = computed(() => String(baseUrl.value || '').trim().replace(/\/+$/, ''))
const fullUrl = (path) => `${base.value}${path}`

// 按当前标签和参数拼出请求，JSON 不合法直接抛出给提示
const buildRequest = () => {
  if (tab.value === 'feed') {
    return { method: 'GET', path: `/api/agent/feed?page=${feedPage.value}&size=${feedSize.value}`, body: null }
  }

  if (tab.value === 'cart') {
    if (cartOp.value === 'create') return { method: 'POST', path: '/carts', body: parseJson(cartBody.value) }
    if (!cartId.value) throw { message: '先填 cart id' }
    if (cartOp.value === 'get') return { method: 'GET', path: `/carts/${cartId.value}`, body: null }
    if (cartOp.value === 'put') return { method: 'PUT', path: `/carts/${cartId.value}`, body: parseJson(cartBody.value) }
    return { method: 'POST', path: `/carts/${cartId.value}/cancel`, body: null }
  }

  if (!chatQuestion.value.trim()) throw { message: '先填 question' }
  const context = {}
  if (chatProductId.value) context.product_id = chatProductId.value
  return {
    method: 'POST',
    path: '/api/agent/chat',
    body: { session_id: chatSessionId.value, question: chatQuestion.value.trim(), context }
  }
}

function parseJson(text) {
  const t = String(text || '').trim()
  if (!t) return {}
  try {
    return JSON.parse(t)
  } catch (e) {
    throw { message: `line_items 不是合法 JSON：${e.message}` }
  }
}

const buildHeaders = (spec, idemKey) => {
  const h = { 'API-Version': apiVersion.value }
  if (apiKey.value) h.Authorization = `Bearer ${apiKey.value}`
  if (spec.body != null) h['Content-Type'] = 'application/json'
  if (spec.method === 'POST') h['Idempotency-Key'] = idemKey
  return h
}

const quote = (s) => `'${String(s).replace(/'/g, "'\\''")}'`

const toCurl = (spec, headers) => {
  const lines = [`curl -X ${spec.method} ${quote(fullUrl(spec.path))}`]
  Object.entries(headers).forEach(([k, v]) => lines.push(`  -H ${quote(`${k}: ${v}`)}`))
  if (spec.body != null) lines.push(`  -d ${quote(JSON.stringify(spec.body))}`)
  return lines.join(' \\\n')
}

const preview = computed(() => {
  try { return buildRequest() } catch { return null }
})

const curlText = computed(() => (preview.value ? toCurl(preview.value, buildHeaders(preview.value, uuid())) : ''))

async function send() {
  let spec
  try {
    spec = buildRequest()
  } catch (e) {
    resp.value = { at: Date.now(), status: '', ok: false, ms: 0, text: e.message || '参数不完整' }
    return
  }

  const headers = buildHeaders(spec, uuid())
  loading.value = true
  const started = performance.now()
  try {
    const res = await fetch(fullUrl(spec.path), {
      method: spec.method,
      headers,
      body: spec.body != null ? JSON.stringify(spec.body) : undefined
    })
    const text = await res.text()
    resp.value = {
      at: Date.now(),
      status: res.status,
      ok: res.ok,
      ms: Math.round(performance.now() - started),
      text: pretty(text)
    }
  } catch (e) {
    resp.value = {
      at: Date.now(),
      status: '',
      ok: false,
      ms: Math.round(performance.now() - started),
      text: `请求没发出去：${e.message}\n\n依次查：\n1) 后端起了吗（8080）\n2) 路径前缀对不对（feed/chat 带 /api，cart 不带）\n3) 跨域时后端是否放行 5173`
    }
  } finally {
    loading.value = false
  }
}

function pretty(t) {
  const s = String(t || '')
  try {
    return JSON.stringify(JSON.parse(s), null, 2)
  } catch {
    return s || '（空响应）'
  }
}

async function copy(text) {
  if (!text) return
  try {
    await navigator.clipboard.writeText(text)
  } catch {
    const el = document.createElement('textarea')
    el.value = text
    document.body.appendChild(el)
    el.select()
    document.execCommand('copy')
    document.body.removeChild(el)
  }
}

const copyCurl = () => copy(curlText.value)
const copyResp = () => copy(resp.value.text)
</script>

<style scoped>
.page { min-height: 100vh; background: #f5f6f8; padding: 24px; box-sizing: border-box; font-size: 14px; color: #303133; }
.head { display: flex; align-items: baseline; gap: 12px; margin-bottom: 16px; }
.head h2 { margin: 0; font-size: 18px; }
.note { font-size: 12px; color: #909399; }

.cfg { display: flex; flex-wrap: wrap; gap: 12px; background: #fff; border: 1px solid #ebeef5; border-radius: 6px; padding: 14px; }
.f { display: flex; flex-direction: column; gap: 6px; min-width: 260px; flex: 1; }
.f.narrow { flex: 0 0 150px; min-width: 150px; }
.f.tiny { flex: 0 0 130px; min-width: 130px; }
label { font-size: 12px; color: #666; }

input, select, textarea {
  width: 100%; box-sizing: border-box; padding: 7px 9px; font-size: 13px;
  border: 1px solid #dcdfe6; border-radius: 4px; background: #fff; color: #303133; font-family: inherit;
}
textarea { font-family: Consolas, Monaco, monospace; line-height: 1.5; resize: vertical; }
input:focus, select:focus, textarea:focus { outline: none; border-color: #c7000b; }

.tabs { display: flex; gap: 6px; margin: 14px 0 0; }
.tabs button {
  border: 1px solid #dcdfe6; background: #fff; color: #606266;
  padding: 7px 16px; border-radius: 4px 4px 0 0; cursor: pointer; font-size: 13px;
}
.tabs button.on { background: #c7000b; border-color: #c7000b; color: #fff; }

.pane { background: #fff; border: 1px solid #ebeef5; border-radius: 0 6px 6px 6px; padding: 14px; }
.row { display: flex; flex-wrap: wrap; gap: 12px; margin-bottom: 10px; }
.row .f { min-width: 180px; }
.hint { margin: 6px 0 0; font-size: 12px; color: #909399; line-height: 1.7; }
.mini { margin-top: 6px; padding: 4px 10px; font-size: 12px; border: 1px solid #dcdfe6; background: #fff; border-radius: 4px; cursor: pointer; color: #606266; width: auto; }

.btns { display: flex; gap: 10px; margin: 14px 0; }
.btns button { padding: 8px 20px; font-size: 13px; border-radius: 4px; cursor: pointer; border: 1px solid #dcdfe6; background: #fff; color: #303133; }
.btns .go { background: #c7000b; border-color: #c7000b; color: #fff; }
.btns .go:disabled { opacity: .6; cursor: not-allowed; }

.block { background: #fff; border: 1px solid #ebeef5; border-radius: 6px; margin-bottom: 12px; overflow: hidden; }
.block-head { display: flex; justify-content: space-between; align-items: center; padding: 8px 12px; background: #fafafa; border-bottom: 1px solid #ebeef5; font-size: 13px; color: #606266; }
.block-head .meta { display: flex; align-items: center; gap: 12px; font-size: 12px; color: #909399; }
.block-head a { color: #c7000b; cursor: pointer; font-size: 12px; }
.block-head a:hover { text-decoration: underline; }
.ok { color: #67c23a; }
.bad { color: #c7000b; }

pre { margin: 0; padding: 12px; font-family: Consolas, Monaco, monospace; font-size: 12px; line-height: 1.7; white-space: pre-wrap; word-break: break-all; max-height: 360px; overflow: auto; }
pre.body { background: #fcfcfc; }
.empty { padding: 22px; text-align: center; color: #c0c4cc; font-size: 13px; }
</style>
