/**
 * 路由表与全局守卫：决定「谁能进哪个页面」。
 *
 * 页面分三类：
 * 1. 公开页（/login、/register）：未登录也可访问；
 * 2. 应用主体：全部挂在 MainLayout 下（侧栏 + 顶栏 + <router-view>），必须登录；
 * 3. 角色页：通过 meta.roles 限定 STUDENT / ADMIN —— /labs、/my-reservations 只给学生，
 *    /approvals、/lab-manage、/users 只给管理员；其余页面（监控、设备、公告、个人中心）两种角色都能看。
 *
 * 守卫只做「粗粒度」拦截：它读的是 localStorage，用 utils/jwt.js 判断令牌是否过期。
 * 真正的鉴权在后端（JwtInterceptor 校验签名与过期），前端这层是为了体验 ——
 * 不让用户看见一个注定 401 的页面再被弹回登录页。
 *
 * 注意 meta.roles 只是前端可见性约束，不能当安全边界：手工改 localStorage 或直接调接口
 * 都绕得过去，后端每个接口都有自己的角色校验。
 */
import { createRouter, createWebHistory } from 'vue-router'
import { ElMessage } from 'element-plus'
import { isTokenUsable } from '../utils/jwt'

function homePath() {
  try {
    const user = JSON.parse(localStorage.getItem('lab_user') || 'null')
    return user?.role === 'STUDENT' ? '/labs' : '/monitor'
  } catch {
    localStorage.removeItem('lab_user')
    return '/login'
  }
}

const routes = [
  /* 公开页：不走 MainLayout，整屏只有一张卡片（背景由 App.vue 的 AuthBackground 提供） */
  {
    path: '/login',
    name: 'login',
    component: () => import('../views/LoginView.vue'),
    meta: { title: '登录' }
  },
  {
    path: '/register',
    name: 'register',
    component: () => import('../views/RegisterView.vue'),
    meta: { title: '注册' }
  },
  {
    path: '/',
    component: () => import('../layouts/MainLayout.vue'),
    /* 登录后的默认落地页：实时监控是大屏，信息密度最高 */
    redirect: homePath,
    /* 子路由全部懒加载：首屏只下载登录页与外壳，其余页面按访问时机再取 */
    children: [
      { path: 'monitor', name: 'monitor', component: () => import('../views/MonitorView.vue'), meta: { title: '实时监控' } },
      /* roles 只有一项：这些页面在另一种角色下没有任何有意义的数据，直接挡在门外 */
      { path: 'labs', name: 'labs', component: () => import('../views/LabsView.vue'), meta: { title: '实验室预约', roles: ['STUDENT'] } },
      { path: 'my-reservations', name: 'myReservations', component: () => import('../views/MyReservationsView.vue'), meta: { title: '我的预约', roles: ['STUDENT'] } },
      { path: 'approvals', name: 'approvals', component: () => import('../views/ApprovalsView.vue'), meta: { title: '预约审批', roles: ['ADMIN'] } },
      { path: 'devices', name: 'devices', component: () => import('../views/DevicesView.vue'), meta: { title: '设备管理' } },
      { path: 'lab-manage', name: 'labManage', component: () => import('../views/LabManageView.vue'), meta: { title: '实验室管理', roles: ['ADMIN'] } },
      { path: 'announcements', name: 'announcements', component: () => import('../views/AnnouncementsView.vue'), meta: { title: '公告通知' } },
      { path: 'users', name: 'users', component: () => import('../views/UsersView.vue'), meta: { title: '用户管理', roles: ['ADMIN'] } },
      { path: 'profile', name: 'profile', component: () => import('../views/ProfileView.vue'), meta: { title: '个人中心' } }
    ]
  },
  /* 兜底：用户手输错地址、或访问已下线的旧链接时，回大屏而不是白屏 */
  { path: '/:pathMatch(.*)*', redirect: '/monitor' }
]

const router = createRouter({
  /* history 模式：地址栏是干净的 /labs 而非 /#/labs。代价是刷新深层链接需要
     服务器把未知路径回退到 index.html（Vite dev 已内置该行为；生产部署需自行配置，
     否则用户在 /labs 按 F5 会拿到 404） */
  history: createWebHistory(),
  routes
})

/**
 * 本地是否处于已登录状态。
 * 令牌过期即视为未登录并顺手清掉本地残留，避免出现
 * 「过期令牌放行 → 页面外壳先渲染 → 首个请求 401 才被弹回」的闪烁。
 *
 * 同时要求 `lab_user` 存在：令牌有效但用户信息缺失（本地存储被清掉一半、
 * 或跨版本升级导致的残留）时，页面外壳能渲染、却会在任何使用 auth.user 的
 * 地方抛错（例如用户管理页的「删除」按钮判断 auth.user.id 时整页白屏）。
 * 这种情况下直接当作未登录，让用户重新登录一次即可自愈。
 */
function isLoggedIn() {
  const token = localStorage.getItem('lab_token')
  if (!token) return false
  if (!isTokenUsable(token) || !localStorage.getItem('lab_user')) {
    localStorage.removeItem('lab_token')
    localStorage.removeItem('lab_user')
    return false
  }
  return true
}

/* 未登录可访问的页面：已登录时访问它们直接回大屏 */
const PUBLIC_PATHS = ['/login', '/register']

/* 全局前置守卫。判定有明确的先后顺序，前一条命中就直接返回，不再往下走：
   1. 非公开页 + 未登录（无 token / token 过期 / user 缺失）→ 去 /login；
   2. 公开页 + 已登录 → 去 /monitor（避免已登录的人再看到登录表单，
      也避免登录后按浏览器「后退」回到登录页）；
   3. 页面声明了 meta.roles 且当前角色不在其中 → 提示后去 /monitor。
      为什么不跳 403 页：本项目没有 403 页面，大屏是两种角色都能进的安全落点。
   4. 全部通过才设置标题（放在最后，避免被拦截的导航把标题改成对方页面的名字）。 */
router.beforeEach((to) => {
  /* 每跳一次都重新判定：令牌可能在两次导航之间过期，也可能是 401 后刚被清掉 */
  const loggedIn = isLoggedIn()
  if (!PUBLIC_PATHS.includes(to.path) && !loggedIn) {
    return '/login'
  }
  if (PUBLIC_PATHS.includes(to.path) && loggedIn) {
    return homePath()
  }
  if (to.meta && to.meta.roles) {
    /* 角色从 localStorage 读而不是从 Pinia 读：守卫是最早执行的代码之一，
       且刷新页面后的首次导航必须能拿到持久化的身份 */
    const user = JSON.parse(localStorage.getItem('lab_user') || 'null')
    if (!user || !to.meta.roles.includes(user.role)) {
      ElMessage.error('无权访问该页面')
      return '/monitor'
    }
  }
  /* 走到这里说明本次导航被放行（上面分支里的 return '/xxx' 会被 vue-router
     当成重定向，目标路径会重新走一遍守卫）。标题跟随 meta.title，缺省用系统名 */
  document.title = to.meta && to.meta.title
    ? `${to.meta.title} · 校园实验室预约与监控系统`
    : '校园实验室预约与监控系统'
  return true
})

export default router
