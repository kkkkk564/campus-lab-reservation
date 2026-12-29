<template>
  <div class="profile-page">
    <div class="page-card profile-card">
      <!-- 资料头部：头像取姓名末两字，身份标签类型随角色变化（ADMIN 红 / STUDENT 绿） -->
      <div class="profile-head">
        <el-avatar :size="76" style="background: linear-gradient(135deg, #5786fe 0%, #4d6bfe 100%); font-size: 24px; flex-shrink: 0">
          {{ (user.name || '?').slice(-2) }}
        </el-avatar>
        <div class="profile-main">
          <div class="profile-name">
            <h3>{{ user.name }}</h3>
            <el-tag :type="roleTagType" size="small">{{ roleText }}</el-tag>
          </div>
          <!-- 元信息：用户名必有，院系/手机/邮箱为空时整项不渲染，避免出现「空图标 + 空白」 -->
          <div class="profile-meta">
            <span class="meta-item">
              <el-icon><User /></el-icon>{{ user.username }}
            </span>
            <span class="meta-item" v-if="user.department">
              <el-icon><OfficeBuilding /></el-icon>{{ user.department }}
            </span>
            <span class="meta-item" v-if="user.phone">
              <el-icon><Iphone /></el-icon>{{ user.phone }}
            </span>
            <span class="meta-item" v-if="user.email">
              <el-icon><Message /></el-icon>{{ user.email }}
            </span>
          </div>
        </div>
      </div>

      <el-divider />

      <!-- 表单一：只改联系方式。与下面的改密码分开，因为两者接口、失败后果、登录态处理都不同 -->
      <div class="contact-section">
        <div class="section-title">联系方式</div>
        <el-form ref="contactRef" :model="contactForm" :rules="contactRules" label-width="110px">
          <el-form-item label="手机号" prop="phone">
            <el-input v-model="contactForm.phone" placeholder="选填，11 位手机号" maxlength="11" />
          </el-form-item>
          <el-form-item label="邮箱" prop="email">
            <el-input
              v-model="contactForm.email"
              placeholder="选填，如 name@example.com"
              maxlength="100"
              @keyup.enter="saveContact" />
          </el-form-item>
          <el-form-item>
            <!-- 「重置」只是把表单恢复成 store 里的当前值，不发请求；不发请求就不会误清空数据 -->
            <el-button type="primary" :loading="savingContact" @click="saveContact">确认修改</el-button>
            <el-button @click="resetContact">重置</el-button>
          </el-form-item>
        </el-form>
        <!-- 说明为什么不给姓名/院系输入框：这两个字段在 ProfileUpdateRequest 里根本不存在 -->
        <el-alert
          type="info"
          :closable="false"
          title="姓名、角色、院系属于身份信息，由管理员维护；这里只能修改手机号与邮箱。" />
      </div>

      <el-divider />

      <!-- 表单二：改密码。成功后所有旧令牌作废，必须重新登录（见脚本 submit） -->
      <div class="pwd-section">
        <div class="section-title">修改密码</div>
        <!-- 这里没有配 :rules：label 上的 required 只画必填星号，真正的检查在 submit() 里逐条做 -->
        <el-form :model="pwdForm" label-width="110px" class="pwd-form">
          <el-form-item label="原密码" required>
            <el-input v-model="pwdForm.oldPassword" type="password" show-password placeholder="请输入当前密码" />
          </el-form-item>
          <el-form-item label="新密码" required>
            <el-input v-model="pwdForm.newPassword" type="password" show-password maxlength="32" placeholder="6-32 位" />
          </el-form-item>
          <el-form-item label="确认新密码" required>
            <el-input v-model="pwdForm.confirm" type="password" show-password placeholder="再次输入新密码" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="submitting" @click="submit">确认修改</el-button>
          </el-form-item>
        </el-form>
        <el-alert type="info" :closable="false" title="密码修改成功后，所有设备上的登录状态都会失效，需要重新登录。" />
      </div>
    </div>
  </div>
</template>

<script setup>
/**
 * 个人中心（路由 /profile，登录即可访问，学生与管理员通用）。
 *
 * 职责：展示当前登录人资料；分成「改联系方式」与「改密码」两个独立表单。
 *
 * 接口清单：
 * - PUT /api/auth/profile  → store 的 auth.updateProfile，只接受 phone / email；
 * - PUT /api/auth/password → api.changePassword，要求原密码 + 新密码。
 *
 * 为什么拆成两个表单而不是一个大表单：两者语义完全不同。改资料是「覆盖两个联系字段」，
 * 令牌不变、当场生效；改密码是安全操作，成功即让包括当前令牌在内的所有旧令牌失效。
 * 混在一个提交按钮里，用户无法预料点一下会不会被踢下线。
 *
 * 用户信息全部取自 store（auth.user），本页不额外拉接口；保存资料后 store 会写回 lab_user，
 * 顶栏姓名等依赖 auth.user 的地方会自动更新。
 */
import { computed, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Iphone, Message, OfficeBuilding, User } from '@element-plus/icons-vue'
import api from '../api'
import { useAuthStore } from '../store/auth'

