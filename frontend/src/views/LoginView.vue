<template>
  <!-- AuthShell：登录/注册共用的整屏卡片外壳（背景 + 居中容器）；shake 传给外壳做失败抖动 -->
  <AuthShell login :shake="shake">
    <!-- 品牌区：logo + 系统名，纯展示，不参与任何表单逻辑 -->
    <div class="auth-brand auth-rise">
      <!-- 内联 SVG：一个"烧瓶 + 节点"的抽象标记，避免额外图片请求 -->
      <svg class="auth-logo" viewBox="0 0 64 64" fill="none" xmlns="http://www.w3.org/2000/svg">
        <defs>
          <linearGradient id="labg" x1="8" y1="6" x2="56" y2="58" gradientUnits="userSpaceOnUse">
            <stop stop-color="#5786FE" />
            <stop offset="1" stop-color="#4D6BFE" />
          </linearGradient>
        </defs>
        <rect x="4" y="4" width="56" height="56" rx="17" fill="url(#labg)" />
        <path
          d="M26 17v10.2L18.9 40.4A4.6 4.6 0 0 0 23 47.2h18a4.6 4.6 0 0 0 4.1-6.8L38 27.2V17"
          stroke="#fff"
          stroke-width="2.4"
          stroke-linecap="round"
          stroke-linejoin="round" />
        <path d="M23 17h18" stroke="#fff" stroke-width="2.4" stroke-linecap="round" />
        <circle cx="32" cy="38.5" r="3.1" fill="#fff" />
        <circle cx="26.4" cy="43.6" r="1.5" fill="#fff" opacity="0.75" />
        <circle cx="37.8" cy="43.6" r="1.5" fill="#fff" opacity="0.75" />
      </svg>
      <h1 class="auth-title">校园实验室预约与状态监控系统</h1>
      <p class="auth-sub">CAMPUS LAB SYSTEM</p>
    </div>

    <!-- 登录表单：这里没有配 el-form 的 :rules，只做「用户名/密码非空」的提交前检查，
         长度、账号是否存在、密码是否正确一律交给后端，避免前后端口径出现两套 -->
    <el-form class="auth-form" :model="form" size="large" @submit.prevent="doLogin">
      <!-- 字段外层 auth-field 用 is-fill 判断标签是否上浮（有值即上浮，纯视觉效果） -->
      <el-form-item class="auth-rise" style="animation-delay: 80ms">
        <span class="auth-field" :class="{ 'is-fill': !!form.username }">
          <span class="auth-label">用户名</span>
          <el-input
            v-model="form.username"
            placeholder="请输入用户名"
            :prefix-icon="User"
            autocomplete="username" />
        </span>
      </el-form-item>

      <!-- 密码框回车直接提交；成功后按钮切成「登录成功」并展示打勾动画（见脚本 success 状态） -->
      <el-form-item class="auth-rise" style="animation-delay: 140ms">
        <span class="auth-field" :class="{ 'is-fill': !!form.password }">
          <span class="auth-label">密码</span>
          <el-input
            v-model="form.password"
            type="password"
            placeholder="请输入密码"
            show-password
            :prefix-icon="Lock"
            autocomplete="current-password"
            @keyup.enter="doLogin" />
        </span>
      </el-form-item>

      <!-- 提交按钮：loading 只在「请求中且尚未成功」时显示，成功后改显示打勾与文案 -->
      <el-button
        class="auth-submit auth-rise"
        :class="{ 'is-success': success }"
        style="animation-delay: 200ms"
        :loading="loading && !success"
        @click="doLogin">
        <span v-if="success" class="auth-submit__check">
          <svg viewBox="0 0 24 24" fill="none" aria-hidden="true">
            <path d="M4.5 12.6l4.6 4.5L19.5 6.8" stroke="#fff" stroke-width="2.4"
              stroke-linecap="round" stroke-linejoin="round" />
          </svg>
          登录成功
        </span>
        <span v-else>登 录</span>
      </el-button>
    </el-form>

    <!-- 底部转场：没有账号去注册页；已登录用户访问本页会被全局守卫直接重定向到 /monitor -->
    <div class="auth-tip auth-rise" style="animation-delay: 250ms">
      还没有账号？
      <router-link class="auth-link" to="/register">注册学生账号</router-link>
    </div>
  </AuthShell>
</template>

<script setup>
/**
 * 登录页（路由 /login，公开页，无需登录即可访问）。
 *
 * 职责：收集用户名 + 密码，调 store 的 auth.login 换令牌，成功后跳 /monitor。
 * 数据来源：POST /api/auth/login，响应 { token, user }，由 store/auth.js 的 applySession
 * 同时写入 Pinia 内存与 localStorage 的 lab_token / lab_user（请求拦截器与路由守卫都读后者）。
 *
 * 关键流程：
 * 1. 非空检查在本地完成（不配 el-form rules，避免与后端 LoginRequest 两套口径打架）；
 * 2. 请求中 loading 防重复提交，失败只播抖动动画 —— 具体错误文案由 api 拦截器统一弹出；
 * 3. 成功先把按钮切成打勾态等 620ms 再 router.push，避免页面跳转过于突兀；
 * 4. 已登录用户访问 /login 会被 router/index.js 的守卫重定向到 /monitor，本页不做判断。
 */
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
import AuthShell from '../components/AuthShell.vue'
import { useAuthStore } from '../store/auth'

const router = useRouter()
const auth = useAuthStore()

// ---- 表单与交互状态 ----
// loading：请求进行中（同时用于防重复提交）；success：已成功，按钮进入打勾态并锁定
const loading = ref(false)
const success = ref(false)
// shake：交给 AuthShell 的抖动开关，失败时置 true，动画结束后复位
const shake = ref(false)
// 只有两个字段，够用就不上 el-form rules —— 非空检查写在 doLogin 里
const form = reactive({ username: '', password: '' })

/* 登录失败：让卡片抖一下，比只弹一条提示更容易被注意到 */
// 先置 false 再在下一帧置 true：连续失败时若直接置 true，值没变化浏览器不会重跑 keyframes
function playShake() {
  shake.value = false
  requestAnimationFrame(() => {
    shake.value = true
    setTimeout(() => (shake.value = false), 520)
  })
}

/**
 * 提交登录。无参数，读 form；被按钮点击、密码框回车、表单 submit 三处调用。
 * 副作用：改 loading/success/shake；成功后 620ms 跳 /monitor；失败不处理文案（拦截器已弹）。
 * 无返回值 —— 调用方不需要知道结果。
 */
async function doLogin() {
  // 请求中或已成功都直接返回，等价于「按钮只生效一次」，防连点产生重复登录请求
  if (loading.value || success.value) return
  if (!form.username || !form.password) {
    ElMessage.warning('请输入用户名和密码')
    playShake()
    return
  }
  loading.value = true
  try {
    const user = await auth.login({ ...form })
    /* 先把按钮切成"成功"态并让打勾动画跑完，再跳转，避免跳转太突兀 */
    success.value = true
    ElMessage.success(`欢迎回来，${user.name}`)
    setTimeout(() => router.push('/monitor'), 620)
  } catch (e) {
    /* 具体错误由 api 拦截器统一提示，这里只补一个视觉反馈 */
    playShake()
  } finally {
    loading.value = false
  }
}
</script>
