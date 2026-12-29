<template>
  <!-- AuthShell：与登录页同一个卡片外壳，scroll 表示字段较多、允许卡片内部滚动 -->
  <AuthShell :scroll="true">
    <!-- 左上角返回：注册页是「从登录页过来」的支线，随时可撤回，不做二次确认 -->
    <router-link class="auth-link auth-back" to="/login">返回登录</router-link>

    <div class="auth-brand auth-rise">
      <svg class="auth-logo" viewBox="0 0 64 64" fill="none" xmlns="http://www.w3.org/2000/svg">
        <defs>
          <linearGradient id="labg-reg" x1="8" y1="6" x2="56" y2="58" gradientUnits="userSpaceOnUse">
            <stop stop-color="#5786FE" />
            <stop offset="1" stop-color="#4D6BFE" />
          </linearGradient>
        </defs>
        <rect x="4" y="4" width="56" height="56" rx="17" fill="url(#labg-reg)" />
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
      <h1 class="auth-title">创建学生账号</h1>
      <p class="auth-sub">CAMPUS LAB SYSTEM</p>
    </div>

    <!-- 注册表单：与登录页不同，这里配了 :rules，逐字段在失焦时给格式提示；
         前端校验只为即时反馈，后端 RegisterRequest 的注解才是最终把关者 -->
    <el-form
      ref="formRef"
      class="auth-form"
      :model="form"
      :rules="rules"
      size="large"
      @submit.prevent="doRegister">
      <!-- 第一行：用户名 + 真实姓名，两者都必填 -->
      <div class="auth-row auth-rise" style="animation-delay: 100ms">
        <el-form-item prop="username">
          <span class="auth-field">
            <span class="auth-label">用户名</span>
            <el-input v-model="form.username" placeholder="3~20 个字符" :prefix-icon="User" autocomplete="username" />
          </span>
        </el-form-item>
        <el-form-item prop="name">
          <span class="auth-field">
            <span class="auth-label">真实姓名</span>
            <el-input v-model="form.name" placeholder="最长 20 个字符" autocomplete="name" />
          </span>
        </el-form-item>
      </div>

      <!-- 第二行：密码 + 确认密码。confirm 只在前端比对，不提交给后端 -->
      <div class="auth-row auth-rise" style="animation-delay: 140ms">
        <el-form-item prop="password">
          <span class="auth-field">
            <span class="auth-label">密码</span>
            <el-input
              v-model="form.password"
              type="password"
              placeholder="6~32 位"
              show-password
              :prefix-icon="Lock"
              autocomplete="new-password" />
          </span>
        </el-form-item>
        <el-form-item prop="confirm">
          <span class="auth-field">
            <span class="auth-label">确认密码</span>
            <el-input
              v-model="form.confirm"
              type="password"
              placeholder="再次输入密码"
              show-password
              :prefix-icon="Lock"
              autocomplete="new-password"
              @keyup.enter="doRegister" />
          </span>
        </el-form-item>
      </div>

      <!-- 院系：选填，只限长度；不填则后端把空串归一化为 null 入库 -->
      <el-form-item prop="department" class="auth-rise" style="animation-delay: 180ms">
        <span class="auth-field">
          <span class="auth-label">院系 / 部门</span>
          <el-input v-model="form.department" placeholder="选填，最长 50 个字符" />
        </span>
      </el-form-item>

      <!-- 第三行：手机号 + 邮箱，均为选填；填了才触发格式校验（规则见 rules.phone / rules.email） -->
      <div class="auth-row auth-rise" style="animation-delay: 220ms">
        <el-form-item prop="phone">
          <span class="auth-field">
            <span class="auth-label">手机号</span>
            <el-input v-model="form.phone" placeholder="选填" maxlength="11" autocomplete="tel" />
          </span>
        </el-form-item>
        <el-form-item prop="email">
          <span class="auth-field">
            <span class="auth-label">邮箱</span>
            <el-input v-model="form.email" placeholder="选填" maxlength="100" autocomplete="email" @keyup.enter="doRegister" />
          </span>
        </el-form-item>
      </div>

      <!-- 提交按钮：文案写「注册并登录」，因为注册接口会直接签发令牌（见脚本 doRegister） -->
      <el-button
        class="auth-submit auth-rise"
        :class="{ 'is-success': success }"
        style="animation-delay: 260ms"
        :loading="loading && !success"
        @click="doRegister">
        <span v-if="success" class="auth-submit__check">
          <svg viewBox="0 0 24 24" fill="none" aria-hidden="true">
            <path d="M4.5 12.6l4.6 4.5L19.5 6.8" stroke="#fff" stroke-width="2.4"
              stroke-linecap="round" stroke-linejoin="round" />
          </svg>
          注册成功
        </span>
        <span v-else>注册并登录</span>
      </el-button>
    </el-form>

    <div class="auth-tip auth-rise" style="animation-delay: 300ms">
      已有账号？
      <router-link class="auth-link" to="/login">返回登录</router-link>
    </div>
  </AuthShell>
</template>

