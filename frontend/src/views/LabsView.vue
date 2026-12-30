<template>
  <section class="booking">
    <div class="page-top">
      <h1 class="page-title">实验室预约</h1>
      <div class="inline calendar-tools">
        <el-button @click="moveTo(today)">今天</el-button>
        <button class="icon-btn" :disabled="!canPrev" :aria-label="singleDay?'上一天':'上一周'" @click="shift(-7)"><el-icon><ArrowLeft/></el-icon></button>
        <button class="icon-btn" :disabled="!canNext" :aria-label="singleDay?'下一天':'下一周'" @click="shift(7)"><el-icon><ArrowRight/></el-icon></button>
        <el-date-picker v-model="chosen" :clearable="false" :disabled-date="disabledDate" value-format="YYYY-MM-DD" format="YYYY 年 M 月 D 日" aria-label="跳转到日期"/>
      </div>
      <div class="inline right-actions">
        <el-radio-group v-model="mode" aria-label="日历视图">
          <el-radio-button value="week">周</el-radio-button>
          <el-radio-button value="day">日</el-radio-button>
        </el-radio-group>
        <button class="icon-btn" title="刷新时段" aria-label="刷新时段" @click="refresh(false)"><el-icon><Refresh/></el-icon></button>
        <el-button type="primary" :icon="Plus" :disabled="!available" @click="quickBook">新建预约</el-button>
      </div>
    </div>
    <div class="book-layout">
      <aside class="sheet picker">
        <div class="inline picker-head">
          <h2>选择实验室</h2>
          <button class="icon-btn" aria-label="筛选实验室" :class="{selected:filtersOn}" @click="showFilters=!showFilters">
            <el-icon><Operation/></el-icon>
          </button>
        </div>
        <el-input v-model="search" clearable :prefix-icon="Search" placeholder="名称、楼栋或设备" />
        <div class="filters" v-if="showFilters || filtersOn">
          <el-select v-model="building" placeholder="全部楼栋" clearable>
            <el-option v-for="b in buildings" :key="b" :label="b" :value="b"/>
          </el-select>
          <el-input-number v-model="minimum" :min="1" :max="9999" controls-position="right" placeholder="最少人数"/>
          <el-select v-model="category" placeholder="所有类别" clearable>
            <el-option v-for="c in categories" :key="c" :label="c" :value="c"/>
          </el-select>
          <el-select v-model="state" placeholder="全部状态" clearable>
            <el-option v-for="(v,k) in states" :key="k" :label="v" :value="k"/>
          </el-select>
          <button class="soft-link" @click="resetFilters">重置筛选</button>
        </div>
        <div class="lab-choices">
          <button v-for="(l,index) in filtered" :key="l.id" class="lab-choice" :aria-pressed="lab?.id===l.id"
                  :class="{active:lab?.id===l.id}" @click="selectLab(l)">
            <span class="lab-symbol" :class="'tone-'+index%5"><el-icon><component :is="symbol(l)"/></el-icon></span>
            <span class="lab-copy"><strong>{{ l.name }}</strong><small>{{ l.room }} · {{ l.capacity }} 人</small></span>
            <el-icon v-if="l.status !== 'OPEN'" :title="states[l.status]"><Lock/></el-icon>
            <el-icon v-else-if="lab?.id===l.id" class="check"><Select/></el-icon>
          </button>
        </div>
        <div v-if="!filtered.length && !busy" class="empty-lab">未找到实验室 <button class="soft-link" @click="resetFilters">清空筛选</button></div>
      </aside>

      <section class="sheet planner" v-loading="busy">
        <template v-if="lab">
          <header class="lab-summary">
            <div>
              <div class="inline lab-heading"><h2>{{ lab.name }}</h2>
                <button class="soft-link" @click="details=true" aria-label="实验室详情" title="实验室详情"><el-icon><InfoFilled/></el-icon></button>
              </div>
              <div class="metadata">
                <span><el-icon><Location/></el-icon>{{ lab.building }} {{ lab.room }}</span>
                <span><el-icon><User/></el-icon>{{ lab.capacity }} 人</span>
                <span><el-icon><Clock/></el-icon>{{ lab.openTime }} – {{ lab.closeTime }}</span>
              </div>
            </div>
            <div class="legend">
              <span class="free">可预约</span>
              <span class="held">待审批</span>
              <span class="taken">已预约</span>
            </div>
          </header>
          <div v-if="lab.status !== 'OPEN'" class="info-strip">{{ states[lab.status] }} · 当前暂停预约和候补</div>
          <div class="calendar" @touchstart.passive="touch=$event.touches[0]" @touchend.passive="swipe" :class="{single:singleDay}" :style="{ '--cols':days.length }">
            <div class="time-head"><el-icon><Clock/></el-icon>时段</div>
            <div v-for="day in days" :key="day" class="day-head" :class="{highlight:day===chosen}">
              <button :aria-label="day" @click="chosen=day">{{ weekday(day) }}<strong :class="{today:day===today}">{{ shortDate(day) }}</strong></button>
            </div>
            <template v-for="(slot,index) in slots" :key="slot.start">
              <div class="time-col"><span>{{ periods[index] || '时段' }}</span><b>{{ slot.start }}</b><small>{{ slot.end }}</small></div>
              <div v-for="day in days" :key="day" class="time-cell" :class="{highlight:day===chosen}">
                <button class="slot" :title="cell(day,slot).record?.title" :class="cell(day,slot).type" :disabled="!cell(day,slot).allowed"
                  :aria-label="day+' '+slot.start+' '+cell(day,slot).label + (cell(day,slot).record && cell(day,slot).allowed ? (cell(day,slot).mine ? ' 我的预约' : ' 可候补') : '')"
                  :data-date="day" :data-start="slot.start" @click="open(day,slot)">
                  <template v-if="cell(day,slot).record && cell(day,slot).allowed">
                    <b>{{ cell(day,slot).record.title }}</b>
                    <small>{{ cell(day,slot).label }}</small>
                    <span v-if="cell(day,slot).mine" class="own-link">我的预约</span>
                    <span v-else class="queue-link"><el-icon><Plus/></el-icon>可候补</span>
                  </template>
                  <template v-else-if="cell(day,slot).allowed">
                    <el-icon><Plus/></el-icon><span>可预约</span>
                  </template>
                  <template v-else>{{ cell(day,slot).label }}</template>
                </button>
              </div>
            </template>
          </div>
          <div class="calendar-note">
            <span>可预约至 {{ shortDate(lastDate) }} · 点击已占用时段可加入候补</span>
            <button class="soft-link" @click="details=true">实验室详情<el-icon><ArrowRight/></el-icon></button>
          </div>
        </template>
        <el-empty v-else description="请选择实验室"/>
      </section>
    </div>
    <el-drawer v-model="details" title="实验室详情" size="450px" append-to-body destroy-on-close>
      <template v-if="lab">
        <h2>{{ lab.name }}</h2>
        <p>{{ lab.description }}</p>
        <dl class="facts">
          <dt>编号</dt><dd>{{ lab.code }}</dd>
          <dt>位置</dt><dd>{{ lab.building }} {{ lab.room }}</dd>
          <dt>开放时间</dt><dd>{{ lab.openTime }} – {{ lab.closeTime }}</dd>
          <dt>容纳人数</dt><dd>{{ lab.capacity }} 人</dd>
          <dt>负责人</dt><dd>{{ lab.manager }} {{ lab.phone }}</dd>
          <dt>当前状态</dt><dd>{{ lab.currentStatus }}</dd>
          <dt>设备</dt><dd>{{ lab.deviceCount }} 台 · 故障或维修 {{ lab.faultyCount }} 台</dd>
          <dt>主要设备</dt><dd>{{ lab.equipment || '暂无' }}</dd>
        </dl>
        <LabTimetablePanel :lab-id="lab.id"/>
      </template>
    </el-drawer>
    <BookingDrawer v-if="target" :key="target.date+target.slot.start+target.lab.id" :target="target"
      @close="target=null" @refresh="refresh(true)" @success="success"/>
  </section>
