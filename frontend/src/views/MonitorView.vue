<template>
  <!-- 监控大屏：自上而下依次是「指标卡 → 趋势 + 状态分布 → 使用时长排行 → 实时状态卡」。
       前三块来自同一次聚合请求（同一份服务端快照），状态卡另走 /api/labs；整屏 30 秒刷一次 -->
  <div class="monitor">
    <!-- 指标卡：8 张卡由 statCards 计算属性生成，xs 下一行 2 张、lg 上一行 8 张 -->
    <el-row :gutter="12">
      <el-col v-for="s in statCards" :key="s.label" :xs="12" :sm="8" :md="6" :lg="3">
        <!-- 卡片本身只负责排版；图标色 / 底板透明度全部来自 statCards 里的 color 字段 -->
        <button v-if="linkFor(s)" class="stat-card jump-card" @click="router.push(linkFor(s))" :aria-label="s.label+'，查看详情'">
          <div class="stat-head">
            <span class="stat-label">{{ s.label }}</span>
            <span class="stat-icon"><el-icon><ArrowRight/></el-icon></span>
          </div>
          <div class="stat-value num">{{ s.value }}<span v-if="s.unit" class="stat-unit">{{ s.unit }}</span></div>
        </button>
        <div v-else class="stat-card">
          <div class="stat-head">
            <span class="stat-label">{{ s.label }}</span>
            <span class="stat-icon" :style="{ background: s.color + '14', color: s.color }">
              <el-icon><component :is="s.icon" /></el-icon>
            </span>
          </div>
          <div class="stat-value num">{{ s.value }}<span v-if="s.unit" class="stat-unit">{{ s.unit }}</span></div>
        </div>
      </el-col>
    </el-row>

    <!-- 左 16 栅格放趋势图、右 8 栅格放状态分布；窄屏（xs）自动上下堆叠 -->
    <el-row :gutter="12" class="mt">
      <el-col :xs="24" :lg="16">
        <div class="panel">
          <div class="panel-title">近 14 天预约趋势</div>
          <!-- 图表容器必须有确定高度（.chart-lg），否则 ECharts 初始化时拿到 0 高度不渲染 -->
          <div ref="trendRef" class="chart chart-lg"></div>
        </div>
      </el-col>
      <el-col :xs="24" :lg="8">
        <div class="panel">
          <div class="panel-title">预约状态分布</div>
          <div ref="pieRef" class="chart chart-lg"></div>
        </div>
      </el-col>
    </el-row>

    <!-- 使用时长排行：横向条形图，高度固定 240px（.chart-md），实验室多时每根条自动变薄，不滚动 -->
    <div class="panel mt">
      <div class="panel-title">实验室使用时长排行（近 14 天 · 小时）</div>
      <div ref="usageRef" class="chart chart-md"></div>
    </div>

    <!-- 实验室实时状态卡：数据来自 /api/labs，不是聚合接口；右上角是倒计时提示 -->
    <div class="panel mt">
      <div class="panel-title">
        实验室实时状态
        <span class="refresh-hint">{{ countdown }}s 后自动刷新</span>
      </div>
      <el-row :gutter="12">
        <!-- 卡片数量 = 实验室总数，lg 一行 6 张 -->
        <el-col v-for="lab in labs" :key="lab.id" :xs="24" :sm="12" :md="8" :lg="4">
          <!-- 背景色与描边由 chartTheme 的 labStatusSurface 按 currentStatus 内联给出；
               :class 只挂状态名，用于选中「使用中」的圆点脉冲与维护/关闭的降透明度 -->
          <div
            class="lab-card" role="button" tabindex="0" :aria-label="lab.name+'当日使用情况'"
            @click="selectRoom(lab)" @keydown.enter="selectRoom(lab)" @keydown.space.prevent="selectRoom(lab)"
            :class="statusClass(lab.currentStatus)"
            :style="{
              background: labStatusSurface(lab.currentStatus).bg,
              borderColor: labStatusSurface(lab.currentStatus).border
            }">
            <div class="lab-name">{{ lab.name }}</div>
            <div class="lab-room mono">{{ lab.building }} {{ lab.room }}</div>
            <!-- 文字色同样按状态取（labStatusText），与背景色一起构成「扫一眼能分辨」的编码 -->
            <div class="lab-status" :style="{ color: labStatusText(lab.currentStatus) }">
              <span class="dot"></span>{{ lab.currentStatus }}
            </div>
            <!-- todayReservations 是当日 PENDING + APPROVED 的条数，由后端一次算好 -->
            <div class="lab-meta">容量 {{ lab.capacity }} 人 · 今日 {{ lab.todayReservations }} 单</div>
          </div>
        </el-col>
      </el-row>
    </div>
  </div>
    <el-drawer :model-value="!!activeLab" title="实验室使用情况" size="500px" destroy-on-close append-to-body
        @close="closeRoom">
      <template v-if="activeLab">
        <h2>{{ activeLab.name }}</h2>
        <p>{{ activeLab.building }} {{ activeLab.room }} · {{ activeLab.capacity }} 人 · {{ activeLab.currentStatus }}</p>
        <LabTimetablePanel :lab-id="activeLab.id" />
      </template>
      <template #footer>
        <el-button v-if="activeLab && !auth.isAdmin" type="primary" @click="router.push({path:'/labs',query:{lab:activeLab.id}})">打开预约日历</el-button>
        <el-button v-if="activeLab" @click="router.push({path:'/devices',query:{lab:activeLab.id}})">查看设备</el-button>
      </template>
    </el-drawer>
