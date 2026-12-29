<template>
  <!-- 工具条：左侧是当前周范围 + 实验室标识（让弹层里也能看出在看哪间），右侧是翻周按钮。
       翻周直接改 weekStart 再 load，不缓存任何一周的数据 -->
  <div class="week-panel">
    <div class="week-toolbar">
      <div class="week-meta">
        <span class="week-range">{{ weekRangeText }}</span>
        <span class="week-lab mono">{{ labCode }} · {{ building }} {{ room }}</span>
      </div>
      <div class="week-actions">
        <el-button size="small" @click="shiftWeek(-7)">上一周</el-button>
        <el-button size="small" @click="resetWeek">本周</el-button>
        <el-button size="small" @click="shiftWeek(7)">下一周</el-button>
      </div>
    </div>

    <!-- 周表网格：CSS Grid 定位，列宽 86px + 7 × minmax(112px, 1fr)。
         子元素不写 grid-row / grid-column，而是靠 DOM 顺序自动流式填充：
         先输出 1 个「角标」+ 7 个日期表头（恰好第 1 行 8 格），
         随后每个时段输出「1 个时段格 + 7 个日格」（每行 8 格），
         所以外层是时段循环、内层是日期循环，行数 = 5 个固定时段，列数 = 7 天。
         单元格数据不靠二维数组下标取，而是用 cellItems(day, slot) 现算（见 script）。 -->
    <div v-loading="loading" class="week-scroll">
      <div class="week-grid">
        <div class="week-corner">时段 \ 日期</div>
        <div v-for="d in weekDays" :key="d.date" class="week-day" :class="{ 'is-today': d.isToday }">
          <b>{{ d.weekday }}</b>
          <small>{{ d.shortDate }}</small>
        </div>
        <template v-for="slot in SLOTS" :key="slot.value">
          <div class="week-slot">
            <span>{{ slot.start }}</span>
            <span>{{ slot.end }}</span>
          </div>
          <!-- 单个格子：外层两个类只管"底"——is-past 换灰底表示这一格的时间已经过去，
               has-data 加一圈淡蓝描边让有预约的行更容易被扫到。
               真正表示预约颜色的类是里面 .week-item 的 is-approved / is-pending（见下方注释）。
               注意顺序：先判定有没有预约，再决定空态文案是「已过」还是「空闲」，
               所以已过去的时段只要当时有批准过的预约，仍然会显示绿色条目（历史事实不隐藏）。 -->
          <div
            v-for="d in weekDays"
            :key="slot.value + d.date"
            class="week-cell"
            :class="{ 'is-past': isPastCell(d, slot), 'has-data': cellItems(d, slot).length > 0 }">
            <template v-if="cellItems(d, slot).length">
              <!-- 一个格子可能塞多条（历史数据允许重叠）：逐条列出，不合并、不取最大。
                   类名由状态小写拼成 → is-approved / is-pending，配色在样式里按类名给；
                   后端此接口只返回 PENDING 与 APPROVED，所以只会命中这两种。 -->
              <div
                v-for="item in cellItems(d, slot)"
                :key="item.id"
                class="week-item"
                :class="'is-' + item.status.toLowerCase()"
                :title="`${item.title}（${item.startTime}-${item.endTime}，${statusText(item.status)}）`">
                <span class="week-item__title">{{ item.title }}</span>
                <span class="week-item__status">{{ statusText(item.status) }}</span>
              </div>
            </template>
            <!-- 空态文案复用了 isPastCell 的判断，保证与格子的灰底口径一致，
                 不会出现「灰底写着空闲」这种自相矛盾的显示 -->
            <span v-else class="week-cell__empty">{{ isPastCell(d, slot) ? '已过' : '空闲' }}</span>
          </div>
        </template>
      </div>
    </div>

    <!-- 图例：与格子里实际用到的 4 种视觉状态一一对应；右侧提示语随 mode 变化（tipText） -->
    <div class="week-legend">
      <span><i class="dot dot-approved"></i>已批准</span>
      <span><i class="dot dot-pending"></i>待审批</span>
      <span><i class="dot dot-past"></i>已过时段</span>
      <span><i class="dot dot-free"></i>空闲</span>
      <span class="week-tip">{{ tipText }}</span>
    </div>
  </div>