</template>

<script setup>
import { computed, ref, watch, onMounted, onBeforeUnmount } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElNotification } from 'element-plus'
import { Search, Plus } from '@element-plus/icons-vue'
import { useAuthStore } from '../store/auth'
import api from '../api'
import LabTimetablePanel from '../components/LabTimetablePanel.vue'
import BookingDrawer from '../components/BookingDrawer.vue'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const states = {OPEN:'开放中', MAINTENANCE:'维护中', CLOSED:'已关闭'}
const periods = ['第一节','第二节','第三节','第四节','第五节']
const search = ref('')
const building = ref('')
const category = ref('')
const state = ref('')
const minimum = ref()
const showFilters = ref(false)
const filtersOn = computed(() => !!(building.value || category.value || state.value || minimum.value))
const labs = ref([])
const selectedId = ref(null)
const details = ref(false)
const target = ref(null)
const today = ref('')
const lastDate = ref('')
const slots = ref([])
const chosen = ref('')
const mobile = window.matchMedia('(max-width: 740px)')
const mode = ref(mobile.matches ? 'day' : 'week')
const singleDay = computed(() => mode.value === 'day')
const now = ref(new Date())
const records = ref([])
const busy = ref(true)
const ready = ref(false)
const buildings = computed(() => [...new Set(labs.value.map(l => l.building))])
const categories = computed(() => [...new Set(labs.value.map(l => l.category))].filter(Boolean))
const filtered = computed(() => labs.value.filter(l =>
  (!building.value || building.value === l.building) && (!state.value || state.value === l.status)
  && (!category.value || category.value === l.category) && (!minimum.value || l.capacity >= minimum.value)
  && [l.name,l.code,l.building,l.room,l.equipment].join(' ').toLowerCase().includes(search.value.trim().toLowerCase())))