<script setup>
/**
 * 注册页（路由 /register，公开页）。
 *
 * 职责：收集注册信息、按 rules 逐字段校验，成功后直接进入登录态并跳 /monitor。
 * 数据来源：POST /api/auth/register（RegisterRequest），响应与登录同构 { token, user }。
 *
 * 为什么注册后不需要再登录一次：后端 register 里写完库就调 jwtUtil.generate 签发令牌，
 * 前端 store 的 register 会走与 login 同一个 applySession，把 token/user 落到 Pinia + localStorage。
 *
 * 关键流程：表单 validate 通过 → auth.register（拦截器已负责错误提示）→ 打勾动画 → 跳转。
 * 注意本页没有任何角色选择：RegisterRequest 里没有 role 字段，服务端写死 STUDENT，防提权。
 */
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
import AuthShell from '../components/AuthShell.vue'
import { useAuthStore } from '../store/auth'

const router = useRouter()
const auth = useAuthStore()
// ---- 表单状态与引用 ----
// formRef：el-form 实例，提交前调 validate() 才需要
const formRef = ref(null)
const loading = ref(false)
const success = ref(false)

/* 系统只有学生与管理员两种身份：自助注册一律创建学生账号。
   管理员账号必须由现管理员在「用户管理」中创建，接口侧也不读取任何客户端传的 role。 */

const form = reactive({
  username: '',
  name: '',
  password: '',
  confirm: '',
  department: '',
  phone: '',
  email: ''
})

/* 每条规则都能在 RegisterRequest 找到对应注解，数值刻意保持一致：
   username 3~20、password 6~32、name 必填且 ≤20、department ≤50、phone/email 选填+格式。
   前端先拦一遍只为即时反馈，后端注解才是最终把关 —— 直接调接口可以绕过这里。 */
const rules = {
  // 对应 @NotBlank + @Size(min=3,max=20)
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { min: 3, max: 20, message: '用户名长度需为 3~20 个字符', trigger: 'blur' }
  ],
  // 对应 @NotBlank + @Size(max=20)：姓名用于列表与审批页展示
  name: [
    { required: true, message: '请输入真实姓名', trigger: 'blur' },
    { max: 20, message: '姓名最长 20 个字符', trigger: 'blur' }
  ],
  // 对应 @NotBlank + @Size(min=6,max=32)；落库前后端用 BCrypt 转哈希，明文不进库
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, max: 32, message: '密码长度需为 6~32 个字符', trigger: 'blur' }
  ],
  // confirm 是纯前端字段：只做两次输入一致性校验（后端没有、也不需要这个字段）
  confirm: [
    { required: true, message: '请再次输入密码', trigger: 'blur' },
    {
      validator: (rule, value, callback) =>
        value === form.password ? callback() : callback(new Error('两次输入的密码不一致')),
      trigger: 'blur'
    }
  ],
  // 对应 @Size(max=50)：只限长度，不设 required
  department: [{ max: 50, message: '院系 / 部门最长 50 个字符', trigger: 'blur' }],
  /* 电话与邮箱选填：留空放行，填了才校验格式（与后端 RegisterRequest 一致）。
     用自定义 validator 而非 type/pattern，避免依赖 async-validator 对空串的处理细节。 */
  phone: [
    {
      validator: (rule, value, callback) =>
        !value || /^1[3-9]\d{9}$/.test(value) ? callback() : callback(new Error('手机号格式不正确')),
      trigger: 'blur'
    }
  ],
  email: [
    {
      validator: (rule, value, callback) =>
        !value || /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value) ? callback() : callback(new Error('邮箱格式不正确')),
      trigger: 'blur'
    },
    { max: 100, message: '邮箱最长 100 个字符', trigger: 'blur' }
  ]
}

/**
 * 提交注册。无参数，读 form；被按钮点击、确认密码框回车、邮箱框回车、表单 submit 调用。
 * 副作用：校验失败时字段下方出现红字；成功改 success 并 620ms 后跳 /monitor（此时已是登录态）。
 * 失败不弹自定义提示 —— code!=0 的 msg（如「用户名已存在」）由 api 拦截器统一展示。
 */
async function doRegister() {
  // 防重复提交：请求中或已成功就直接返回，连点不会产生第二个用户
  if (loading.value || success.value) return
  // 理论上前面的按钮点击才会进来，这里防御 el-form 尚未挂载时调用 validate 报错
  if (!formRef.value) return
  try {
    await formRef.value.validate()
  } catch (e) {
    return /* 表单校验未通过，字段下方已有提示 */
  }
  loading.value = true
  try {
    // 只提交后端需要的字段，不把 confirm 一起发过去
    const { username, name, password, department, phone, email } = form
    const user = await auth.register({ username, name, password, department, phone, email })
    // 后端已签发令牌，store 内部已写入 lab_token / lab_user，这里只需反馈 + 跳转
    success.value = true
    ElMessage.success(`注册成功，欢迎你，${user.name}`)
    setTimeout(() => router.push('/monitor'), 620)
  } catch (e) {
    /* 错误已由拦截器提示 */
  } finally {
    loading.value = false
  }
}
</script>
