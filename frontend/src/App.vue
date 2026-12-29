<template>
  <div class="app-root">
    <!-- 未登录页面的光晕背景放在路由出口之外：
         登录 ↔ 注册切换时背景组件不重建，光斑动画不会从 t=0 重播、指针视差也不会被重置 -->
    <AuthBackground v-if="showAuthBg" />

    <!-- 路由出口：按当前路由渲染登录页 / 注册页 / MainLayout，
         切换时套一层 transition 做卡片淡入淡出（只对登录↔注册启用，见下方 transitionName）。
         注意中间这层 <div class="route-host">：vue-router 4.6 起，插槽里的 Component
         是一个已构造好的 VNode（h(ViewComponent, ...)），把它直接当 <transition> 的子节点时
         mode="out-in" 会卡在离场阶段、新页面永远不挂载（点菜单/登录后必须刷新才显示内容）。
         包一层普通元素（带 key 保证切换触发离场）后 out-in 恢复，且不改变卡片转场的观感。 -->
    <router-view v-slot="{ Component }">
      <transition :name="transitionName" mode="out-in">
        <div :key="route.path" class="route-host">
          <component :is="Component" />
        </div>
      </transition>
    </router-view>
  </div>
</template>

<script setup>
/**
 * 根组件：只做两件事，不含任何业务逻辑。
 *
 * 1. 决定是否画未登录页的光晕背景（showAuthBg）；
 * 2. 决定路由切换用哪种过渡（transitionName）。
 *
 * 数据流：全部来自当前路由 —— useRoute() 拿到 route.path，判断是否属于 AUTH_PATHS。
 * 这里不读 Pinia、不发请求，所以登录前后都能安全渲染。
 *
 * 为什么背景放在 <router-view> 之外：登录页与注册页是两个不同组件，放在页面内部的话
 * 每次切换都会卸载重建。AuthBackground 的光斑位置按窗口尺寸算、动画时间 t 从挂载起累加，
 * 重建会让光斑瞬间回到初始构图、指针视差归中 —— 观感上就是「跳一下」。
 * 提到根组件并只按路径显隐，两张卡片之间切换时背景保持连续。
 *
 * 注意：光晕背景只有这一层。AuthShell.vue 里曾重复挂过一份 <AuthBackground /> 但没 import，
 * 实际只渲染出一个空的自定义标签（并刷 Vue warn），已删除；卡片高光读的 --px/--py
 * 就是本层写到 .app-root 上的，改这里之前先确认 auth.css 里 .auth-card__aura 的取值链。
 */
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import AuthBackground from './components/AuthBackground.vue'

// ---- 背景显隐 ----
/* 需要光晕背景的路径：只有未登录的两页共用这套深色视觉 */
const AUTH_PATHS = ['/login', '/register']

const route = useRoute()
const showAuthBg = computed(() => AUTH_PATHS.includes(route.path))

// ---- 过渡名 ----
/* 只在「登录 ↔ 注册」之间做卡片切换动画。
   进出应用主体（登录 → 大屏 / 退出登录）不加动画：那时背景组件会随路由销毁，
   若一并做淡出会露出页面底色，反而闪一下。'no-anim' 没有任何 CSS 规则，等价于不动画。 */
const transitionName = ref('no-anim')
watch(
  () => route.path,
  (to, from) => {
    transitionName.value = AUTH_PATHS.includes(from) && AUTH_PATHS.includes(to) ? 'card-swap' : 'no-anim'
  }
)
</script>

<style scoped>
/* 根容器：撑满视口高度（内部页面按 100% 计算），并作为背景层的定位上下文 */
.app-root {
  height: 100%;
  position: relative;
  /* 裁掉过渡瞬间的溢出：页面根是满高元素，若给它加位移动画会把底边推出视口，
     溢出一旦上传到 html 就会冒出文档级滚动条（浅色滚动条在深背景上就是一条白条），
     滚动条出现又会让居中内容横向位移，看起来就是"闪一下"。这里直接兜住。 */
  overflow: hidden;
}

/* 路由内容的承载层：必须保留满高，否则 MainLayout 的 .layout-shell（height: 100%）
   会按 auto 高度计算、整个应用壳塌掉；登录页的 .auth-flow 用 min-height: 100% 同理。 */
.route-host {
  height: 100%;
}
</style>

<style>
/* 卡片切换动画。
   位移刻意加在「卡片」而不是「页面根」上：卡片是居中的小盒子，四周有大量留白，
   在留白范围内位移不会产生任何滚动溢出；页面根则只做透明度变化。

   注意：这里必须是「非 scoped 的普通选择器」——过渡类挂在子路由组件的根元素上，
   而 :deep() 只在 scoped 样式块里才会被编译，写在全局块里会生成无效选择器。 */
.card-swap-enter-active,
.card-swap-leave-active {
  transition: opacity 0.3s ease;
}

.card-swap-enter-from,
.card-swap-leave-to {
  opacity: 0;
}

.card-swap-enter-active .login-card,
.card-swap-enter-active .register-card,
.card-swap-leave-active .login-card,
.card-swap-leave-active .register-card {
  transition: transform 0.34s cubic-bezier(0.22, 0.61, 0.36, 1);
}

.card-swap-enter-from .login-card,
.card-swap-enter-from .register-card {
  transform: translateY(16px);
}

.card-swap-leave-to .login-card,
.card-swap-leave-to .register-card {
  transform: translateY(-12px);
}
</style>