</template>

<script setup>
import { useRouter, useRoute } from 'vue-router'
import { useAuthStore } from '../store/auth'
import LabTimetablePanel from '../components/LabTimetablePanel.vue'
/**
 * 监控大屏：全站聚合视图，STUDENT / ADMIN 都能进（后端 /api/stats 只校验登录）。
 *
 * 数据来源只有两个接口，30 秒一轮一起刷新：
 *   1) GET /api/stats/dashboard?days=14 —— 一次返回四块聚合数据
 *      { overview, trends, labUsage, statusDistribution }，服务端 Caffeine 缓存 30 秒
 *      （StatsService.dashboard，写操作会 @CacheEvict("stats") 整体清空）；
 *   2) GET /api/labs —— 实验室实时状态卡，currentStatus 由后端状态引擎算出
 *      （维护中 / 已关闭 优先，其次 使用中，再其次 60 分钟内即将开始，否则 空闲）。
 *
 * 四块图与字段的对应：
 *   - 指标卡        ← overview（Overview 的 12 个字段，8 张卡用到其中 9 个）
 *   - 近 14 天趋势   ← trends（TrendPoint: date / total / approved）
 *   - 状态分布环形图 ← statusDistribution（StatusCount: status / count，中文状态名）
 *   - 使用时长排行   ← labUsage（LabUsage: name / hours / reservations / utilization）
 *
 * 轮询策略：onMounted 起一个 1 秒 tick，countdown 减到 0 就重置为 30 并触发 refreshAll()。
 * 两个请求都带 { silent: true }，失败只静默保留上一轮数据，不弹全局提示。
 * 当前实现不做「页面隐藏时暂停」：切到后台后靠浏览器对定时器的节流（约 1 次/分钟）
 * 自然降频，回到前台再恢复。定时器与 ECharts 实例在 onBeforeUnmount 里统一释放。
 *
 * 配色约束：ECharts 是 canvas 渲染，读不到 CSS 变量，所有颜色必须从 utils/chartTheme 取。
 */
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import * as echarts from 'echarts'
import api from '../api'
import {
  brand,
  ink,
  semantic,
  statusColor,
  labStatusText,
  labStatusSurface,
  axisStyle,
  tooltipStyle,
  legendStyle
} from '../utils/chartTheme'