</template>

<script setup>
/* 实验室「周预约表」：按 labId + 周一日期取 /labs/{id}/week。
   学生页与管理员页共用；mode 只影响右下角的提示语（学生提示时段可预约，管理员是只读视图）。 */

/* 使用方：LabsView.vue（mode="student"）与 LabManageView.vue（mode="admin"），都放在 980px 弹层里。
   props 契约：
   - labId               必填；变化时把周重置到「本周」并重新取数（见文件末尾 watch）
   - labCode/building/room  纯展示，只用来在工具条拼一行实验室标识
   - mode                'student' | 'admin'，仅决定 tipText；取数与渲染完全一致
   没有 emits：格子不可点，预约动作在页面的预约弹窗里完成，此组件只负责"看"。 */
import { computed, ref, watch } from 'vue'
import api from '../api'
import { RESERVATION_SLOTS as SLOTS } from '../utils/slots'

const props = defineProps({
  labId: { type: [Number, String], default: null },
  labCode: { type: String, default: '' },
  building: { type: String, default: '' },
  room: { type: String, default: '' },
  /** student：可预约视角；admin：只读管理视角 */
  mode: { type: String, default: 'student' }
})

// ---- 时间与数据状态 ----
/* 组件唯一的时间状态：当前这一周的周一，格式 'YYYY-MM-DD'。
   它同时是 /labs/{id}/week 的 start 参数，翻周 = 改它再重新请求，不做本地缓存。 */
const weekStart = ref(mondayStr(new Date()))
/* 接口原样返回的一周预约（已按 date、startTime 排好序），单元格需要时才过滤 */
const data = ref([])
const loading = ref(false)

const tipText = computed(() =>
  props.mode === 'admin'
    ? '管理员只读视图：此处仅查看占用情况，代预约请使用学生账号'
    : '「预约」按钮只能选择空闲且未过时间的时段'
)

function pad(n) {
  return String(n).padStart(2, '0')
}

