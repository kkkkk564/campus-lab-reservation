/**
 * 应用入口：只做装配，不写业务。
 *
 * 装配顺序有讲究：
 * 1. createPinia() 先装 —— 路由守卫、组件里都可能用到 store，Pinia 必须先就绪；
 * 2. router 再装 —— 装上时会立即解析一次当前地址（首次导航），所以必须晚于 Pinia；
 * 3. Element Plus 附带中文语言包 —— 分页器、日期选择器的内置文案才会是中文；
 * 4. 图标全量注册为全局组件 —— 模板里可以直接写 <el-icon><Monitor /></el-icon>。
 *    这一步放在 mount 之前，否则首屏渲染时图标组件还不存在，控制台会报未知组件。
 *
 * 样式顺序不能颠倒：styles.css 是后台的整体设计系统，auth.css 只覆盖登录/注册，
 * 必须排在后面才能生效（见下方注释）。
 */
import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import App from './App.vue'
import router from './router'
import './assets/styles.css'
// 未登录页面（登录 / 注册）的专用设计系统：光晕玻璃 + DeepSeek 品牌蓝。
// 必须放在 styles.css 之后，才能覆盖后台那套「机构藏青」的表单样式。
import './assets/auth.css'
import './assets/material.css'

const app = createApp(App)
/* Pinia 必须在 router 之前：守卫执行时若要用 store（或组件初始化即读 auth），
   晚装会报 "no active Pinia" */
app.use(createPinia())
/* router 装上即开始解析当前地址，守卫此时可能读 localStorage 与 auth store */
app.use(router)
/* locale: zh-cn 覆盖 Element Plus 内置英文文案（分页「条/页」、空状态、日期面板） */
app.use(ElementPlus, { locale: zhCn })
/* 图标逐个注册为全局组件：Element Plus 的图标是独立包，不注册就得在每个页面单独 import */
for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(key, component)
}
/* 挂到 index.html 的 #app 节点；此后首屏由 router 解析出的组件渲染 */
app.mount('#app')