// ---- 数据状态：overview 只保留指标卡用的那块，其余三块直接喂给图表 ----
const overview = ref({})
const labs = ref([])
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const activeLab = computed(() => labs.value.find(l => l.id === Number(route.query.lab)))
function selectRoom(lab) {
  router.push({path:'/monitor',query:{lab:lab.id}})
}
function closeRoom() {
  if (route.path === '/monitor' && route.query.lab) router.replace('/monitor')
}
function linkFor(stat) {
  if (stat.label === '待审批' && auth.isAdmin) return {path:'/approvals', query:{status:'PENDING'}}
  if (stat.label === '设备总数') return '/devices'
  if (stat.label === '实验室总数') return auth.isAdmin ? '/lab-manage' : '/labs'
  return null
}
/* 倒计时只做展示，真正决定何时请求的是「减到 0」这一条件（见 onMounted 里的 tick） */
const countdown = ref(30)
/* 用普通变量而不是 ref 存定时器句柄：它不参与渲染，进响应式系统反而多一层无意义的依赖 */
let timer = null
let observer

// ---- 图表容器与实例：必须在 DOM 挂载后才能 echarts.init，因此实例在 onMounted 里创建 ----
const trendRef = ref(null)
const pieRef = ref(null)
const usageRef = ref(null)
let trendChart = null
let pieChart = null
let usageChart = null

// ---- 指标卡 ----
/**
 * 8 张指标卡的装配（纯映射，不做运算，唯一例外是「故障/维修」要把两个数相加）。
 *
 * 字段口径来自后端 Overview，必须按原样理解：
 *   totalLabs / openLabs  —— 实验室总数 / 配置状态为 OPEN 的数量（含维护中和已关闭）；
 *   inUseLabs            —— 只在 OPEN 的实验室里数「使用中」，维护中的不算在用；
 *   pendingApprovals     —— 全库待审批总数（不限今天），审批页红点用的也是它；
 *   todayTotal           —— 今天全部状态（含已驳回 / 已取消）的条数，不是「今天已生效」；
 *   faultyDevices + repairingDevices —— 故障与维修中合并成一张卡。
 * 副作用：无；返回值只被模板消费。
 */
const statCards = computed(() => {
  const o = overview.value || {}
  /* 图标仅用语义色点缀真实状态，普通指标统一品牌蓝（配色集中在 utils/chartTheme） */
  return [
    { label: '实验室总数', value: fmtNum(o.totalLabs), unit: '间', color: brand.main, icon: 'OfficeBuilding' },
    { label: '开放中', value: fmtNum(o.openLabs), unit: '间', color: semantic.success, icon: 'CircleCheck' },
    { label: '使用中', value: fmtNum(o.inUseLabs), unit: '间', color: semantic.danger, icon: 'VideoPlay' },
    { label: '待审批', value: fmtNum(o.pendingApprovals), unit: '单', color: semantic.warning, icon: 'Clock' },
    { label: '今日预约', value: fmtNum(o.todayTotal), unit: '单', color: brand.main, icon: 'Calendar' },
    { label: '设备总数', value: fmtNum(o.totalDevices), unit: '台', color: brand.main, icon: 'Cpu' },
    { label: '故障/维修', value: fmtNum((o.faultyDevices || 0) + (o.repairingDevices || 0)), unit: '台', color: semantic.danger, icon: 'WarningFilled' },
    { label: '活跃用户', value: fmtNum(o.activeUsers), unit: '人', color: brand.main, icon: 'User' }
  ]
})

/** 数字兜底：字段缺失（undefined / null）显示「-」，0 仍然显示 0，不用 0 冒充「无数据」。 */
function fmtNum(v) {
  return v === undefined || v === null ? '-' : v
}

/**
 * currentStatus → CSS 类名，只影响动画与透明度，不改颜色。
 * 颜色由 labStatusSurface / labStatusText（chartTheme）单独给，两套映射必须同时覆盖五种状态。
 * @param {string} s 后端算出的中文实时状态
 */
function statusClass(s) {
  return {
    使用中: 'st-busy',
    空闲: 'st-free',
    即将开始: 'st-soon',
    维护中: 'st-maint',
    已关闭: 'st-closed'
  }[s] || 'st-free'
}

/* 大屏的两次取数都是 30 秒轮询的一部分，统一带 silent：
   轮询失败只静默保留上一次数据，不弹全局提示（见 api/index.js 的 isSilent），
   与改造前「忽略轮询错误」的容错行为一致。 */
const POLL = { silent: true }

