<template>
  <div class="page-card">
    <!-- 顶部操作栏：关键字 / 角色两个筛选 + 刷新 + 新增。筛选变化由下方 watch 自动查询 -->
    <div class="toolbar">
      <el-input v-model="query.keyword" placeholder="搜索姓名 / 用户名 / 院系" clearable style="width: 220px" :prefix-icon="Search" />
      <el-select v-model="query.role" placeholder="角色" clearable style="width: 120px">
        <el-option label="管理员" value="ADMIN" />
        <el-option label="学生" value="STUDENT" />
      </el-select>
      <el-button :icon="Refresh" @click="loadUsers">刷新</el-button>
      <div class="spacer"></div>
      <el-button type="primary" :icon="Plus" @click="openEdit(null)">新增用户</el-button>
    </div>

    <!-- 表格：数据来自 GET /api/users，后端已完成筛选与分页，前端不再本地过滤 -->
    <el-table v-loading="loading" :data="users" border stripe>
      <!-- 用户名用等宽字体：账号常被照着敲，字符歧义（如 l/1）越少越好 -->
      <el-table-column label="用户名" width="120">
        <template #default="{ row }">
          <span class="mono">{{ row.username }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="name" label="姓名" width="100" />
      <!-- 角色列：只有两种取值，ADMIN 用 danger、STUDENT 用 success，颜色即权限高低 -->
      <el-table-column label="角色" width="90">
        <template #default="{ row }">
          <el-tag :type="row.role === 'ADMIN' ? 'danger' : 'success'">
            {{ roleText(row.role) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="department" label="院系 / 班级" min-width="130" show-overflow-tooltip />
      <!-- 电话：选填字段，没填时显示全角破折号占位，避免单元格空着看起来像加载失败 -->
      <el-table-column prop="phone" label="电话" width="125">
        <template #default="{ row }">
          <span class="mono sub">{{ row.phone || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="email" label="邮箱" min-width="170" show-overflow-tooltip />
      <!-- 状态列：active 为 true 显示绿色「正常」，否则灰色「停用」（被停用的账号登录会被后端拒绝） -->
      <el-table-column label="状态" width="80">
        <template #default="{ row }">
          <el-tag :type="row.active ? 'success' : 'info'" size="small">{{ row.active ? '正常' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <!-- 操作列：fixed="right" 横向滚动时保持可见；「删除」对自己禁用（后端也会拒绝删除自己） -->
      <el-table-column label="操作" width="235" fixed="right">
        <template #default="{ row }">
          <div class="op-cell">
            <el-button size="small" plain type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button size="small" plain type="warning" @click="doReset(row)">重置密码</el-button>
            <el-button size="small" plain type="danger" :disabled="isSelf(row)" @click="doDelete(row)">删除</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <!-- 分页：page-size 固定 10（后端默认同值），只开放翻页、不提供每页条数切换 -->
    <div class="pager">
      <el-pagination
        v-model:current-page="page"
        :page-size="size"
        :total="total"
        background
        layout="total, prev, pager, next"
        @current-change="onPageChange" />
    </div>

    <!-- 新建/编辑弹窗：同一个弹窗两用，标题与用户名可编辑性由 editForm.id 决定 -->
    <el-dialog append-to-body v-model="editVisible" :title="editForm.id ? '编辑用户' : '新增用户'" width="480px">
      <el-form :model="editForm" label-width="90px">
        <!-- 用户名是登录凭据：编辑时禁改（改掉等于换账号），新增时才能填 -->
        <el-form-item label="用户名" required>
          <el-input v-model="editForm.username" :disabled="!!editForm.id" maxlength="50" placeholder="登录账号" />
        </el-form-item>
        <!-- 初始密码只在新建时出现；留空则后端落默认 123456，编辑接口会忽略 password -->
        <el-form-item v-if="!editForm.id" label="初始密码">
          <el-input v-model="editForm.password" maxlength="32" placeholder="默认 123456" />
        </el-form-item>
        <el-form-item label="姓名" required>
          <el-input v-model="editForm.name" maxlength="50" />
        </el-form-item>
        <!-- 角色：编辑自己时禁用 —— 防止管理员一次误操作把自己降成学生、当场失去管理入口；
             后端 UserService.update 也会以 operatorId 为基准再拦一次 -->
        <el-form-item label="角色" required>
          <el-select v-model="editForm.role" style="width: 100%" :disabled="editingSelf">
            <el-option label="学生" value="STUDENT" />
            <el-option label="管理员" value="ADMIN" />
          </el-select>
        </el-form-item>
        <el-form-item label="院系/班级">
          <el-input v-model="editForm.department" maxlength="50" />
        </el-form-item>
        <el-form-item label="电话">
          <el-input v-model="editForm.phone" maxlength="20" />
        </el-form-item>
        <el-form-item label="邮箱">
          <el-input v-model="editForm.email" maxlength="50" />
        </el-form-item>
        <!-- 账号状态：编辑自己时同样禁用（停用自己等于立刻把自己锁在门外）。修改状态会 bump
             tokenVersion，被停用者手上的旧令牌当场失效，不用等 10 分钟过期 -->
        <el-form-item label="账号状态">
          <el-switch v-model="editForm.active" active-text="正常" inactive-text="停用" :disabled="editingSelf" />
        </el-form-item>
        <div v-if="editingSelf" class="sub self-tip">当前登录账号不能修改自己的角色或停用自己</div>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
/**
 * 用户管理页（路由 /users，meta.roles = ['ADMIN']，学生进不来；后端每个接口也会 requireAdmin）。
 *
 * 接口清单（全部仅管理员）：
 * - GET    /api/users?keyword=&role=&page=&size=  分页列表，返回 { items, total }
 * - POST   /api/users              新建（password 留空则由后端用默认 123456）
 * - PUT    /api/users/{id}         改资料 / 角色 / 启用状态（此接口忽略 password）
 * - DELETE /api/users/{id}         删除（不能删自己，名下有预约也会被拒）
 * - PUT    /api/users/{id}/reset-password  重置为固定密码 123456
 *
 * 关键约定：
 * 1. 筛选或关键字变化必须把 page 重置为 1 —— 否则在第 3 页搜一个只有 1 页结果的关键字，
 *    后端返回空列表，用户会以为「查不到」；
 * 2. 删除后若当前页被删空，要回退一页（见 reload）；
 * 3. 编辑自己时角色与状态两个控件锁死，重置自己密码后要主动登出（见 doReset）。
 *
 * 新建管理员账号只能在这里操作：自助注册固定为 STUDENT，这是唯一的提权入口。
 */
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import api from '../api'
import { useAuthStore } from '../store/auth'

const router = useRouter()
const auth = useAuthStore()
// ---- 列表与分页 ----
// query 双向绑在工具栏控件上，变化由下方两个 watch 触发查询，不额外挂 change 事件
const query = reactive({ keyword: '', role: '' })
const users = ref([])
const loading = ref(false)
const total = ref(0)
const page = ref(1)
const size = ref(10)
// 关键字防抖句柄：连续输入只发最后一次请求（300ms 内无新输入才查）
let searchTimer = null

// ---- 弹窗与表单 ----
// editVisible 复用给新增与编辑；editForm.id 为 null 即新增模式
const editVisible = ref(false)
const submitting = ref(false)
const editForm = reactive({
  id: null, username: '', password: '', name: '', role: 'STUDENT',
  department: '', phone: '', email: '', active: true
})

/* 编辑的是当前登录账号时，角色与启用状态锁死：服务端也有同样保护 */
// 用 computed 而非模板内联：它同时被角色下拉、状态开关、提示文案三处使用，
// 且依赖 editForm.id 与 auth.user.id，任一变化都应立即重算
const editingSelf = computed(() => !!editForm.id && !!auth.user && editForm.id === auth.user.id)

/** 角色英文码转中文，供表格标签显示；未知值原样返回，便于排查脏数据 */
function roleText(r) {
  return { ADMIN: '管理员', STUDENT: '学生' }[r] || r
}

/* 是否当前登录用户自己。写成函数而不是模板里的内联表达式 `row.id === auth.user.id`：
   本地存储异常（有 token 但 lab_user 缺失）时 auth.user 为 null，内联写法会在
   渲染期抛 TypeError 导致整页白屏。这里最坏只是「少禁用一行」，
   真正的兜底在后端（UserService.delete 会拒绝删除当前登录账号），
   路由守卫也已要求 lab_user 必须存在，属双保险。 */
function isSelf(row) {
  const me = auth.user
  return !!me && row.id === me.id
}

/**
 * 拉取用户列表。无参数，读 query / page / size。
 * 分页参数直接作为 query string 传给后端（page 从 1 起，size 固定 10）；
 * 筛选为空时传 undefined，axios 会把这个 key 整个省掉，等价于「不筛选」。
 * 副作用：改 loading/users/total；失败时接口层已提示，保留旧数据。
 */
async function loadUsers() {
  loading.value = true
  try {
    const res = await api.users({
      keyword: query.keyword || undefined,
      role: query.role || undefined,
      page: page.value,
      size: size.value
    })
    users.value = res.items
    total.value = res.total
  } catch (e) { /* 拦截器已提示 */ } finally {
    loading.value = false
  }
}

/** 分页器点击：显式写回页码再请求，避免 current-change 与 v-model 更新时序不一致 */
function onPageChange(p) {
  page.value = p
  loadUsers()
}

/** 删除/新增后刷新；若当前页被删空则回退一页 */
// 只在 reload 里做回退，loadUsers 本身不动页码 —— 否则点「刷新」按钮也会莫名其妙跳页
async function reload() {
  await loadUsers()
  // 只回退一页，不递归：后端若持续返回空页也不会死循环
  if (!users.value.length && page.value > 1) {
    page.value -= 1
    await loadUsers()
  }
}

// ---- 筛选联动 ----
// 关键字：300ms 防抖后再请求，并在同一处把 page 重置为 1。
// 「重置到第 1 页」是隐含约定：换了筛选条件后原来的页码通常已越界，不重置会得到空列表
watch(
  () => query.keyword,
  () => {
    // 每次输入都清掉上一次的定时器，保证只有最后一次停顿才真正发请求
    clearTimeout(searchTimer)
    searchTimer = setTimeout(() => {
      page.value = 1
      loadUsers()
    }, 300)
  }
)

// 角色筛选不需要防抖（下拉一次就定值），直接重置页码并查询
watch(
  () => query.role,
  () => {
    page.value = 1
    loadUsers()
  }
)

/**
 * 打开新增/编辑弹窗。@param row 传 null 为新增，传表格行为编辑
 * 副作用：整份覆盖 editForm 并显示弹窗。
 * 两处细节：编辑时 password 清空（该接口不读它，重置密码走独立按钮）；
 * active 用 row.active !== false 兜底，字段缺失时按「正常」处理而不是误显示停用。
 */
function openEdit(row) {
  if (row) {
    Object.assign(editForm, {
      id: row.id, username: row.username, password: '', name: row.name, role: row.role,
      department: row.department || '', phone: row.phone || '', email: row.email || '',
      active: row.active !== false
    })
  } else {
    Object.assign(editForm, {
      id: null, username: '', password: '', name: '', role: 'STUDENT',
      department: '', phone: '', email: '', active: true
    })
  }
  editVisible.value = true
}

/**
 * 保存用户。无参数，读 editForm；有 id 走 PUT，无 id 走 POST。
 * 副作用：成功关弹窗并 reload；若改的是自己且角色/状态被后端改动，旧令牌会失效，
 * 但本页已把这两个控件锁死，正常路径下不会发生。
 * 前端校验只覆盖「必填 + 电话/邮箱格式」，用户名重复等业务错误由后端返回、拦截器提示。
 */
async function submitEdit() {
  if (!editForm.username.trim()) return ElMessage.warning('请填写用户名')
  if (!editForm.name.trim()) return ElMessage.warning('请填写姓名')
  /* 与注册页 / 个人中心同一套格式规则（服务端 UserSaveRequest 也做了同样校验），
     避免出现「用户在个人中心改不了非法邮箱、管理员却能从这里塞进去」的双标。
     留空放行——手机号与邮箱都是选填。 */
  const phone = editForm.phone.trim()
  if (phone && !/^1[3-9]\d{9}$/.test(phone)) return ElMessage.warning('手机号格式不正确')
  const email = editForm.email.trim()
  if (email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) return ElMessage.warning('邮箱格式不正确')
  submitting.value = true
  try {
    // password 为空时显式传 null：后端见空即用默认 123456，编辑时该字段会被忽略
    const payload = {
      username: editForm.username.trim(),
      password: editForm.password || null,
      name: editForm.name.trim(),
      role: editForm.role,
      department: editForm.department.trim(),
      phone: editForm.phone.trim(),
      email: editForm.email.trim(),
      active: editForm.active
    }
    if (editForm.id) {
      await api.updateUser(editForm.id, payload)
    } else {
      await api.createUser(payload)
    }
    ElMessage.success('保存成功')
    editVisible.value = false
    reload()
  } catch (e) { /* 拦截器已提示 */ } finally {
    submitting.value = false
  }
}

/**
 * 重置密码。@param row 目标用户行；无返回值。
 * 规则固定：后端一律重置为 123456（不可在界面指定新密码）。
 * 副作用：PUT .../reset-password 后 tokenVersion+1，对方所有旧令牌立即失效。
 * 若重置的是自己的账号，本机令牌同样作废 —— 这里主动 logout + 跳登录页，
 * 而不是留着页面等下一次请求 401。
 */
async function doReset(row) {
  // 先算出是否自己：确认文案与后续分支都要用，且要在 await 之前定型
  const self = isSelf(row)
  try {
    await ElMessageBox.confirm(
      self
        ? '确定将自己的密码重置为 123456 吗？重置后当前登录会立即失效，需要用新密码重新登录。'
        : `确定将「${row.name}」的密码重置为 123456 吗？`,
      '重置密码',
      { type: 'warning' }
    )
    await api.resetUserPassword(row.id)
    /* 重置自己的密码会 bump token_version，当前令牌当场作废：
       与其等下一次请求 401 被动跳转，不如在这里主动清登录态并回登录页 */
    if (self) {
      ElMessage.success('密码已重置为 123456，请用新密码重新登录')
      auth.logout()
      router.push('/login')
      return
    }
    ElMessage.success('密码已重置为 123456')
  } catch (e) { /* 取消或错误 */ }
}

/**
 * 删除用户。@param row 目标用户行（模板已用 isSelf 禁用「删除」按钮）
 * 副作用：二次确认 → DELETE → reload（可能回退一页）。
 * 后端还会拦两种情况：删自己、名下存在预约记录（提示具体条数），
 * 所以「按钮可点」不等于「一定删得掉」，错误文案由拦截器展示。
 */
async function doDelete(row) {
  try {
    await ElMessageBox.confirm(`确定删除用户「${row.name}（${row.username}）」吗？`, '删除用户', { type: 'warning' })
    await api.deleteUser(row.id)
    ElMessage.success('已删除')
    reload()
  } catch (e) { /* 取消或错误 */ }
}

onMounted(loadUsers)
</script>

<style scoped>
/* 表格里的次要文字（电话）：小一号、灰色，让姓名与账号仍是视觉主信息 */
.sub {
  font-size: 12px;
  color: #909399;
}

.self-tip {
  margin: -8px 0 14px 90px;
}

/* 分页器靠右：与表格右侧的操作列对齐，符合「表格右下角翻页」的常见习惯 */
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}

/* 操作列：主题按钮等距排列 */
.op-cell {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  align-items: center;
  gap: 4px 8px;
}

.op-cell .el-button {
  margin-left: 0;
}
</style>
