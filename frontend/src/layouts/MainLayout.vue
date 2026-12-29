<template>
  <div class="layout-shell">
    <!-- 侧栏玻璃的"底色层"：品牌蓝→青的竖向渐变，落在侧栏正后方。
         侧栏是半透白 + backdrop-filter，只有背后有颜色时玻璃才看得出来
         （背后若是纯白页面，把不透明度降到多低都只是更白）。
         固定定位 = 随手内容滚动始终贴合视口，不会跟着跑。 -->
    <div class="shell-glow" aria-hidden="true"></div>

    <el-container class="layout">
      <el-aside width="230px" class="aside">
        <div class="logo">
        <!-- 与登录页同一个实验室标记：同一枚 SVG，保证品牌视觉连续 -->
        <svg class="logo-badge" viewBox="0 0 64 64" fill="none" xmlns="http://www.w3.org/2000/svg">
          <defs>
            <linearGradient id="shell-logo-g" x1="8" y1="6" x2="56" y2="58" gradientUnits="userSpaceOnUse">
              <stop stop-color="#5786FE" />
              <stop offset="1" stop-color="#4D6BFE" />
            </linearGradient>
          </defs>
          <rect x="4" y="4" width="56" height="56" rx="17" fill="url(#shell-logo-g)" />
          <path
            d="M26 17v10.2L18.9 40.4A4.6 4.6 0 0 0 23 47.2h18a4.6 4.6 0 0 0 4.1-6.8L38 27.2V17"
            stroke="#fff" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" />
          <path d="M23 17h18" stroke="#fff" stroke-width="2.4" stroke-linecap="round" />
          <circle cx="32" cy="38.5" r="3.1" fill="#fff" />
          <circle cx="26.4" cy="43.6" r="1.5" fill="#fff" opacity="0.75" />
          <circle cx="37.8" cy="43.6" r="1.5" fill="#fff" opacity="0.75" />
        </svg>
        <div class="logo-text">
          <div class="t1">实验室预约与监控</div>
          <div class="t2">CAMPUS LAB SYSTEM</div>
        </div>
      </div>
      <!-- 侧栏菜单
           router 模式：:index 直接当路由路径用，点击即 router.push，不需要 @select 手动跳转。
           :default-active 绑定当前 route.path，Element Plus 会 watch 这个 prop 并重设高亮，
           所以刷新页面、浏览器前进后退、代码内 push 之后高亮都能自动对上，无需手动改状态。
           v-for 的 item 来自 menus（已按角色过滤），图标用字符串名 + <component :is> 动态解析
           —— 所有 EP 图标在 main.js 里已全局注册，这里不用再逐个 import。 -->
      <el-menu
        :default-active="activePath"
        router
        background-color="transparent"
        text-color="#4a5464"
        active-text-color="#4d6bfe"
        class="menu">
        <el-menu-item v-for="item in menus" :key="item.path" :index="item.path">
          <el-icon><component :is="item.icon" /></el-icon>
          <span>{{ item.title }}</span>
        </el-menu-item>
      </el-menu>
    </el-aside>
    <el-container>
      <!-- 顶栏：左侧是页面标题（取路由 meta.title，故与浏览器标签页标题同源）
           + 实时时钟，右侧是用户胶囊。标题用插值而非 v-if，保证首帧就有占位不会跳动。 -->
      <el-header class="header">
        <div class="header-left">
          <div class="header-title">{{ ($route.meta && $route.meta.title) || '' }}</div>
          <span class="header-clock mono">{{ clock }}</span>
        </div>
        <!-- 用户下拉：click 触发（触屏也能用）。两条命令由 onCommand 分发：
             个人中心 = 纯跳转；退出登录 = 二次确认 + 清会话 + 回登录页。
             弹层内容被 teleport 到 body，样式必须写在下方第二个（非 scoped）<style> 里。 -->
        <el-dropdown trigger="click" @command="onCommand" popper-class="user-pop">
          <span class="user-chip">
            <el-avatar :size="32" class="user-avatar">{{ initials }}</el-avatar>
            <span class="user-name">{{ user.name || '' }}</span>
            <el-tag size="small" :type="roleTagType" effect="light" round>{{ roleText }}</el-tag>
          </span>
          <template #dropdown>
            <el-dropdown-menu>
              <!-- 弹层头部：重复展示一次当前用户，避免只显示姓名时看不出登录的是哪个账号 -->
              <li class="user-pop-head">
                <el-avatar :size="40" class="up-avatar">{{ initials }}</el-avatar>
                <div class="up-info">
                  <div class="up-name">
                    {{ user.name }}
                    <el-tag size="small" :type="roleTagType" effect="light" round>{{ roleText }}</el-tag>
                  </div>
                  <div class="up-sub mono">@{{ user.username || '—' }}</div>
                </div>
              </li>
              <!-- command 的值原样传给 onCommand；分成两个分支处理，不做成 <router-link>，
                   因为登出是「动作」不是「导航」，需要先确认再跳。 -->
              <el-dropdown-item command="profile">
                <el-icon><UserFilled /></el-icon>个人中心
              </el-dropdown-item>
              <el-dropdown-item command="logout" class="danger" divided>
                <el-icon><SwitchButton /></el-icon>退出登录
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </el-header>
      <!-- 内容出口：v-slot 拿到当前匹配到的路由 VNode，再包 <transition>，
           mode="out-in" 让旧页先淡出再淡入新页，避免两页同时占位造成高度跳动。
           注意中间这层 .view-host：vue-router 4.6 起插槽里的 Component 已经是构造好的 VNode，
           把它直接当 <transition> 的子节点会让 out-in 卡在离场、新页面永不挂载
           （表现就是点完菜单要刷新才出内容）；包一层带 key 的普通元素即可恢复。
           注意 .main 保持透明（见下方样式注释），页面自己的背景由各 view 负责。 -->
      <el-main class="main">
        <router-view v-slot="{ Component }">
          <transition name="fade-slide" mode="out-in">
            <div :key="$route.path" class="view-host">
              <component :is="Component" />
            </div>
          </transition>
        </router-view>
      </el-main>
    </el-container>
  </el-container>
  </div>
