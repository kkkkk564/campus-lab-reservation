<template>
  <div class="campus" :class="{ compact, 'nav-open': mobileNav }" @keydown.esc="mobileNav = false">
    <header class="appbar">
      <button class="icon-btn" aria-label="切换导航栏" @click="toggleMenu"><el-icon><Expand v-if="compact"/><Fold v-else/></el-icon></button>
      <router-link :to="home" class="wordmark"><LabMark/>校园实验室</router-link>
      <div class="app-search">
        <el-autocomplete v-model="term" class="omni" clearable :prefix-icon="Search"
        :fetch-suggestions="suggestions" :debounce="180" :trigger-on-focus="true"
        placeholder="搜索实验室或功能" @select="navigate" @keyup.enter="search">
        <template #default="{ item }">
          <div class="search-result"><el-icon><component :is="item.icon"/></el-icon>{{ item.value }}<small>{{ item.room }}</small></div>
        </template>
        </el-autocomplete>
      </div>
      <div class="app-right">
        <span class="today-label">{{ dateLabel }}</span>
        <button aria-label="公告通知" title="公告通知" class="icon-btn" @click="router.push('/announcements')"><el-icon><Bell/></el-icon></button>
        <el-dropdown trigger="click" @command="account">
          <button class="account" aria-label="账号菜单">
            <span class="avatar">{{ auth.user?.name?.slice(-1) }}</span>
            <span>{{ auth.user?.name }}</span><el-icon><ArrowDown/></el-icon>
          </button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item disabled>{{ auth.user?.username }} · {{ auth.isAdmin ? '管理员' : '学生' }}</el-dropdown-item>
              <el-dropdown-item command="profile" :icon="User">个人中心</el-dropdown-item>
              <el-dropdown-item divided command="logout" :icon="SwitchButton">退出登录</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>
    </header>
    <div v-if="mobileNav" class="nav-overlay" @click="mobileNav = false"></div>
    <nav class="side" aria-label="主导航">
      <div v-for="section in groups" :key="section.label" class="nav-group">
        <div class="nav-label">{{ section.label }}</div>
        <router-link v-for="m in section.items" :key="m.path" :to="m.path" active-class="active"
          class="nav-item" :aria-label="m.title" :title="m.title" @click="mobileNav=false">
          <el-icon><component :is="m.icon"/></el-icon><span>{{ m.title }}</span>
        </router-link>
      </div>
      <div class="side-bottom">
        <router-link to="/profile" class="nav-item" title="个人中心" aria-label="个人中心" active-class="active" @click="mobileNav=false">
          <el-icon><User/></el-icon><span>个人中心</span>
        </router-link>
      </div>
    </nav>
    <main class="workspace">
      <h1 v-if="!['/labs','/my-reservations','/approvals'].includes(route.path)" class="page-title">{{ route.meta.title }}</h1>
      <router-view/>
    </main>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, ElNotification } from 'element-plus'
import { Search, SwitchButton, User } from '@element-plus/icons-vue'
import { useAuthStore } from '../store/auth'
import { IDLE_TIMEOUT_MS, startIdleWatch } from '../utils/idle'
import LabMark from '../components/LabMark.vue'
import api from '../api'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const home = auth.isAdmin ? '/monitor' : '/labs'
const compact = ref(false)
const mobileNav = ref(false)
const term = ref('')
const dateLabel = ref('')
const groups = auth.isAdmin ? [
  { label:'工作台', items:[
    { path:'/monitor', title:'实时监控', icon:'DataAnalysis' },
    { path:'/approvals', title:'预约审批', icon:'Stamp' }
  ] },
  { label:'资源管理', items:[
    { path:'/lab-manage', title:'实验室管理', icon:'OfficeBuilding' },
    { path:'/devices', title:'设备管理', icon:'Cpu' },
    { path:'/users', title:'用户管理', icon:'User' },
    { path:'/announcements', title:'公告通知', icon:'Bell' }
  ] }
] : [
  { label:'预约', items:[
    { path:'/labs', title:'实验室预约', icon:'Calendar' },
    { path:'/my-reservations', title:'我的预约', icon:'Tickets' }
  ] },
  { label:'校园服务', items:[
    { path:'/monitor', title:'实时监控', icon:'DataAnalysis' },
    { path:'/devices', title:'设备管理', icon:'Cpu' },
    { path:'/announcements', title:'公告通知', icon:'Bell' }
  ] }
]

function toggleMenu() {
  if (window.innerWidth < 1000) mobileNav.value = !mobileNav.value
  else compact.value = !compact.value
}

async function suggestions(q, done) {
  const entries = groups.flatMap(g => g.items).filter(m => m.title.includes(q)).map(m => ({ ...m, value:m.title }))
  if (q.trim()) {
    try {
      const labs = await api.labs(null, { silent:true })
      labs.filter(l => [l.code,l.name,l.building,l.room,l.equipment].join(' ').toLowerCase().includes(q.trim().toLowerCase()))
        .forEach(l => entries.unshift({ value:l.name, room:l.room, icon:'OfficeBuilding', lab:l.id }))
    } catch { /* 菜单仍可使用 */ }
  }
  done(entries)
}
function navigate(item) {
  term.value = ''
  if (item.lab) router.push({ path:auth.isAdmin ? '/monitor' : '/labs', query:{ lab:item.lab } })
  else router.push(item.path)
}
function search() {
  if (term.value.trim()) suggestions(term.value, entries => {
    if (entries.length) navigate(entries[0])
    else ElMessage.info('没有匹配的实验室或页面')
  })
}
async function account(command) {
  if (command === 'profile') return router.push('/profile')
  try {
    await ElMessageBox.confirm('确定退出当前账号吗？','退出登录',{ confirmButtonText:'退出登录', cancelButtonText:'返回' })
    auth.logout()
    router.replace('/login')
  } catch { /* 用户取消退出 */ }
}

