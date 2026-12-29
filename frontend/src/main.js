import { createApp } from 'vue'
import App from './App.vue'
import router from './router'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import './style.css'

// 1. 引入 Element Plus 的所有图标
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
// 买家端统一页脚（版权 + ICP 备案号 + 公安联网备案号）
import BuyerFooter from './components/BuyerFooter.vue'

const app = createApp(App)

// 2. 全局注册图标组件
for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(key, component)
}
// 全局注册页脚组件，所有买家页面共用，避免备案号多处维护
app.component('BuyerFooter', BuyerFooter)

app.use(router)
app.use(ElementPlus)
app.mount('#app')