const lab = computed(() => filtered.value.find(l => l.id === selectedId.value) || filtered.value[0])
const available = computed(() => ready.value && lab.value?.status==='OPEN')
function resetFilters() {
  search.value = building.value = category.value = state.value = ''
  minimum.value = undefined
  showFilters.value = false
}
function selectLab(l) {
  selectedId.value = l.id
  if (route.query.lab) router.replace('/labs')
}
function selectFromRoute() {
  if (route.query.lab) {
    resetFilters()
    selectedId.value = Number(route.query.lab)
  }
}
watch(() => route.query.lab, selectFromRoute, { immediate:true })
function symbol(l) {
  if (/智能|算法/.test(l.name)) return 'Cpu'
  if (/网络/.test(l.name)) return 'Connection'
  if (/程序|计算/.test(l.name)) return 'Monitor'
  if (/通信|电子|嵌入/.test(l.name)) return 'SetUp'
  return 'MagicStick'
}
function formatDay(date) {
  const pad = n => String(n).padStart(2,'0')
  return [date.getFullYear(),pad(date.getMonth()+1),pad(date.getDate())].join('-')
}
function offset(date,n) {
  const d = new Date(date+'T12:00:00')
  d.setDate(d.getDate()+n)
  return formatDay(d)
}
function weekday(date) {
  return '周'+'日一二三四五六'[new Date(date+'T12:00:00').getDay()]
}
function shortDate(date) {
  return date ? Number(date.slice(5,7))+'/'+Number(date.slice(8)) : ''
}
function disabledDate(d) {
  const date = formatDay(d)
  return date < today.value || date > lastDate.value
}
function moveTo(day) {
  chosen.value = day < today.value ? today.value : day > lastDate.value ? lastDate.value : day
}
const start = computed(() => {
  if (!chosen.value || singleDay.value) return chosen.value
  const dow = new Date(chosen.value+'T12:00:00').getDay()
  return offset(chosen.value,-((dow+6)%7))
})
const days = computed(() => !start.value ? [] : Array.from({length:singleDay.value ? 1 : 7},(_,i)=>offset(start.value,i)))
const canPrev = computed(() => start.value > today.value)
const canNext = computed(() => days.value.at(-1) < lastDate.value)
function shift(delta) {
  if (singleDay.value) moveTo(offset(chosen.value,Math.sign(delta)))
  else moveTo(offset(start.value,delta))
}
let touch
function swipe(e) {
  if (!touch || !singleDay.value) return
  const dx = e.changedTouches[0].clientX - touch.clientX
  const dy = e.changedTouches[0].clientY - touch.clientY
  if (Math.abs(dx)>55 && Math.abs(dx)>Math.abs(dy)*1.5) shift(-dx)
  touch=null
}
const calendar = computed(() => {
  const grid = new Map()
  if (!lab.value) return grid
  const room = lab.value
  for (const day of days.value) {
    for (const slot of slots.value) {
      const record = records.value.find(r => r.date===day && slot.start<r.endTime && slot.end>r.startTime)
      const past = day < today.value || new Date(day+'T'+slot.start) <= now.value
      let label
      if (past) label='已过'
      else if (day>lastDate.value) label='未开放'
      else if (room.status !== 'OPEN' || slot.start < room.openTime || slot.end > room.closeTime) label='未开放'
      else if (!ready.value) label='—'
      const allowed = !label
      const mine = record && record.userId === auth.user?.id
      const type = !allowed ? 'off' : !record ? 'free' : record.status==='PENDING' ? 'held' : 'taken'
      if (allowed) label = { free:'可预约', held:'待审批', taken:'已预约' }[type]
      grid.set(day+slot.start,{ label, type, allowed, record, mine })
    }
  }
  return grid
})
function cell(day,slot) {
  return calendar.value.get(day+slot.start)
}
function open(day,slot) {
  const value = cell(day,slot)
  if (!value?.allowed) return
  if (value.mine) {
    return router.push({ path:'/my-reservations', query:{id:value.record.id} })
  }
  chosen.value=day
  target.value={lab:lab.value, date:day, slot, waitlist:!!value.record, slots:slots.value, lastDate:lastDate.value, today:today.value}
}
function quickBook() {
  const upcoming = [...days.value.filter(day => day >= chosen.value), ...days.value.filter(day => day < chosen.value)]
  for (const day of upcoming) {
    const free = slots.value.find(slot=>cell(day,slot).type==='free')
    if (free) return open(day,free)
  }
  ElMessage.info('当前视图暂无空闲时段，可切换日期或选择已占用时段加入候补')
}
function success(record) {
  target.value=null
  refresh(true)
  const queued = record.status === 'WAITLISTED'
  const notice=ElNotification({
    type:'success', title:queued ? '已加入候补' : '预约已提交',
    message:(queued ? '当前排在第 '+record.queuePosition+' 位' : '等待管理员审批')+' · 查看我的预约',
    onClick() {
      router.push({path:'/my-reservations',query:{id:record.id}})
      notice.close()
    }
  })
}
let request = 0
async function loadWeek(silent = false) {
  const id = lab.value?.id
  const version = ++request
  if (!silent) {
    ready.value = false
    busy.value = true
    records.value = []
  }
  if (!id || !start.value) {
    busy.value = false
    return
  }
  try {
    const result = await api.labWeek(id,start.value,{silent})
    if (version !== request) return
    records.value = result
    ready.value = true
  } catch {
    if (version === request && !silent) ready.value = false
  } finally {
    if (version === request) busy.value = false
  }
}
watch([() => lab.value?.id,start], () => loadWeek())
let refreshVersion = 0
async function refresh(silent) {
  const fetchId = ++refreshVersion
  try {
    const [rooms,windowInfo] = await Promise.all([api.labs(null,{silent}),api.bookingWindow({silent})])
    if (fetchId !== refreshVersion) return
    const prevId = lab.value?.id
    const prevStart = start.value
    labs.value = rooms
    today.value = windowInfo.today
    lastDate.value = windowInfo.lastDate
    slots.value = windowInfo.slots
    // 手机首次进入日视图时，定位到最近仍有开放时段的日期。
    const ended = slots.value.every(s => new Date(today.value+'T'+s.start) <= new Date()
      || s.start < lab.value?.openTime || s.end > lab.value?.closeTime)
    const initial = singleDay.value && ended ? offset(today.value,1) : today.value
    moveTo(chosen.value || initial)
    // 实验室或周起点变化时，watch 会重取时刻表。
    if (prevId === lab.value?.id && prevStart === start.value) await loadWeek(silent)
  } catch {
    if (!labs.value.length) busy.value=false
  }
}
let poll
function visibility() {
  now.value = new Date()
  if (!document.hidden) refresh(true)
}
onMounted(() => {
  refresh(false)
  mobile.addEventListener('change', switchLayout)
  poll = setInterval(() => {
    visibility()
  },30000)
  document.addEventListener('visibilitychange',visibility)
})
function switchLayout(event) {
  mode.value=event.matches ? 'day' : 'week'
}
onBeforeUnmount(() => {
  mobile.removeEventListener('change',switchLayout)
  ++refreshVersion
  ++request
  clearInterval(poll)
  document.removeEventListener('visibilitychange',visibility)
})
</script>