let lastPromotion
let stopIdle
let timer
let checking = false
async function refresh() {
  if (document.hidden || checking) return
  dateLabel.value = new Intl.DateTimeFormat('zh-CN',{month:'long', day:'numeric', weekday:'short'}).format(new Date())
  if (auth.isAdmin) return
  checking = true
  try {
    const result = await api.reservations({scope:'mine',view:'promotions',size:5}, {silent:true})
    if (lastPromotion !== undefined) {
      for (const record of result.items) {
        if (record.promotedAt <= lastPromotion || record.status !== 'PENDING') continue
        const notice = ElNotification({
          title:'候补已递补', message:record.labName + ' · ' + record.title + ' 已转为待审批，点击查看',
          type:'success', duration:8000,
          onClick() {
            router.push({ path:'/my-reservations', query:{ id:record.id } })
            notice.close()
          }
        })
      }
    }
    lastPromotion = result.items[0]?.promotedAt || lastPromotion || ''
  } catch { /* 自动同步失败时等待下一轮 */ }
  finally { checking = false }
}
onMounted(() => {
  refresh()
  timer = setInterval(refresh, 10000)
  document.addEventListener('visibilitychange',refresh)
  stopIdle = startIdleWatch({
    timeoutMs: IDLE_TIMEOUT_MS,
    onActivity: () => auth.renewIfNeeded(),
    onIdle: () => {
      auth.logout()
      ElMessage.warning('已超过 10 分钟未操作，请重新登录')
      router.replace('/login')
    }
  })
})
onBeforeUnmount(() => {
  stopIdle?.()
  clearInterval(timer)
  document.removeEventListener('visibilitychange',refresh)
})
</script>

<style scoped>
.campus { --rail:198px; min-height:100dvh; background:#f6f8fc }
.appbar { height:72px; position:sticky; top:0; z-index:120; padding:0 26px 0 18px; display:flex; align-items:center; gap:12px; background:#f6f8fc }
.wordmark { display:flex; align-items:center; gap:10px; font-size:20px; letter-spacing:.4px; font-weight:600; flex:0 0 auto;width:162px;white-space:nowrap; color:#293341 }
.app-search {flex:0 1 570px;min-width:0;margin-left:12px}
.app-search :deep(.el-autocomplete){width:100%}
.app-search :deep(.el-input__wrapper) { height:46px; background:#e9eef6; border-radius:25px; box-shadow:none; padding:0 19px; font-size:14px }
.app-search :deep(.el-input__wrapper:focus-within) {background:white; box-shadow:0 2px 7px #172a492a}
.app-search :deep(.el-input__prefix) {font-size:20px;color:#465264;margin-right:7px}
.search-result {display:flex;gap:9px;align-items:center}
.search-result small{margin-left:auto;color:var(--muted)}
.app-right,.account { display:flex; align-items:center; gap:15px }
.app-right { margin-left:auto; flex:none; white-space:nowrap; color:var(--muted) }
.account { gap:9px; font-weight:500; padding:3px 5px; border-radius:25px }
.avatar { width:36px;height:36px;display:grid;place-items:center;background:#d2e3fc;color:#174ea6;border-radius:50%;font-size:16px }
.account:hover,.icon-btn:hover { background:#e5ebf3 }
.side { position:fixed; z-index:110; inset:72px auto 0 0; width:var(--rail); display:flex; flex-direction:column; padding:9px 10px 20px 13px; overflow:auto; transition:width .2s,transform .2s; background:#f6f8fc }
.nav-label { padding:14px 18px 9px; font-size:12px; color:#6b7481; white-space:nowrap }
.nav-item { display:flex; align-items:center; height:47px; gap:14px; padding:0 17px; border-radius:28px; font-size:14px; font-weight:500; margin:3px 0; white-space:nowrap; color:#444b56; transition:background .17s }
.nav-item .el-icon {font-size:20px;flex:none}
.nav-item:hover {background:#e9eef6}
.nav-item.active {background:#d3e3fd;color:#0842a0;font-weight:600}
.nav-group + .nav-group {margin-top:14px;border-top:1px solid #e0e5ed;padding-top:5px}
.side-bottom {margin-top:auto}
.workspace {margin-left:var(--rail); padding:18px 28px 36px 18px; transition:margin .2s;min-width:0}
@media(min-width:1000px){
 .compact {--rail:78px}
 .compact .nav-item { justify-content:center; padding:0 }
 .compact .nav-item span,.compact .nav-label {display:none}
}
@media(max-width:999px){
 .campus{--rail:0px}
 .appbar{height:62px;padding:0 12px;gap:8px}
 .side{width:224px;transform:translateX(-103%);top:62px}
 .nav-open .side{transform:translateX(0)}
 .nav-overlay{position:fixed;inset:62px 0 0;z-index:105;background:#20212466}
 .workspace{padding:12px 16px 28px}
 .today-label{display:none}
 .wordmark{width:auto;margin-right:15px}
}
@media(max-width:650px){
 .app-right{gap:1px}
 .account span:not(.avatar),.account .el-icon,.omni,.app-search{display:none}
 .wordmark{font-size:18px;gap:6px}
 .workspace{padding:8px 12px 25px}
}
</style>