function fmtDate(d) {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

function todayStr() {
  return fmtDate(new Date())
}

/** 取某个日期所在周的周一
 *  以周一为一周起点（国内课表习惯），而不是 JS 里 getDay() 的「周日 = 0」：
 *  周日要回退 6 天，若按 1 - day 直接算会把周日的周算到下一周去。
 *  @param {Date|string} date 该周内任意一天
 *  @returns {string} 'YYYY-MM-DD' 格式的周一日期 */
function mondayStr(date) {
  const d = new Date(date)
  d.setHours(0, 0, 0, 0)
  const day = d.getDay() // 0 = 周日
  d.setDate(d.getDate() + (day === 0 ? -6 : 1 - day))
  return fmtDate(d)
}

/* 7 列日期表头：依赖 weekStart，只在翻周时重算。
   一次性把展示需要的 weekday / 短日期 / 是否今天都算好，模板里就不用再写时间运算；
   isToday 用日期字符串比较（而不是比时间戳），避免同一天不同时分被判定成不同天。 */
const weekDays = computed(() => {
  if (!weekStart.value) return []
  const start = new Date(`${weekStart.value}T00:00:00`)
  const names = ['周一', '周二', '周三', '周四', '周五', '周六', '周日']
  return names.map((weekday, i) => {
    const d = new Date(start)
    d.setDate(start.getDate() + i)
    const date = fmtDate(d)
    return {
      weekday,
      date,
      shortDate: `${d.getMonth() + 1}-${d.getDate()}`,
      isToday: date === todayStr()
    }
  })
})

/** 工具条上的「周一 ~ 周日」区间文案，同样只依赖 weekStart */
const weekRangeText = computed(() => {
  if (!weekStart.value) return ''
  const start = new Date(`${weekStart.value}T00:00:00`)
  const end = new Date(start)
  end.setDate(start.getDate() + 6)
  return `${weekStart.value} ~ ${fmtDate(end)}`
})

/** 状态 → 中文；此接口只返回 PENDING / APPROVED，取不到时原样回显，方便发现异常数据 */
function statusText(s) {
  return { PENDING: '待审批', APPROVED: '已批准' }[s] || s
}

/**
 * 某天某固定时段内的预约（允许历史数据出现多条重叠）。
 * 判定用「区间相交」而不是「起始时间相等」：r 的 [startTime, endTime) 与
 * slot 的 [start, end) 只要重叠就算占用，这样即使有历史数据跨了两个时段也能正确显示。
 * 每格调用一次（7×5=35 次），数据量是一周内的预约，直接 filter 足够。
 * @param {{date:string}} day  weekDays 里的一天
 * @param {{start:string,end:string}} slot  utils/slots.js 里的固定时段
 * @returns {Array} 该格内的预约列表
 */
function cellItems(day, slot) {
  return (data.value || []).filter(
    (r) => r.date === day.date && slot.start < r.endTime && r.startTime < slot.end
  )
}

/** 该格是否已经过去（今天之前的日期，或今天且时段已开始）
 *  判定优先级：① 日期早于今天 → 已过；② 晚于今天 → 未过；③ 同一天再比分钟。
 *  注意"已开始即算已过"（不等到 end），因为预约需要在时段开始前提交，已开始的格子不可能再被约。
 *  @param {{date:string}} day  weekDays 里的一天
 *  @param {{start:string}} slot 固定时段
 *  @returns {boolean} */
function isPastCell(day, slot) {
  const today = todayStr()
  if (day.date < today) return true
  if (day.date > today) return false
  const now = new Date()
  return now.getHours() * 60 + now.getMinutes() >= toMinutes(slot.start)
}

/** 把 'HH:mm' 转成当天第几分钟，方便和「现在几点」直接比大小 */
function toMinutes(hm) {
  const [h, m] = String(hm || '').split(':')
  return Number(h) * 60 + Number(m)
}

/**
 * 拉取「当前实验室 + 当前周」的 7 天预约。
 * 无参数：依赖 props.labId 与 weekStart.value，任一为空直接返回（弹层未打开 / 未选实验室）。
 * 副作用：改 loading 与 data；失败时清空 data，防止翻周失败后仍显示上一周的内容。
 */
async function load() {
  if (!props.labId || !weekStart.value) return
  loading.value = true
  try {
    data.value = (await api.labWeek(props.labId, weekStart.value)) || []
  } catch (e) {
    /* 拦截器已提示，保留空表 */
    data.value = []
  } finally {
    loading.value = false
  }
}

/**
 * 翻周：在当前周一的基准上加减天数（上一周 -7、下一周 +7），保持"周一"不变。
 * 先改 weekStart（触发 weekDays / weekRangeText 重算）再 load 取新数据，
 * 两步是分开的 —— 表头立刻切到新周，数据到达前显示 loading，不会出现旧数据配新表头。
 * @param {number} days 偏移天数，模板里只传 -7 或 7
 */
function shiftWeek(days) {
  if (!weekStart.value) return
  const d = new Date(`${weekStart.value}T00:00:00`)
  d.setDate(d.getDate() + days)
  weekStart.value = fmtDate(d)
  load()
}

/** 回到本周：重算今天所在周的周一；若本来就在本周，weekStart 不变但依旧重新请求一次（当作刷新） */
function resetWeek() {
  weekStart.value = mondayStr(new Date())
  load()
}

/* 只监听 labId：immediate 让挂载即取数；换实验室时先回到本周再请求，
   否则会带着上一间实验室翻到的历史周去查新实验室，用户看到的是不相关的周。 */
watch(
  () => props.labId,
  (id) => {
    if (!id) return
    weekStart.value = mondayStr(new Date())
    load()
  },
  { immediate: true }
)
</script>

<style scoped>
/* ================= 周预约表 ================= */
.week-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}