</template>

<script setup>
/**
 * MainLayout —— 登录后的主框架（router 中路径 `/` 的父级布局组件）。
 *
 * 职责：左侧毛玻璃侧栏（品牌 + 按角色过滤的菜单）、右侧顶栏（标题 / 时钟 / 用户下拉）、
 *       内容出口 <router-view>。子路由（monitor、labs、approvals…）都渲染进 .main。
 *
 * 使用方：仅由 router/index.js 引用，页面组件不会直接实例化它。
 * props / emits：两者都没有 —— 数据全部来自 useAuthStore() 与当前路由，单向读取。
 * 副作用：① 每秒 tick 更新时钟；② 在 onMounted 里装配 utils/idle.js 的空闲登出监听，
 *          并在 onBeforeUnmount 里拆掉（否则离开框架后监听会残留、重复累积）。
 * 折叠态：没有 JS 布尔量，宽屏/窄屏由样式里的 @media (max-width: 900px) 自动切换成图标条。
 */
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { SwitchButton, UserFilled } from '@element-plus/icons-vue'
import { useAuthStore } from '../store/auth'
import { IDLE_TIMEOUT_MS, startIdleWatch } from '../utils/idle'

// ---- 依赖注入 ----
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

// ---- 派生状态：全部是 computed，store 或路由变化时模板自动重渲染 ----
/** 兜底成空对象：登出瞬间 auth.user 为 null，模板里 user.name 不会抛错 */
const user = computed(() => auth.user || {})
const roleText = computed(() => auth.roleText)
/** 当前路由路径，直接喂给 el-menu 的 default-active 完成高亮 */
const activePath = computed(() => route.path)
/** 管理员用红色标签、学生用绿色，属于纯展示映射 */
const roleTagType = computed(() => (user.value.role === 'ADMIN' ? 'danger' : 'success'))
/** 头像文字取姓名末两字（中文姓名更易辨识），无姓名时用 ? 占位 */
const initials = computed(() => (user.value.name || '?').slice(-2))
const role = computed(() => user.value.role)

