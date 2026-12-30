import { createApp } from 'vue'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import 'element-plus/theme-chalk/dark/css-vars.css'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import App from './App.vue'
import router from './router'
import './styles/main.css'

import { reportApiError } from './api/http'

const app = createApp(App)
app.config.errorHandler = err => {
  if (!reportApiError(err)) console.error(err)
}
for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(key, component as never)
}
app.use(ElementPlus)
app.use(router)
app.mount('#app')