/**
 * 拉取实验室列表（实时状态卡的数据源）。
 * 注意参数位置：api.labs(params, opts)，第一个才是筛选条件；这里传 null + POLL，
 * 与改造前「不带筛选」的行为一致。副作用：覆盖 labs；失败静默（保留上一轮数据）。
 */
async function loadLabs() {
  try {
    labs.value = await api.labs(null, POLL)
  } catch (e) { /* 忽略轮询错误 */ }
}

/* 以下三个渲染函数保留原有的 setOption 逻辑，数据改由大屏聚合接口一次提供；
   所有颜色与网格样式取自 utils/chartTheme（ECharts 读不到 CSS 变量，必须集中管理） */
/**
 * 近 14 天预约趋势：柱（预约总数）+ 折线（已批准），共用同一套 x 轴。
 *
 * 数据映射：x 轴取 TrendPoint.date 的后 5 位（'2026-10-28' → '10-28'，省出横向空间）；
 * 柱高 = total（当天所有状态），折线 = approved（库里状态为 APPROVED，不派生已完成）。
 * 后端保证「按天循环生成、缺数据补 0」，返回条数恒为 14，所以 x 轴不会跳日期。
 * 为什么是柱+折线而不是双折线：两个量级接近但含义不同（申请量 vs 生效量），
 * 柱看总量、折线看转化，视觉上一眼能分出主次。
 * @param {Array<{date:string,total:number,approved:number}>} data 后端 trends 数组
 * 副作用：直接 setOption 到 trendChart，不触发 Vue 渲染。
 */
function renderTrends(data) {
  /* 只取 MM-DD：完整的 2026-10-28 在 14 个刻度下会挤在一起 */
  const dates = data.map((d) => d.date.slice(5))
  /* 图表实例可能还没创建（理论上数据晚于 onMounted），用短路保护避免空指针 */
  trendChart && trendChart.setOption({
    tooltip: tooltipStyle({ trigger: 'axis', axisPointer: { type: 'shadow', shadowStyle: { color: 'rgba(87,134,254,.07)' } } }),
    legend: legendStyle({ data: ['预约总数', '已批准'], top: 0, right: 4 }),
    grid: { left: 40, right: 20, top: 34, bottom: 26 },
    xAxis: Object.assign({ type: 'category', data: dates }, { axisLine: axisStyle().axisLine, axisTick: axisStyle().axisTick, axisLabel: axisStyle().axisLabel }),
    yAxis: Object.assign({ type: 'value', minInterval: 1 }, { axisLine: { show: false }, axisTick: axisStyle().axisTick, axisLabel: axisStyle().axisLabel, splitLine: axisStyle().splitLine }),
    series: [
      {
        name: '预约总数',
        type: 'bar',
        data: data.map((d) => d.total),
        barMaxWidth: 18,
        itemStyle: {
          /* 品牌蓝竖向渐变，比纯色更有立体感 */
          color: {
            type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
            colorStops: [
              { offset: 0, color: brand.bright },
              { offset: 1, color: brand.main }
            ]
          },
          borderRadius: [6, 6, 0, 0]
        }
      },
      /* 折线：smooth 抹平锯齿（14 个点多为 0~5 的小整数，直角折线太尖锐）；
         areaStyle 用同色竖向渐变填充线下面积，让「生效量」在视觉上有体量感 */
      {
        name: '已批准',
        type: 'line',
        data: data.map((d) => d.approved),
        smooth: true,
        symbol: 'circle',
        symbolSize: 6,
        itemStyle: { color: semantic.success },
        lineStyle: { width: 2.5, color: semantic.success },
        areaStyle: {
          color: {
            type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
            colorStops: [
              { offset: 0, color: 'rgba(18,183,106,.18)' },
              { offset: 1, color: 'rgba(18,183,106,0)' }
            ]
          }
        }
      }
    ]
  })
}

/**
 * 预约状态分布环形图。
 *
 * 状态口径：后端 StatsService.statusDistribution() 固定返回 6 项，顺序恒为
 * 「已完成 / 已生效 / 待审批 / 已驳回 / 已取消 / 候补中」，计数为 0 也会返回。
 * 顺序固定的意义：切片与图例的排列跨刷新不变，用户不会因为某个状态从 0 变 1
 * 就看到整圈颜色重新洗牌；前端因此可以直接按下标/名称取色，不必自己排序。
 * 其中「已完成 + 已生效」= 库里 APPROVED 的总数，两者互斥，与 ?status= 过滤同口径。
 * @param {Array<{status:string,count:number}>} data 中文状态名 + 计数
 * 副作用：直接 setOption 到 pieChart。
 */