const router = useRouter()
const auth = useAuthStore()
// ---- 身份展示 ----
// user 兜底成空对象：store 里 user 可能为 null，模板直接写 user.name 会抛错
const user = computed(() => auth.user || {})
const roleText = computed(() => auth.roleText)
// 标签色：管理员用 danger 强调高权限，学生用 success，不做更多角色分支
const roleTagType = computed(() => (user.value.role === 'ADMIN' ? 'danger' : 'success'))

/* ========== 联系方式（手机号 / 邮箱） ========== */
// ---- 联系表单 ----
const contactRef = ref(null)
const savingContact = ref(false)
// 只放电话与邮箱：后端 ProfileUpdateRequest 也只有这两个字段，多写一个也传不上去
const contactForm = reactive({ phone: '', email: '' })

/* 与注册页同一套规则：留空放行，填了才校验格式 */
const contactRules = {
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

/* 用 store 里的用户信息回填表单；刷新后或保存成功后都会自动同步 */
// watch 依赖 computed user，immediate 保证首次进入就回填（否则表单是空的，
// 一提交就会因「全量覆盖」把已存的电话邮箱清空）
function syncContact() {
  contactForm.phone = user.value.phone || ''
  contactForm.email = user.value.email || ''
}
watch(user, syncContact, { immediate: true })

/** 放弃当前编辑：用 store 的旧值重新填一遍并清掉红字，纯本地操作、不发请求 */
function resetContact() {
  syncContact()
  if (contactRef.value) contactRef.value.clearValidate()
}

/**
 * 保存联系方式。无参数，读 contactForm；无返回值。
 * 副作用：调用 PUT /api/auth/profile → store 把新 user 写回内存与 lab_user（顶栏随之更新）；
 * 不改变令牌，也不影响登录态。
 * 注意是全量覆盖语义：这里必须把两个字段都传，留空即「清空该联系方式」。
 */
async function saveContact() {
  if (!contactRef.value) return
  try {
    await contactRef.value.validate()
  } catch (e) {
    return /* 字段下方已有格式提示 */
  }
  savingContact.value = true
  try {
    await auth.updateProfile({ phone: contactForm.phone, email: contactForm.email })
    ElMessage.success('联系方式已更新')
  } catch (e) { /* 拦截器已提示 */ } finally {
    savingContact.value = false
  }
}

// ---- 密码表单 ----
// 独立于联系表单的一套状态与开关，避免一个按钮的 loading 影响另一个
const submitting = ref(false)
const pwdForm = reactive({ oldPassword: '', newPassword: '', confirm: '' })

/**
 * 提交改密。无参数，读 pwdForm；三条本地检查与后端 PasswordChangeRequest 对齐
 * （原密码必填、新密码 6~32、两次一致），confirm 不提交。
 * 副作用：成功后后端 tokenVersion+1、所有旧令牌立即失效，因此这里主动 auth.logout()
 * 并 router.push('/login') —— 否则页面还停在个人中心，下一次请求才被 401 打断，
 * 用户会以为「保存成功但页面坏了」。
 */
async function submit() {
  if (!pwdForm.oldPassword) return ElMessage.warning('请输入原密码')
  if (!pwdForm.newPassword || pwdForm.newPassword.length < 6 || pwdForm.newPassword.length > 32) {
    return ElMessage.warning('新密码长度需为 6-32 位')
  }
  if (pwdForm.newPassword !== pwdForm.confirm) return ElMessage.warning('两次输入的新密码不一致')
  submitting.value = true
  try {
    await api.changePassword({
      oldPassword: pwdForm.oldPassword,
      newPassword: pwdForm.newPassword
    })
    // 服务端已提升 token 版本，旧令牌立即失效；主动登出并回登录页，避免下一次请求才被 401 打断
    ElMessage.success('密码修改成功，请重新登录')
    auth.logout()
    router.push('/login')
  } catch (e) { /* 拦截器已提示 */ } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.profile-page {
  max-width: 860px;
}

.profile-card {
  padding: 26px 30px;
}

/* 头部布局：头像固定尺寸（flex-shrink: 0 写在模板行内），文字区自适应，
   避免姓名过长时把头像压扁 */
.profile-head {
  display: flex;
  align-items: center;
  gap: 22px;
  padding: 6px 4px;
}

.profile-name {
  display: flex;
  align-items: center;
  gap: 10px;
}

.profile-name h3 {
  margin: 0;
  font-size: 20px;
  color: #303133;
}

.profile-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 24px;
  margin-top: 12px;
  color: #606266;
  font-size: 13px;
}

.meta-item {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.meta-item .el-icon {
  color: #909399;
}

/* 两个表单区统一限宽 560px：条目少，拉满整卡宽度会让输入框显得空旷、也不利于聚焦 */
.contact-section,
.pwd-section {
  max-width: 560px;
}

.section-title {
  font-size: 15px;
  font-weight: 600;
  color: #303133;
  margin-bottom: 18px;
}
</style>