<style scoped>
.page-top {display:flex;align-items:center;gap:22px;flex-wrap:wrap;margin:0 0 22px}
.page-title {margin:0}
.calendar-tools {gap:3px}
.calendar-tools .el-button {margin-right:5px}
.calendar-tools .icon-btn {width:34px;height:34px;font-size:18px}
.calendar-tools :deep(.el-date-editor) {width:183px}
.calendar-tools :deep(.el-input__wrapper) {background:transparent;box-shadow:none!important;padding:0 5px}
.calendar-tools :deep(input) {font-size:16px;color:#30343a;font-weight:500;cursor:pointer}
.right-actions {margin-left:auto;gap:13px}
.right-actions :deep(.el-radio-button__inner){padding:8px 19px}
.right-actions :deep(.el-button){height:42px}
.book-layout {display:grid;grid-template-columns:clamp(222px,18vw,282px) minmax(0,1fr);gap:18px;align-items:start}
.picker {padding:15px 12px 12px}
.picker-head {justify-content:space-between;margin:0 2px 9px 7px}
.picker-head .icon-btn {height:34px;width:34px;font-size:18px}
.picker-head .selected {background:#e8f0fe;color:var(--blue)}
h2 {font-size:17px;font-weight:550;margin:0}
.picker :deep(.el-input__wrapper){background:#f3f6fa;border-radius:20px;box-shadow:none;padding-left:13px}
.filters {margin:12px 3px;display:grid;gap:9px}
.filters .el-input-number {width:100%}
.lab-choices {display:flex;flex-direction:column;gap:5px;margin-top:14px;max-height:calc(100dvh - 285px);overflow:auto;scrollbar-width:thin}
.lab-choice {display:flex;align-items:center;gap:11px;min-width:0;padding:12px 10px;border-radius:15px;text-align:left;transition:background .15s}
.lab-choice:hover {background:#f1f4f9}
.lab-choice.active {background:#e8f0fe;color:#0842a0}
.lab-copy {display:grid;min-width:0;gap:4px}
.lab-copy strong {font-size:14px;font-weight:550;line-height:1.5;overflow-wrap:anywhere}
.lab-copy small {font-size:12px;color:#657180}
.lab-choice>.el-icon {margin-left:auto;color:#747d89}
.lab-choice>.check {color:var(--blue);font-size:18px}
.lab-symbol {display:grid;place-items:center;border-radius:13px;width:38px;height:38px;font-size:20px;flex:none}
.tone-0 {background:#d7e7ff;color:#1967d2}
.tone-1 {background:#d7f2e3;color:#137c4b}
.tone-2 {background:#eee5ff;color:#7742c6}
.tone-3 {background:#ffeac5;color:#ac6100}
.tone-4 {background:#fee4e1;color:#b3352c}
.empty-lab {padding:20px 0;text-align:center;color:var(--muted)}
.planner {overflow:hidden;min-height:400px}
.lab-summary,.calendar-note {display:flex;align-items:center;justify-content:space-between;gap:14px;flex-wrap:wrap}
.lab-summary {padding:22px 24px 20px}
.lab-heading h2 {font-size:20px;line-height:1.4}
.lab-heading .soft-link {font-size:16px;color:#758093}
.metadata,.legend,.metadata span,.legend span {display:flex;align-items:center;gap:6px}
.metadata,.legend {font-size:13px;color:var(--muted);gap:17px;flex-wrap:wrap}
.metadata {margin-top:8px}
.metadata .el-icon {font-size:15px}
.legend span:before {content:'';border-radius:50%;height:9px;width:9px}
.legend .free:before{background:#34a853}
.legend .held:before{background:#f9ab00}
.legend .taken:before{background:#4285f4}
.calendar {display:grid;grid-template-columns:82px repeat(var(--cols),minmax(0,1fr));text-align:center;touch-action:pan-y}
.day-head,.time-head,.time-col,.time-cell {border-top:1px solid var(--line);display:flex;align-items:center;justify-content:center;min-width:0}
.time-head {gap:5px;font-size:13px;color:var(--muted)}
.time-head .el-icon {font-size:16px}
.day-head,.time-cell {border-left:1px solid var(--line)}
.day-head {padding:11px 0 8px}
.day-head button {display:grid;justify-items:center;gap:4px;color:var(--muted);font-size:12px;line-height:1.4}
.day-head strong {font-size:17px;color:#282d33;display:grid;place-items:center;min-width:46px;height:33px;border-radius:18px;font-weight:500;letter-spacing:-.25px}
.day-head button:hover strong {background:#e1ecff}
.day-head .today,.day-head button:hover .today {background:#1a73e8;color:white}
.highlight {background:#f5f9ff}
.time-col {flex-direction:column;gap:1px;color:#525864;line-height:1.4;font-size:13px}
.time-col b {font-weight:500;font-size:15px;color:#252c35;font-variant-numeric:tabular-nums}
.time-col span,.time-col small {font-size:12px;color:#727985}
.time-col span {margin-bottom:3px}
.time-cell {height:clamp(92px,calc((100dvh - 399px) / 5),138px);padding:5px;overflow:hidden}
.slot {display:flex;flex-direction:column;align-items:center;justify-content:center;gap:4px;line-height:1.45;width:100%;height:100%;border-radius:11px;font-size:13px;color:#196c3c;transition:background .17s,transform .15s}
.slot:focus-visible {outline-offset:0}
.slot:not(:disabled):active {transform:scale(.95)}
.slot.free .el-icon {font-size:17px;color:#47a26f}
.slot.free:hover,.slot.free:focus-visible {background:#dcf4e4}
.slot.held {background:#fef2d5;color:#865000}
.slot.taken {background:#e4eeff;color:#134e9f}
.slot.held:hover {background:#ffe6ad}
.slot.taken:hover {background:#d1e3ff}
.slot b {font-weight:550;width:100%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;padding-inline:6px}
.slot small {font-size:11px}
.slot.off {color:#8b9099;font-size:12px}
.time-cell:has(.off) {background:#f8f9fb}
.own-link {font-size:12px;font-weight:500;color:#0b57d0}
.queue-link {display:inline-flex;gap:2px;align-items:center;font-size:12px;color:#6646b5}
.slot.held:hover .queue-link,.slot.taken:hover .queue-link {text-decoration:underline}
.calendar-note {padding:15px 23px;color:#646d77;font-size:13px;border-top:1px solid var(--line)}
.info-strip {background:#fff3de;padding:10px 20px;color:#8a5200}
@media(max-width:1250px){
 .book-layout {grid-template-columns:218px minmax(0,1fr);gap:12px}
 .lab-choice {padding:10px 6px;gap:7px}
 .calendar {grid-template-columns:68px repeat(var(--cols),minmax(0,1fr))}
 .slot {font-size:12px}
 .lab-summary {padding:17px}
 .metadata,.legend {gap:10px;font-size:12px}
 .calendar-note {padding:13px 17px}
 .page-top {gap:12px}
}
@media(max-width:1140px) {
 .book-layout {grid-template-columns:minmax(0,1fr)}
 .lab-choices {flex-direction:row;margin-top:0;overflow:auto;scrollbar-width:none;grid-column:1/-1}
 .lab-choice {flex:none;min-width:170px;padding:9px 12px}
 .picker {display:grid;grid-template-columns:auto minmax(180px,1fr);gap:12px;padding:13px 16px}
 .picker-head{margin:0;gap:12px}
 .filters{grid-column:1/-1;display:flex;align-items:center;margin:0;flex-wrap:wrap}
 .filters>* {max-width:160px}
}
@media(max-width:740px){
 .booking {padding-top:5px}
 .page-top {display:grid;grid-template-columns:1fr auto;gap:9px;margin-bottom:12px}
 .right-actions {gap:6px}
 .right-actions :deep(.el-radio-button__inner){padding:6px 12px}
 .right-actions .icon-btn {display:none}
 .right-actions :deep(.el-button) {min-height:34px!important;height:35px;padding-inline:12px!important;font-size:13px}
 .calendar-tools {grid-column:1/-1;grid-row:2;justify-content:space-between}
 .calendar-tools :deep(.el-date-editor){order:-1;width:162px}
 .calendar-tools :deep(input){font-size:14px}
 .calendar-tools :deep(.el-button){order:-1;margin-left:auto;min-height:34px!important;padding:0 14px!important}
 .picker {padding:10px;gap:9px;grid-template-columns:auto minmax(0,1fr);border-radius:16px}
 .picker-head {gap:0}
 .picker-head h2 {font-size:14px}
 .filters>* {max-width:47%}
 .lab-choice {min-width:152px;padding:8px 9px}
 .lab-symbol {width:32px;height:32px;font-size:17px}
 .lab-copy {gap:2px}
 .lab-summary {padding:14px;gap:10px}
 .lab-heading h2{font-size:17px}
 .metadata {gap:9px;margin-top:5px}
 .calendar:not(.single) {overflow:auto;grid-template-columns:64px repeat(7,minmax(93px,1fr));touch-action:auto}
 .calendar:not(.single) .time-col,.calendar:not(.single) .time-head {position:sticky;left:0;background:white;z-index:1}
 .day-head {padding:6px}
 .day-head button{display:flex;align-items:center}
 .time-cell {height:80px}
 .single .slot {flex-direction:row;gap:10px;font-size:14px;background:#f0f8f3}
 .single .slot b {width:auto;max-width:44%}
 .single .slot.held{background:#fff2d3}
 .single .slot.taken{background:#e4eeff}
 .single .slot.off{background:transparent}
 .single .slot small {display:none}
 .calendar-note {padding:12px;font-size:12px}
}
@media(max-width:390px){.right-actions :deep(.el-button){display:none}}
</style>