function renderPie(data) {
  pieChart && pieChart.setOption({
    tooltip: tooltipStyle({ trigger: 'item', formatter: '{b}: {c} 单 ({d}%)' }),
    legend: legendStyle({ orient: 'vertical', right: 8, top: 'middle', itemGap: 10 }),
    series: [
      {
        type: 'pie',
        /* 内半径 44%、外半径 70%：挖空中心做成环形，中间留白用来「呼吸」，
           半径用百分比而不是像素，卡片放大缩小时不会溢出 */
        radius: ['44%', '70%'],
        /* 圆心左移到 36%：右侧留给竖排图例（见 legend 的 orient: 'vertical'） */
        center: ['36%', '52%'],
        avoidLabelOverlap: true,
        /* 描边与卡片同色（白），做出"切片之间留缝"的现代感 */
        itemStyle: { borderRadius: 6, borderColor: '#fff', borderWidth: 3 },
        label: { show: false },
        emphasis: { scale: true, scaleSize: 6 },
        /* 颜色按中文状态名取（STATUS_COLORS 的 key 是文案不是枚举），
           后端若改了状态措辞这里会静默落到兜底品牌色，改文案必须同步 chartTheme */
        data: data.map((d) => ({
          name: d.status,
          value: d.count,
          itemStyle: { color: statusColor(d.status) }
        }))
      }
    ]
  })
}

/**
 * 实验室使用时长排行（横向条形图）。
 *
 * 数据映射：x = hours（累计使用小时，后端已四舍五入到 1 位小数），
 * y = 实验室名称；tooltip 额外显示同一行的 reservations（单数）与 utilization（利用率）。
 * 截断：后端 labUsage 返回的是**全部实验室**（含 0 小时）并按 hours 降序，
 * 前端不做 topN 截断，全量渲染 —— 实验室总数不多时没必要藏数据，
 * 0 小时的实验室也保留在轴上，能直观看出「哪些实验室没被用起来」。
 * @param {Array<{labId,name,reservations,hours,utilization}>} data 已按 hours 降序
 * 副作用：直接 setOption 到 usageChart。
 */
function renderUsage(data) {
  /* 排行图要求最大值在最上方，而 ECharts 分类轴自下而上渲染，故统一按倒序排列。
     关键：yAxis、series 与 tooltip 必须引用**同一份** rows —— 之前 tooltip 用的是
     未倒序的 data 加 p.dataIndex，导致悬停时「预约单数 / 利用率」取到纵向镜像位置
     那个实验室的值（柱子名与「使用时长」却是对的，所以肉眼极难发现）。
     这里只保留一个数组、一处倒序，从结构上消除再次错位的可能。 */
  const rows = data.slice().reverse()
  usageChart && usageChart.setOption({
    tooltip: tooltipStyle({ trigger: 'axis', axisPointer: { type: 'shadow', shadowStyle: { color: 'rgba(87,134,254,.07)' } }, formatter: (ps) => {
      const p = ps[0]
      const item = rows[p.dataIndex]
      if (!item) return ''
      return `${p.name}<br/>使用时长：${p.value} 小时<br/>预约单数：${item.reservations} 单<br/>利用率：${item.utilization}%`
    } }),
    grid: { left: 130, right: 44, top: 10, bottom: 26 },
    xAxis: Object.assign({ type: 'value' }, { axisLine: { show: false }, axisTick: axisStyle().axisTick, axisLabel: axisStyle().axisLabel, splitLine: axisStyle().splitLine }),
    yAxis: Object.assign(
      { type: 'category', data: rows.map((d) => d.name) },
      { axisLine: axisStyle().axisLine, axisTick: axisStyle().axisTick, axisLabel: Object.assign({ width: 120 }, axisStyle().axisLabel) }
    ),
    series: [
      {
        type: 'bar',
        data: rows.map((d) => d.hours),
        barMaxWidth: 16,
        itemStyle: {
          /* 横向排行条：品牌蓝横向渐变，右端更亮，暗示"数值增长方向" */
          color: {
            type: 'linear', x: 0, y: 0, x2: 1, y2: 0,
            colorStops: [
              { offset: 0, color: brand.main },
              { offset: 1, color: brand.bright }
            ]
          },
          borderRadius: [0, 6, 6, 0]
        },
        label: { show: true, position: 'right', formatter: '{c}h', color: ink.text, fontSize: 12 }
      }
    ]
  })
}