/* 顶栏实时时钟：监控系统的仪式感细节 */
const clock = ref('')
let clockTimer = null
/** 把当前时间格式化成「YYYY-MM-DD 周X HH:mm:ss」写进 clock；只读本地时间，无网络开销 */
function tick() {
  const d = new Date()
  const p = (n) => String(n).padStart(2, '0')
  const week = ['日', '一', '二', '三', '四', '五', '六'][d.getDay()]
  clock.value = `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} 周${week} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

// ---- 菜单表 ----
/* 侧栏菜单全表：数组顺序就是显示顺序。
   roles 缺省表示「两种角色都可见」（实时监控 / 设备管理 / 公告通知 / 个人中心），
   写了 roles 的只对列出的角色出现 —— 真正的权限边界在 router 的 beforeEach，
   这里隐藏菜单只是为了不让用户点到会被弹回首页的入口。 */
const allMenus = [
  { path: '/monitor', title: '实时监控', icon: 'Monitor' },
  { path: '/labs', title: '实验室预约', icon: 'OfficeBuilding', roles: ['STUDENT'] },
  { path: '/my-reservations', title: '我的预约', icon: 'Calendar', roles: ['STUDENT'] },
  { path: '/approvals', title: '预约审批', icon: 'Stamp', roles: ['ADMIN'] },
  { path: '/devices', title: '设备管理', icon: 'Cpu' },
  { path: '/lab-manage', title: '实验室管理', icon: 'Setting', roles: ['ADMIN'] },
  { path: '/announcements', title: '公告通知', icon: 'Bell' },
  { path: '/users', title: '用户管理', icon: 'User', roles: ['ADMIN'] },
  { path: '/profile', title: '个人中心', icon: 'UserFilled' }
]
/** 按 role 过滤；role 尚未就绪（如首帧）时只剩无 roles 限制的公共项，不会闪出一堆管理入口 */
const menus = computed(() => allMenus.filter((m) => !m.roles || m.roles.includes(role.value)))

/**
 * 用户下拉的命令分发（el-dropdown 的 @command）
 * @param {string} cmd 'logout' | 'profile'
 * 副作用：logout 会清空 Pinia 与 localStorage 中的会话并跳转 /login；
 *         确认框点「取消」时走 catch 静默返回，不做任何事。
 */
function onCommand(cmd) {
  if (cmd === 'logout') {
    ElMessageBox.confirm('确定退出登录吗？', '提示', { type: 'warning' })
      .then(() => {
        auth.logout()
        router.push('/login')
      })
      .catch(() => {})
  } else if (cmd === 'profile') {
    router.push('/profile')
  }
}

/* 空闲登出 + 滑动续签：
   - 有操作 → 通知 store，必要时静默续签令牌，保持登录
   - 连续 10 分钟无操作 → 清登录态并回登录页 */
/* 这里只是「装配点」：真正的计时、事件监听与节流都在 utils/idle.js 里，
   组件只负责把两个回调接上。startIdleWatch 返回拆解函数，务必存下来在卸载时调用。 */
let stopIdleWatch = null

/** 挂载：先同步跑一次 tick 避免首帧时钟空白，再每秒刷新；同时开始监听空闲状态 */
onMounted(() => {
  tick()
  clockTimer = setInterval(tick, 1000)
  stopIdleWatch = startIdleWatch({
    timeoutMs: IDLE_TIMEOUT_MS,
    /* 有操作：仅当令牌剩余有效期不足阈值时才真正续签（见 store/auth.js renewIfNeeded） */
    onActivity: () => auth.renewIfNeeded(),
    /* 超时未操作：清会话 + 提示 + 回登录页；idle.js 内部已自行 stop，不会重复触发 */
    onIdle: () => {
      auth.logout()
      ElMessage.warning('已超过 10 分钟未操作，请重新登录')
      router.push('/login')
    }
  })
})
/** 卸载：两个定时/监听源都必须显式清理，否则离开主框架后会一直跑（时钟也会泄漏） */
onBeforeUnmount(() => {
  if (clockTimer) clearInterval(clockTimer)
  if (stopIdleWatch) stopIdleWatch()
})
</script>

<style scoped>
/* 外壳根：定位上下文 + 满高。整页光晕画在 body 上，这里只是壳 */
.layout-shell {
  position: relative;
  height: 100%;
}

.layout {
  height: 100%;
  background: transparent;
}

/* 侧栏背后的品牌蓝渐变层（玻璃"有颜色可透"的前提）。
   - 定位固定：内容区滚动时它不跟着动，侧栏通透感保持稳定
   - 宽度与侧栏同为 230px：多出来的部分会在内容区边缘露出一道色带
   - 右侧两段用 to right 的透明渐变收口：侧栏是半透白 + 模糊，
     若渐变硬切到透明，模糊会把那条边"抹"进侧栏右缘变成一道亮边；
     让它自己渐变收口就接得平了 */
.shell-glow {
  position: fixed;
  left: 0;
  top: 0;
  bottom: 0;
  width: var(--shell-side-width, 230px);
  z-index: 0;
  pointer-events: none;
  background:
    linear-gradient(to right, rgba(255, 255, 255, 0) 80%, rgba(255, 255, 255, 0.92) 100%),
    linear-gradient(
      180deg,
      rgba(87, 134, 254, 0.62) 0%,
      rgba(77, 107, 254, 0.40) 46%,
      rgba(63, 182, 201, 0.42) 100%
    );
}

/* 侧栏：其上的半透白玻璃。颜色来自背后的 .shell-glow，
   这里只负责"玻璃"本身：一层白 + 模糊 + 边缘高光。
   不透明度定在 0.55 是权衡结果：再低文字就压在蓝底上发灰，
   再高又把背后的渐变盖没了（0.72 时实测已看不出颜色）。 */
.aside {
  background: var(--shell-side-surface);
  backdrop-filter: var(--shell-side-blur);
  -webkit-backdrop-filter: var(--shell-side-blur);
  border-right: 1px solid var(--shell-border);
  box-shadow: inset -1px 0 0 rgba(255, 255, 255, 0.5);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  padding: 14px 10px;
  position: relative;
  z-index: 1;
}

/* 侧栏文字加深一档（玻璃更透后直接压在光晕上会发灰）。
   注意：菜单文字色由 el-menu 的 text-color 属性以内联样式下发（见模板），
   内联样式优先级高于类选择器，只写 CSS 会静默失效。 */
.aside .logo-text .t1 {
  color: var(--text-1);
}
.aside .logo-text .t2 {
  color: var(--side-text-dim);
}

.logo {
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 6px 8px 16px;
  margin-bottom: 6px;
  border-bottom: 1px solid rgba(87, 134, 254, 0.12);
}

/* 品牌徽章：与登录页同一枚渐变 SVG 标记 */
.logo-badge {
  width: 40px;
  height: 40px;
  flex-shrink: 0;
  display: block;
  filter: drop-shadow(0 6px 14px rgba(77, 107, 254, 0.35));
}

.logo-text .t1 {
  color: var(--text-1);
  font-size: 13.5px;
  font-weight: 600;
  letter-spacing: 0.3px;
}

.logo-text .t2 {
  color: var(--text-3);
  font-size: 9.5px;
  letter-spacing: 1.3px;
  margin-top: 3px;
}

/* 菜单容器：flex:1 吃掉 Logo 以下的剩余高度，菜单项少时侧栏底部也不会空出一截 */
.menu {
  border-right: none;
  flex: 1;
  padding: 0;
  /* 必须显式锁死横向滚动。
     overflow-y: auto 会让另一轴变成 auto，菜单项（44px 高 + 左右 padding/margin）
     一旦被浏览器算出哪怕 1px 的横向溢出，底部就会冒出一条横向滚动条；
     那条滚动条的滑块会套用全局 ::-webkit-scrollbar-thumb 的灰蓝色 #cdd5e4，
     在浅蓝侧栏底部就是一条突兀的灰色横杆。
     本容器只可能纵向溢出，横向永远不需要滚动，所以直接 hidden。
     注意：这个问题只在部分浏览器/滚动条样式下出现（无头 Chrome 不画），
     不能因为"本地看不出来"就删掉这个约束。 */
  overflow-x: hidden;
  overflow-y: auto;
  background: transparent;
}

/* 菜单项：圆角胶囊；选中态 = 品牌蓝淡底 + 描边 + 左侧竖条 */
.menu :deep(.el-menu-item) {
  margin: 3px 0;
  padding-left: 12px !important;
  border-radius: 11px;
  height: 44px;
  line-height: 44px;
  position: relative;
  border: 1px solid transparent;
  transition: background 0.2s var(--ease), color 0.2s var(--ease), border-color 0.2s var(--ease),
    transform 0.2s var(--ease);
}

.menu :deep(.el-menu-item:hover) {
  background: rgba(87, 134, 254, 0.08) !important;
  transform: translateX(2px);
}

.menu :deep(.el-menu-item.is-active) {
  background: linear-gradient(135deg, rgba(87, 134, 254, 0.16), rgba(77, 107, 254, 0.09)) !important;
  border-color: rgba(87, 134, 254, 0.22);
  color: var(--el-color-primary) !important;
  font-weight: 600;
}

/* 选中态左侧竖条：贴着胶囊左内边，圆角与胶囊一致 */
.menu :deep(.el-menu-item.is-active)::before {
  content: '';
  position: absolute;
  left: 0;
  top: 11px;
  bottom: 11px;
  width: 3px;
  border-radius: 3px;
  background: var(--el-color-primary);
}

/* 顶栏：毛玻璃 + 实时时钟（与侧栏同一层玻璃，边框用白色而非灰线，
   避免在光晕背景上出现一条硬边） */
.header {
  background: var(--shell-surface);
  backdrop-filter: var(--shell-blur);
  -webkit-backdrop-filter: var(--shell-blur);
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid var(--shell-border);
  position: relative;
  z-index: 5;
}

.header-left {
  display: flex;
  align-items: baseline;
  gap: 14px;
}

.header-title {
  font-size: 17px;
  font-weight: 700;
  letter-spacing: -0.2px;
  color: var(--text-1);
}

.header-clock {
  font-size: 12px;
  color: var(--text-2);
  letter-spacing: 0.5px;
}

/* 用户胶囊：边框常态设成透明而不是 none —— 悬停时只换颜色、不改边框宽度，
   否则 hover 瞬间会多出 2px，右侧内容被顶着横移一下 */
.user-chip {
  display: flex;
  align-items: center;
  gap: 9px;
  cursor: pointer;
  padding: 5px 10px;
  border-radius: 11px;
  border: 1px solid transparent;
  transition: background 0.2s ease, border-color 0.2s ease;
  outline: none;
}

.user-chip:hover {
  background: rgba(255, 255, 255, 0.7);
  border-color: rgba(87, 134, 254, 0.22);
}

.user-avatar {
  background: linear-gradient(135deg, #5786fe 0%, #4d6bfe 100%);
  font-size: 13px;
  flex-shrink: 0;
}

.user-name {
  font-size: 14px;
  color: var(--text-1);
  font-weight: 500;
}

/* 内容区不自己铺背景：整页光晕画在 body 上（styles.css 的 --app-bg），   这里必须保持透明，否则会用一层不透明渐变把 body 的光晕整片盖掉 ——
   侧栏是 backdrop-filter 取样它**背后**的像素，一旦内容区自铺背景，
   侧栏取到的就是这层背景而不是光晕，"更透"就永远看不出效果。
   页面本身不滚动（滚动发生在这个容器内部），故 body 的渐变不会被带走。 */
.main {
  background: transparent;
  padding: 18px 20px;
  overflow-y: auto;
}

/* 路由内容承载层：router-view 插槽内容外面那层普通元素（见模板注释）。
   只负责给 out-in 过渡一个稳定的子节点，不参与布局，所以不设高度百分比 ——
   各页面根节点都是自适应高度，设 100% 反而会让 .main 的滚动高度算错。 */
.view-host {
  width: 100%;
}

/* 窄屏：侧栏收成图标条，文字隐藏（避免拥挤） */
@media (max-width: 900px) {
  .aside { width: 68px !important; padding: 14px 8px; }
  .logo-text { display: none; }
  .logo { justify-content: center; padding: 6px 0 14px; }
  .menu :deep(.el-menu-item) { padding-left: 0 !important; justify-content: center; }
  .menu :deep(.el-menu-item span) { display: none; }
}
</style>

<style>
/* 用户下拉弹层：teleport 到 body 下，需用全局样式定制 */
.user-pop.el-popper {
  border-radius: var(--radius-card);
  border: 1px solid var(--ink-line);
  box-shadow: 0 18px 44px -18px rgba(24, 44, 96, 0.3);
  padding: 6px;
  min-width: 216px;
}

.user-pop .el-popper__arrow {
  display: none;
}

/* 弹层头部：当前登录用户信息卡 */
.user-pop .user-pop-head {
  list-style: none;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px;
  margin: 0 0 4px;
  border-radius: 11px;
  background: linear-gradient(135deg, rgba(87, 134, 254, 0.1), rgba(87, 134, 254, 0.04));
  border-bottom: 1px solid var(--ink-line);
}

.user-pop .up-avatar {
  background: linear-gradient(135deg, #5786fe 0%, #4d6bfe 100%);
  font-size: 14px;
  flex-shrink: 0;
}

.user-pop .up-name {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  font-weight: 600;
  color: var(--text-1);
}

.user-pop .up-sub {
  font-size: 11.5px;
  color: var(--text-2);
  margin-top: 3px;
}

/* 菜单项：圆角胶囊 + 主题色悬停 */
.user-pop .el-dropdown-menu__item {
  border-radius: 9px;
  padding: 9px 12px;
  margin: 2px 3px;
  font-size: 13.5px;
  color: #55607a;
  transition: background 0.15s ease, color 0.15s ease;
}

.user-pop .el-dropdown-menu__item .el-icon {
  margin-right: 8px;
  color: var(--text-2);
  transition: color 0.18s ease;
}

.user-pop .el-dropdown-menu__item:not(.is-disabled):hover,
.user-pop .el-dropdown-menu__item:not(.is-disabled):focus {
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
}

.user-pop .el-dropdown-menu__item:not(.is-disabled):hover .el-icon,
.user-pop .el-dropdown-menu__item:not(.is-disabled):focus .el-icon {
  color: var(--el-color-primary);
}

/* 退出登录：红色警示态 */
.user-pop .el-dropdown-menu__item.danger:not(.is-disabled):hover,
.user-pop .el-dropdown-menu__item.danger:not(.is-disabled):focus {
  background: var(--el-color-danger-light-9);
  color: var(--el-color-danger);
}

.user-pop .el-dropdown-menu__item.danger:not(.is-disabled):hover .el-icon,
.user-pop .el-dropdown-menu__item.danger:not(.is-disabled):focus .el-icon {
  color: var(--el-color-danger);
}

/* 分隔线：替代 EP 默认伪元素细线 */
.user-pop .el-dropdown-menu__item--divided {
  margin-top: 4px;
  border-top: 1px solid var(--ink-line);
}

.user-pop .el-dropdown-menu__item--divided::before {
  display: none;
}
</style>
