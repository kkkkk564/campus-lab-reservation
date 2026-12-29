<template>
  <!-- 两层结构：
       1) .auth-card 卡片本体（z-index: 2），类名随 login 切换
       2) 卡内第一层 .auth-card__aura 是跟随鼠标的高光，必须排在 <slot> 之前，
          且子内容在 CSS 里被统一抬到 z-index: 1，否则会盖住表单的点击区域
       光晕背景不在这里挂：由 App.vue 统一挂在路由出口之外（登录↔注册切换不重建），
       AuthBackground 写入的 --px/--py 落在 .app-root 上，靠 CSS 变量继承给卡片高光用。 -->
  <div class="auth-flow" :class="{ 'is-scroll': scroll }" ref="rootEl">
    <div class="auth-card" :class="{ 'login-card': login, 'register-card': !login, 'is-shake': shake }">
      <!-- 跟随鼠标的高光层：颜色由 auth.css 的 radial-gradient 提供，中心点读的是
           AuthBackground 写在祖先上的 --px/--py；登录失败时 .is-shake 也只抖这一层，
           这样不会和卡片自身的入场动画抢 transform -->
      <div class="auth-card__aura"></div>
      <slot />
    </div>
  </div>
</template>

<script setup>
/* 未登录页面外壳：光晕玻璃卡片的统一结构
   与 App.vue 的约定（重要，改动前先看这里）：
   - 根元素类名保持 .login-card / .register-card，App.vue 的 card-swap 转场靠它选中卡片
   - 根元素是 .auth-flow（满高铺满），所以转场的整体淡入淡出落在背景上；
     卡片自身的入场交给子元素的 .auth-rise 交错动画，两者属性不重叠、不会互相打断
   - AuthBackground 不挂在卡片之前：曾在这里直接写过 <AuthBackground /> 但没 import，
      只会渲染成一个空的自定义标签 + 控制台 Vue warn；背景统一由 App.vue 根级实例提供。
      卡片高光读的 --px/--py 也由那一层写到 .app-root 上，继承链不受影响。 */

/* 补充说明（避免与上文误读）：
   - .login-card / .register-card 实际挂在内层 .auth-card 上，不在根元素 .auth-flow 上；
     转场类挂在 .auth-flow，靠后代选择器选中卡片，所以卡片必须留着这两个类名。
   - 卡片入场在全局 auth.css 里是「只动 transform」的 auth-card-in 关键帧，
     加上 card-swap 转场同样只改 transform，所以全程没有任何一边改 opacity，
     中断时不会停在「看不见」的状态。
   - 组件自身没有 <style>：样式统一在 assets/auth.css，因为 App.vue 的转场选择器
     必须跨组件命中 .login-card，写进 scoped 会带 data 属性而选不中。
   本组件的 props 契约（三个布尔，全部由父级视图控制）：
   - login  ：true 渲染登录形态（类名 login-card），false 为注册形态
   - scroll ：注册页长表单用，允许整页纵向滚动而不强制垂直居中
   - shake  ：父级给 true 时播放一次"登录失败"抖动，父级自行延时复位 */
defineProps({
  login: { type: Boolean, default: false },
  scroll: { type: Boolean, default: false },
  shake: { type: Boolean, default: false }
})
</script>