/** 三张图同步重算尺寸；只挂一次 window resize 监听，避免每个图各自监听导致重复计算。 */
function resizeAll() {
  trendChart && trendChart.resize()
  pieChart && pieChart.resize()
  usageChart && usageChart.resize()
}

/* 大屏四块数据由一次聚合请求取回（原先为 4 次并行请求）。
   失败时静默保留上一次数据，与改造前的轮询容错行为一致。 */
/**
 * 大屏一轮取数：一次请求拿回 overview / trends / labUsage / statusDistribution 四块。
 *
 * days 写死 14，与页面标题「近 14 天」及排行标题保持一致；后端会把参数夹到 7~60。
 * 四块数据来自同一个服务端快照（StatsService.dashboard 里只查一次库），
 * 因此指标卡与图表不会出现「各取自不同时刻」的错位。
 * 副作用：写 overview，并对三张图 setOption；任一字段缺失时用空数组兜底，
 * 让图表退化成空轴而不是抛错。catch 里什么都不做 —— 轮询失败保留上一轮画面。
 */
async function loadDashboard() {
  try {
    const d = (await api.statsDashboard(14, POLL)) || {}
    /* 四块各自兜底：缓存命中旧版本或字段缺失时，不要让整屏因为一个 undefined 变白 */
    overview.value = d.overview || {}
    renderTrends(d.trends || [])
    renderPie(d.statusDistribution || [])
    renderUsage(d.labUsage || [])
  } catch (e) { /* 忽略轮询错误 */ }
}

/** 一轮刷新 = 聚合数据 + 实验室列表；两个请求互不依赖，故意不 await，任一失败不影响另一块。 */
function refreshAll() {
  loadDashboard()
  loadLabs()
}

/**
 * 挂载：建图 → 绑 resize → 立刻取一次数 → 起 1 秒 tick。
 * 副作用：创建三个 ECharts 实例、注册 window 监听、启动 setInterval，三样都必须被卸载钩子回收。
 * 首次 refreshAll 不能省：否则首屏要空等 30 秒才有数据。
 */
onMounted(() => {
  trendChart = echarts.init(trendRef.value)
  pieChart = echarts.init(pieRef.value)
  usageChart = echarts.init(usageRef.value)
  observer = new ResizeObserver(resizeAll)
  observer.observe(trendRef.value)
  window.addEventListener('resize', resizeAll)
  refreshAll()
  /* 用 1 秒 tick 而不是直接 setInterval(refreshAll, 30000)：
     需要把剩余秒数渲染到右上角，只能自己倒数；到 0 时先把计数复位再发请求 */
  timer = setInterval(() => {
    countdown.value -= 1
    if (countdown.value <= 0) {
      countdown.value = 30
      refreshAll()
    }
  }, 1000)
})

/**
 * 卸载（注意这里是 onBeforeUnmount，不是 onUnmounted）：必须清掉三样东西。
 * 顺序有讲究：先 clearInterval，保证不会有新一轮请求在图表 dispose 之后再 setOption
 * （对已销毁实例 setOption 会报 "Instance disposed"）；再解绑 resize；最后 dispose 释放 canvas。
 * 漏掉任何一步，页面切走后定时器仍在每秒跑，ECharts 实例也不会被 GC，属于典型内存泄漏。
 */
onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
  observer?.disconnect()
  window.removeEventListener('resize', resizeAll)
  ;[trendChart, pieChart, usageChart].forEach((c) => c && c.dispose())
})
</script>