.week-meta {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.week-range {
  font-size: 14px;
  font-weight: 600;
  color: #1e232c;
}

.week-lab {
  font-size: 12px;
  color: #98a1b0;
}

.week-actions {
  display: flex;
  gap: 8px;
}

/* 横向滚动容器：7 天 × 最小 112px 在窄屏放不下，宁可横向滚动也不压窄列宽，
   否则格子里的小字会挤成两三行、课表失去"一眼扫过"的作用 */
.week-scroll {
  overflow-x: auto;
  padding-bottom: 4px;
}

/* 网格列定义：首列固定 86px 放时段（内容宽度稳定），其余 7 列等分且最小 112px。
   min-width 与 .week-scroll 的横向滚动配合：窗口再窄也不会把列压到 112px 以下。 */
.week-grid {
  display: grid;
  grid-template-columns: 86px repeat(7, minmax(112px, 1fr));
  gap: 6px;
  min-width: 900px;
}

.week-corner,
.week-day {
  background: #f5f8ff;
  border: 1px solid #eef1f7;
  border-radius: 8px;
  padding: 8px 6px;
  text-align: center;
}

.week-corner {
  font-size: 12px;
  color: #98a1b0;
  display: flex;
  align-items: center;
  justify-content: center;
}

.week-day b {
  display: block;
  font-size: 13px;
  color: #1e232c;
}

.week-day small {
  font-size: 11px;
  color: #98a1b0;
}

.week-day.is-today {
  background: #eef3ff;
  border-color: #c9d8ff;
}

.week-day.is-today b {
  color: #4d6bfe;
}

.week-slot {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
  font-family: Consolas, Monaco, "Courier New", monospace;
  font-size: 11px;
  color: #5b6472;
  background: #f7f9fd;
  border: 1px solid #eef1f7;
  border-radius: 8px;
}

.week-cell {
  min-height: 64px;
  padding: 4px;
  border: 1px solid #eef1f7;
  border-radius: 8px;
  background: #fbfcff;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

/* 已过去的格子：只把底色压暗一档，不动里面的条目颜色 ——
   历史预约（绿/橙）仍然要看得清，否则回看上一周就分不出当时约没约上 */
.week-cell.is-past {
  background: #f6f7f9;
}

/* 有数据的格子：描边加深当提示，扫视时能快速定位到有预约的行 */
.week-cell.has-data {
  border-color: #dbe5ff;
}

.week-cell__empty {
  margin: auto;
  font-size: 11px;
  color: #b6bec9;
}

.week-cell.is-past .week-cell__empty {
  color: #c4c9d1;
}

.week-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 4px;
  padding: 3px 5px;
  border-radius: 5px;
  font-size: 11px;
  line-height: 1.4;
  border-left: 2px solid transparent;
}

/* 颜色语义集中在这里：绿 = 已批准（可放心去）、橙 = 待审批（还可能被拒）、
   灰 = 已过、浅灰蓝 = 空闲。左侧 2px 竖条是重点色，底色只做很淡的衬底，
   保证一条格子里挤两三条预约时也能各自区分开。 */
.week-item.is-approved {
  background: #e9f9f1;
  border-left-color: #12b76a;
  color: #0b7a47;
}

.week-item.is-pending {
  background: #fff6e8;
  border-left-color: #f59e0b;
  color: #b45309;
}

.week-item__title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 70%;
}

.week-item__status {
  flex-shrink: 0;
  font-size: 10px;
  opacity: 0.85;
}

.week-legend {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  margin-top: 12px;
  font-size: 12px;
  color: #5b6472;
}

.week-legend .dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  margin-right: 4px;
}

.dot-approved { background: #12b76a; }
.dot-pending { background: #f59e0b; }
.dot-past { background: #c4c9d1; }
.dot-free { background: #e3e8f0; border: 1px solid #cfd7e4; }

.week-tip {
  margin-left: auto;
  font-size: 11px;
  color: #98a1b0;
}
</style>