<style scoped>
/* 统计卡片：与登录页同一套柔阴影 / 大圆角，hover 轻抬 */
.stat-card {
  background: #fff;
  border: 1px solid var(--ink-line);
  border-radius: var(--radius-card);
  padding: 16px 18px 14px;
  box-shadow: var(--card-shadow);
  transition: box-shadow 0.24s ease, transform 0.24s var(--ease), border-color 0.24s ease;
}

.stat-card:hover {
  box-shadow: var(--card-shadow-hover);
  transform: translateY(-2px);
  border-color: rgba(87, 134, 254, 0.22);
}

/* 指标卡内部排版：标签与图标左右分置，数值独占一行 —— 34px 的字号是大屏远距离可读的下限 */
.stat-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.stat-label {
  font-size: 12.5px;
  color: var(--text-2);
}

.stat-icon {
  width: 30px;
  height: 30px;
  border-radius: 9px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
  flex-shrink: 0;
}

.stat-value {
  font-size: 34px;
  font-weight: 700;
  line-height: 1.1;
  margin-top: 10px;
  letter-spacing: -0.5px;
  color: var(--text-1);
}

.stat-unit {
  font-size: 13px;
  font-weight: 500;
  color: var(--text-2);
  margin-left: 4px;
  letter-spacing: 0;
}

/* 面板容器：白底 + 统一圆角阴影，三张图都套在这一层里，和指标卡保持同一套视觉语言 */
.panel {
  background: #fff;
  border-radius: var(--radius-card);
  border: 1px solid var(--ink-line);
  padding: 16px 18px;
  box-shadow: var(--card-shadow);
}

.panel-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--text-1);
  margin-bottom: 10px;
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.refresh-hint {
  font-size: 12px;
  font-weight: 400;
  color: var(--text-3);
}

/* 图表高度：ECharts 以容器高度为画布高度，不给高度就是 0 高白屏，
   两档高度分别给「双图并排」和「单图通栏」使用 */
.chart-lg {
  height: 280px;
}

.chart-md {
  height: 240px;
}

/* 实验室状态卡：底色与描边由 chartTheme 的状态色板给出（内联 style），
   这里只负责形状、阴影与文字层级 */
.lab-card {
  border-radius: var(--radius-card);
  padding: 14px;
  margin-bottom: 10px;
  border: 1px solid var(--ink-line);
  background: #fff;
  position: relative;
  overflow: hidden;
  box-shadow: var(--card-shadow);
  transition: transform 0.22s var(--ease), box-shadow 0.22s ease;
}

.lab-card:hover {
  transform: translateY(-3px);
  box-shadow: var(--card-shadow-hover);
}

.lab-name {
  font-size: 15px;
  font-weight: 600;
  color: var(--text-1);
}

.lab-room {
  font-size: 12px;
  color: var(--text-3);
  margin: 4px 0 10px;
}

.lab-status {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  font-weight: 600;
  margin-bottom: 8px;
}

.dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: currentColor;
}

.lab-meta {
  font-size: 12px;
  color: var(--text-3);
}

/* "使用中"才让圆点脉冲（真实活动状态），其余状态保持静态 */
.st-busy .dot { animation: dot-pulse 1.6s infinite; }
.st-maint { opacity: 0.8; }
.st-closed { opacity: 0.68; }

.monitor .stat-card {background:white;border:1px solid var(--line);border-radius:18px;width:100%;box-shadow:none;text-align:left;height:100%;padding:16px;transform:none}
.monitor .stat-card:hover {box-shadow:none;transform:none}
.monitor .stat-card.jump-card:hover,.monitor .lab-card:hover {background:#eaf2ff!important;border-color:#a8c7fa!important;transform:translateY(-2px)}
.monitor .jump-card .stat-icon {color:var(--blue);background:#e8f0fe}
.monitor .panel {border:1px solid var(--line);box-shadow:none;border-radius:19px;padding:18px}
.monitor .lab-card {cursor:pointer;border-radius:16px}
.monitor .panel-title {font-size:16px;font-weight:550}
@media(max-width:640px){
  .monitor .stat-card {padding:13px;min-height:96px}
  .monitor .panel {padding:13px}
  .monitor .stat-value {font-size:23px}
}
</style>
