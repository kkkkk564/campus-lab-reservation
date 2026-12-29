<template>
  <div>
    <!-- 工具条：关键字 / 类别 / 开放状态三个筛选项 + 手动刷新。
         筛选全部在本地 computed(filtered) 里做，不走接口：/api/labs 一次就返回全量，
         实验室只有几间（种子数据 6 间），本地过滤比每次输入都打一次后端更快 -->
    <div class="page-card">
      <div class="toolbar">
        <el-input v-model="query.keyword" placeholder="搜索名称 / 编号 / 楼栋" clearable style="width: 220px" :prefix-icon="Search" />
        <el-select v-model="query.category" placeholder="类别" clearable style="width: 130px">
          <el-option v-for="c in categories" :key="c" :label="c" :value="c" />
        </el-select>
        <el-select v-model="query.status" placeholder="开放状态" clearable style="width: 130px">
          <el-option label="开放中" value="OPEN" />
          <el-option label="维护中" value="MAINTENANCE" />
          <el-option label="已关闭" value="CLOSED" />
        </el-select>
        <!-- 必须写成 loadLabs()：直接 @click="loadLabs" 会把 MouseEvent 当成 silent 实参，
             导致手动刷新既没有 loading 也不弹错误提示 -->
        <el-button :icon="Refresh" @click="loadLabs()">刷新</el-button>
        <div class="spacer"></div>
        <span class="hint">实时状态每 30 秒自动刷新</span>
      </div>

      <el-row v-loading="loading" :gutter="12">
        <!-- 卡片网格：filtered 为空时整块不渲染任何卡片，由下方 el-empty 兜底提示 -->
        <el-col v-for="lab in filtered" :key="lab.id" :xs="24" :sm="12" :md="8" :xl="6">
          <div class="lab-card">
            <div class="card-head">
              <span class="lab-code mono">{{ lab.code }}</span>
              <!-- currentStatus 是后端状态引擎算出的中文实时状态（使用中 / 即将开始 / 空闲 /
                   维护中 / 已关闭），不是 status 原始枚举；:type 由 currentTagType 映射成 EP 色 -->
              <el-tag size="small" :type="currentTagType(lab.currentStatus)">{{ lab.currentStatus }}</el-tag>
            </div>
            <div class="lab-name">{{ lab.name }}</div>
            <div class="lab-info">
              <el-icon><Location /></el-icon>
              {{ lab.building }} {{ lab.room }} · 容量 {{ lab.capacity }} 人
            </div>
            <div class="lab-info">
              <el-icon><Clock /></el-icon>
              开放 {{ lab.openTime }} - {{ lab.closeTime }}
            </div>
            <div class="lab-info">
              <el-icon><Cpu /></el-icon>
              设备 {{ lab.deviceCount }} 台
              <el-tag v-if="lab.faultyCount > 0" size="small" type="danger" style="margin-left: 6px">故障 {{ lab.faultyCount }}</el-tag>
            </div>
            <div class="card-foot">
              <!-- 左下两个只读入口：打开的抽屉 / 弹层里复用 LabTimetablePanel 与 LabWeekTable；
                   右下「预约」按 status 禁用：status 是配置状态（OPEN / CLOSED / MAINTENANCE），
                   维护中同样不能约；后端 create() 也会再拦一次，前端禁用只是提前告知 -->
              <div class="foot-left">
                <el-button text type="primary" @click="openDetail(lab)">详情 / 时刻表</el-button>
                <el-button text type="primary" @click="openWeek(lab)">周预约表</el-button>
              </div>
              <el-button type="primary" size="small" :disabled="lab.status !== 'OPEN'" @click="openBook(lab)">
                预约
              </el-button>
            </div>
          </div>
        </el-col>
      </el-row>
      <el-empty v-if="filtered.length === 0" description="没有符合条件的实验室" />
    </div>

    <!-- 详情抽屉：上半是 el-descriptions 静态字段，下半复用 LabTimetablePanel（当日时刻表）。
         destroy-on-close 让抽屉每次关闭都销毁内部组件，下次打开重新挂载、重新取数，
         不会停留在上次看的那间实验室的旧时刻表 -->
    <el-drawer append-to-body destroy-on-close v-model="detailVisible" :title="detailLab.name || '实验室详情'" size="46%">
      <template v-if="detailLab.id">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="编号">{{ detailLab.code }}</el-descriptions-item>
          <el-descriptions-item label="类别">{{ detailLab.category }}</el-descriptions-item>
          <el-descriptions-item label="位置">{{ detailLab.building }} {{ detailLab.room }}</el-descriptions-item>
          <el-descriptions-item label="容量">{{ detailLab.capacity }} 人</el-descriptions-item>
          <el-descriptions-item label="负责人">{{ detailLab.manager }}</el-descriptions-item>
          <el-descriptions-item label="联系电话">{{ detailLab.phone }}</el-descriptions-item>
          <el-descriptions-item label="开放时间" :span="2">{{ detailLab.openTime }} - {{ detailLab.closeTime }}</el-descriptions-item>
          <el-descriptions-item label="当前状态" :span="2">
            <el-tag :type="currentTagType(detailLab.currentStatus)">{{ detailLab.currentStatus }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="简介" :span="2">{{ detailLab.description || '暂无' }}</el-descriptions-item>
          <el-descriptions-item label="主要设备" :span="2">{{ detailLab.equipment || '暂无' }}</el-descriptions-item>
        </el-descriptions>

        <div class="drawer-section">
          <!-- 时刻表拆成公共组件：与管理员「实验室管理」页共用同一份实现与样式 -->
          <LabTimetablePanel :lab-id="detailLab.id" />
        </div>
      </template>
    </el-drawer>

    <!-- 预约弹窗：标题必填、用途选填、日期受 14 天窗口限制、时段只能选 5 个固定档、
         人数不得超过容量、导师同意书必填。日期与时段互相牵连：改日期会重拉一次占用情况 -->
    <el-dialog append-to-body v-model="bookVisible" title="预约实验室" width="480px">
      <div class="book-target">
        <b>{{ bookForm.labName }}</b>
        <span class="mono">（开放 {{ bookForm.openRange }}）</span>
      </div>
      <el-form :model="bookForm" label-width="96px">
        <el-form-item label="标题" required>
          <el-input v-model="bookForm.title" maxlength="50" placeholder="如：数据结构课程实验" />
        </el-form-item>
        <el-form-item label="用途">
          <el-input v-model="bookForm.purpose" type="textarea" :rows="2" maxlength="200" placeholder="补充说明（选填）" />
        </el-form-item>
        <el-form-item label="日期" required>
          <!-- value-format 让 v-model 直接是 'YYYY-MM-DD' 字符串，与后端 LocalDate 和
               todayStr()/maxBookDateText 的比较口径一致，不需要再做 Date 转换；
               :disabled-date 只负责「日期范围」，同一天里「哪个时段已过」是另一回事（见 slotPast） -->
          <el-date-picker v-model="bookForm.date" style="width: 100%" value-format="YYYY-MM-DD" :disabled-date="disableBookingDate" placeholder="选择日期" @change="loadSlotAvailability" />
          <div class="slot-tip">可预约今天起 {{ MAX_ADVANCE_DAYS }} 天内的日期（最晚 {{ maxBookDateText }}）</div>
        </el-form-item>
        <el-form-item label="预约时段" required>
          <!-- 为什么是「时段下拉」而不是两个时间选择器：后端只认 5 个固定时段，且是严格字符串匹配
               （ReservationSlots.find），自选 09:00-10:30 一定被拒。下拉把合法值收窄成 5 个，
               用户根本选不出会被拒的区间；置灰项再挡掉已过时间和已被占用的时段 -->
          <el-select v-model="bookForm.slot" placeholder="请选择固定时段" style="width: 100%">
            <el-option
              v-for="s in SLOTS"
              :key="s.value"
              :value="s.value"
              :label="slotLabel(s)"
              :disabled="slotDisabled(s)" />
          </el-select>
          <div class="slot-tip">仅可选择固定时段；已占用或已过时间的时段不可选</div>
        </el-form-item>
        <el-form-item label="使用人数" required>
          <!-- 上限直接绑实验室容量，后端还会按库里的 capacity 再校验一次（防并发改容量） -->
          <el-input-number v-model="bookForm.headcount" :min="1" :max="bookForm.capacity || 99" style="width: 100%" />
        </el-form-item>
        <el-form-item label="导师同意书" required>
          <!-- 注意这里是 auto-upload=false：选文件时只做「类型 + 大小」本地校验，不上传；
               真正的 POST /api/uploads 发生在点「提交预约」之后，这样校验失败时不会留下孤儿文件。
               accept 只是文件选择框的过滤提示，真正的类型判定在 onConsentChange / consentError -->
          <el-upload
            ref="consentRef"
            v-model:file-list="consentFiles"
            class="consent-upload"
            :auto-upload="false"
            :limit="1"
            accept=".jpg,.jpeg,.png,.gif,.bmp,.webp,.doc,.docx,.pdf"
            :on-change="onConsentChange"
            :on-exceed="onConsentExceed">
            <el-button :icon="UploadFilled" plain type="primary">选择文件</el-button>
            <template #tip>
              <div class="el-upload__tip">
                必填：导师签字同意的同意书，支持图片 / Word / PDF，单个文件不超过 10MB
              </div>
            </template>
          </el-upload>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="bookVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitBook">提交预约</el-button>
      </template>
    </el-dialog>

    <!-- 周预约表：弹层只是壳，7×5 的表格由 LabWeekTable 自己按 labId + 周一起始日取数 -->
    <el-dialog append-to-body destroy-on-close v-model="weekVisible" :title="`${weekLab.name || ''} · 周预约表`" width="980px" top="6vh">
      <LabWeekTable
        :lab-id="weekLab.id"
        :lab-code="weekLab.code"
        :building="weekLab.building"
        :room="weekLab.room"
        mode="student" />
    </el-dialog>
  </div>
</template>

<script setup>
/**
 * 实验室预约页（学生端，路由 meta.roles = ['STUDENT']；管理员走「实验室管理」与「预约审批」）。
 *
 * 数据来源：
 *   - GET /api/labs                      → 实验室卡片（含 deviceCount / faultyCount /
 *                                          todayReservations / currentStatus 四个派生字段）；
 *   - GET /api/labs/{id}/timetable?date  → 预约弹窗判断「某天哪些时段已被占用」；
 *   - GET /api/labs/{id}/week?start      → 周预约表（由 LabWeekTable 组件自己发）；
 *   - POST /api/uploads → POST /api/reservations → 提交预约的两步链路。
 *
 * 关键流程：
 *   1) 卡片点「预约」→ openBook 重置表单并立即 loadSlotAvailability（默认日期是今天）；
 *   2) 改日期 → @change 重新拉当天占用；改完若原选中时段已不可用，会清空选择；
 *   3) 提交 → 先校验本地表单与时段态 → 上传同意书拿 {key,name} → 带 key 建预约（PENDING）。
 *
 * 轮询：实验室实时状态每 30 秒静默刷新（loadLabs(true)），失败不弹提示；
 * 定时器在 onBeforeUnmount 清理。预约弹窗内的占用情况不轮询，只在打开/改日期时拉一次，
 * 提交瞬间的最终裁决由后端 checkConflict 负责。
 */
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, genFileId } from 'element-plus'
import { Clock, Cpu, Location, Refresh, Search, UploadFilled } from '@element-plus/icons-vue'
import api from '../api'
import LabTimetablePanel from '../components/LabTimetablePanel.vue'
import LabWeekTable from '../components/LabWeekTable.vue'
import { RESERVATION_SLOTS as SLOTS } from '../utils/slots'

// ---- 筛选条件与列表 ----
/* query 只影响 computed(filtered)，不参与请求参数；categories 从已加载数据里去重得来 */
const query = reactive({ keyword: '', category: '', status: '' })
const labs = ref([])
const loading = ref(false)
const categories = computed(() => [...new Set(labs.value.map((l) => l.category).filter(Boolean))])

// ---- 详情抽屉：只存被点开的那一个实验室对象（列表里已有全字段，不再单独请求详情） ----
const detailVisible = ref(false)
const detailLab = ref({})

// ---- 预约弹窗：bookForm 在 openBook 时整体重置，避免上一个实验室的残留值 ----
const bookVisible = ref(false)
const submitting = ref(false)
const bookForm = reactive({
  labId: null, labName: '', openRange: '', capacity: 0,
  title: '', purpose: '', date: '', slot: '', headcount: 1
})

/* 两个按「时段 value（如 08:15-09:50）」索引的占用表：
   busy 来自时刻表接口（PENDING / APPROVED 都算占用），past 是「今天且已过开始时间」 */
const slotBusy = ref({})
const slotPast = ref({})

/* 周预约表：表格本身由 LabWeekTable 组件负责，这里只保留弹层开关与目标实验室 */
const weekVisible = ref(false)
const weekLab = ref({})

/* 导师同意书：必填，图片 / Word / PDF，≤10MB。选中后仅保存在本地，
   点「提交预约」时先上传拿到 key，再随预约一起提交，避免校验失败时留下孤儿文件。 */
const consentRef = ref(null)
const consentFiles = ref([])
/* 白名单与 10MB 上限必须和后端 FileStorageService 保持一致：后端还会做 magic bytes 校验，
   前端这层只是为了「选完文件立刻告诉用户」，不是安全边界 */
const CONSENT_EXTS = ['jpg', 'jpeg', 'png', 'gif', 'bmp', 'webp', 'doc', 'docx', 'pdf']
const CONSENT_MAX = 10 * 1024 * 1024

// ---- 轮询句柄：普通变量即可，不需要参与响应式 ----
let pollTimer = null

/** 本地「今天」的 YYYY-MM-DD，与后端 LocalDate.now() 同口径（都用本机时区）。 */
function todayStr() {
  const d = new Date()
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

/* 与后端 app.reservation.max-advance-days 保持一致：今天起共 14 天（含今天） */
const MAX_ADVANCE_DAYS = 14

/**
 * 窗口最晚日期 = 今天 00:00 + (14 - 1) 天，即「含今天共 14 个日历日」。
 * 生成前先把时分秒归零：不归零的话 maxBookDate() 会带上当前时刻，
 * 与 disableBookingDate 里归零后的 date 比较时，当天边界会出现差几小时的误判。
 * 注意这里复用了 MAX_ADVANCE_DAYS - 1 的写法，与后端 ReservationWindow.latest() 完全一致。
 */
function maxBookDate() {
  const d = new Date()
  d.setHours(0, 0, 0, 0)
  d.setDate(d.getDate() + MAX_ADVANCE_DAYS - 1)
  return d
}

const maxBookDateText = computed(() => {
  const d = maxBookDate()
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
})

/** 早于今天或晚于窗口最晚日期的日期不可选 */
/* 判定细节（返回 true = 不可点）：
   - 早于今天 00:00 的日期 → 禁（不能补约过去）；
   - 晚于 maxBookDate() 的日期 → 禁（超出 14 天窗口，后端会拒）。
   今天本身是**可选**的：晚上 9 点打开弹窗仍然允许选今天，只是今天已过的时段
   会在时段下拉里被置灰（slotPast），两个限制分工不同，不要混为一谈。
   el-date-picker 逐格传入的 date 时分秒已归零，所以直接比时间戳即可。 */
function disableBookingDate(date) {
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  return date.getTime() < today.getTime() || date.getTime() > maxBookDate().getTime()
}

/** "HH:mm" → 当日分钟数，便于做时段重叠判断 */
function toMinutes(hm) {
  const [h, m] = String(hm || '').split(':')
  return Number(h) * 60 + Number(m)
}

/**
 * 时段是否置灰：已占用 或 已过时间，任一成立即禁用（没有「且」的场景）。
 * 判定顺序上 busy 与 past 是并列的两个独立标记，不存在谁覆盖谁；
 * 只有下拉文案才需要挑一个理由展示（见 slotLabel）。
 * 「不在实验室开放时间内」不在这里判断：前端只拿到 openTime/closeTime 文本，
 * 硬算容易和「时段是否固定」的规则打架，这一条留给后端 create() 校验并返回错误。
 * @param {{value:string,start:string,end:string}} slot
 */
function slotDisabled(slot) {
  return !!slotBusy.value[slot.value] || !!slotPast.value[slot.value]
}

/**
 * 时段下拉的文案后缀。
 * 两种原因同时成立时优先显示「已过时段」：已过是时间属性、再怎么等也不会恢复，
 * 而「已被占用」只是当下状态（可能被别人取消），先说更不可逆的那个更有信息量。
 * @param {{value:string,start:string,end:string}} slot
 */
function slotLabel(slot) {
  const base = `${slot.start} - ${slot.end}`
  if (slotPast.value[slot.value]) return `${base}（已过时段）`
  if (slotBusy.value[slot.value]) return `${base}（已被占用）`
  return base
}

/**
 * 按当前实验室 + 日期加载已占用时段：
 * 复用时刻表接口（只返回 PENDING / APPROVED），把冲突的固定时段置灰。
 * 提交时后端仍会做最终校验，这里只是减少无效提交。
 *
 * 执行顺序：① 选的是今天 → 按当前时刻标出已过时段（开始时间 <= 现在即算已过，
 * 与后端 `!start.isAfter(now)` 同一口径）；② 拉当日时刻表，用半开区间重叠
 * `start < r.end && r.start < end` 逐档标记已占用；③ 若已选时段变成不可用则清空，
 * 不让用户带着一个灰掉的选项去提交。
 * 接口失败只让占用表为空、不阻断预约流程：最终裁决在提交时由后端 checkConflict 做。
 * 副作用：写 slotBusy / slotPast，可能重置 bookForm.slot。
 */
async function loadSlotAvailability() {
  const busy = {}
  const past = {}
  if (bookForm.date) {
    if (bookForm.date === todayStr()) {
      const now = new Date()
      const nowMinutes = now.getHours() * 60 + now.getMinutes()
      for (const slot of SLOTS) {
        if (nowMinutes >= toMinutes(slot.start)) past[slot.value] = true
      }
    }
    try {
      const list = await api.labTimetable(bookForm.labId, bookForm.date)
      for (const slot of SLOTS) {
        const start = toMinutes(slot.start)
        const end = toMinutes(slot.end)
        const hit = (list || []).some((r) => start < toMinutes(r.endTime) && toMinutes(r.startTime) < end)
        if (hit) busy[slot.value] = true
      }
    } catch (e) {
      /* 时刻表加载失败不阻塞预约，提交时后端仍会校验冲突 */
    }
  }
  slotBusy.value = busy
  slotPast.value = past
  if (bookForm.slot && (busy[bookForm.slot] || past[bookForm.slot])) {
    bookForm.slot = ''
  }
}

/**
 * 卡片过滤：三个条件同时满足才保留（AND）。
 *   keyword —— 名称 / 编号 / 楼栋 / 房间任一包含即可，忽略大小写；
 *   category —— 全等匹配（下拉项就来自数据里出现过的类别）；
 *   status  —— 全等匹配原始枚举 OPEN / CLOSED / MAINTENANCE，不是 currentStatus。
 * 全部在本地算，不改 labs，因此清空筛选立刻恢复全量，无需重新请求。
 */
const filtered = computed(() => labs.value.filter((l) => {
  if (query.keyword) {
    const k = query.keyword.toLowerCase()
    if (![l.name, l.code, l.building, l.room].some((v) => (v || '').toLowerCase().includes(k))) return false
  }
  if (query.category && l.category !== query.category) return false
  if (query.status && l.status !== query.status) return false
  return true
}))

/**
 * 实时状态 → Element Plus 标签色。
 * 使用中 danger、空闲 success、即将开始 warning、维护中 / 已关闭 info —— 与
 * MonitorView 的 labStatusText 语义一致（那边是文字色，这边是 el-tag 的 type）；
 * 未知状态兜底 info，不会因为后端新增状态而报错。
 * @param {string} s 后端 currentStatus 中文文案
 */
function currentTagType(s) {
  return {
    使用中: 'danger',
    空闲: 'success',
    即将开始: 'warning',
    维护中: 'info',
    已关闭: 'info'
  }[s] || 'info'
}

/**
 * 拉取实验室列表。
 * @param {boolean} [silent] true = 轮询调用：不显示 loading、错误交给拦截器静默处理；
 *                           省略 = 手动刷新：显示 loading，失败由拦截器弹提示。
 * 注意 api.labs(params, opts) 的参数位置：这里第一个参数传 null（不带服务端筛选），
 * 第二个才是 axios 配置。副作用：覆盖 labs，并可能切换 loading。
 */
async function loadLabs(silent) {
  if (!silent) loading.value = true
  try {
    /* 轮询失败（silent=true）静默保留旧数据；手动点「刷新」时照常提示，
       便于第一时间发现后端异常。 */
    labs.value = await api.labs(null, silent ? { silent: true } : undefined)
  } catch (e) { /* 手动刷新由拦截器提示；轮询静默 */ } finally {
    if (!silent) loading.value = false
  }
}

/** 打开详情抽屉：直接复用列表里的对象，不再发 /labs/{id}；时刻表由子组件按 labId 自己取。 */
async function openDetail(lab) {
  detailLab.value = lab
  detailVisible.value = true
}

/* ================= 周预约表 ================= */

/** 打开周预约表弹层：只记目标实验室，7×5 表格的数据拉取在 LabWeekTable 内部。 */
function openWeek(lab) {
  weekLab.value = lab
  weekVisible.value = true
}

/**
 * 打开预约弹窗并初始化表单。
 * 四个要点：
 *   1) 用 Object.assign 一次性覆盖所有字段，避免上一次的标题 / 日期残留；
 *   2) 默认日期就是今天（不是空），这样用户一打开就能看到「今天哪些时段已过」；
 *   3) 清空上次选中的文件（consentFiles），防止把别人的同意书带到这条预约上；
 *   4) 立即调一次 loadSlotAvailability —— 不依赖用户改日期才触发，否则今天已过/已占用
 *      的时段会被当成可选。
 * 副作用：写 bookForm / consentFiles，可能立即发一次时刻表请求。
 */
function openBook(lab) {
  Object.assign(bookForm, {
    labId: lab.id,
    labName: `${lab.name}（${lab.building} ${lab.room}）`,
    openRange: `${lab.openTime} - ${lab.closeTime}`,
    capacity: lab.capacity,
    title: '', purpose: '', date: todayStr(), slot: '', headcount: 1
  })
  consentFiles.value = []
  bookVisible.value = true
  loadSlotAvailability()
}

/**
 * 同意书校验链的第一环：类型 → 大小。返回空串表示通过，非空即为要展示的错误文案。
 * 只看扩展名与字节数，不看 MIME —— 浏览器给的 MIME 不可靠，真正的「内容与扩展名是否相符」
 * 由后端读文件头（magic bytes）判定，前端的校验只是提前反馈。
 * @param {File} raw el-upload 的原始 File 对象（uploadFile.raw）
 * @returns {string} 错误提示；'' 表示合法
 */
function consentError(raw) {
  if (!raw) return '请选择导师同意书'
  const ext = (raw.name.split('.').pop() || '').toLowerCase()
  if (!CONSENT_EXTS.includes(ext)) return '仅支持图片、Word、PDF 格式的同意书'
  if (raw.size > CONSENT_MAX) return '同意书大小不能超过 10MB'
  return ''
}

/* 选中文件：类型/大小不合规时直接清空，避免把无效文件带到提交阶段 */
/* 为什么是清空而不只是提示：el-upload 已经把文件塞进 file-list 了，只提示的话
   consentFiles 里仍然是那个非法文件，提交前的「已选文件」校验会被它骗过。
   副作用：可能调用 clearFiles() 重置上传组件内部列表。 */
function onConsentChange(uploadFile) {
  const err = consentError(uploadFile.raw)
  if (err) {
    ElMessage.warning(err)
    consentRef.value?.clearFiles()
  }
}

/* 已选 1 个后再选：替换旧文件，而不是弹「只能上传 1 个」 */
/* 实现细节：先自校验新文件（不合法就直接 return，旧文件保持不动），
   再 clearFiles() 清空、换一个新 uid 后 handleStart 重新入队 ——
   不换 uid 的话 Element Plus 会当成同一个文件而静默忽略。
   handleStart 会重新走一遍 on-change，等于二次校验，已通过的文件不会被误清。 */
function onConsentExceed(files) {
  const file = files[0]
  const err = consentError(file)
  if (err) {
    ElMessage.warning(err)
    return
  }
  consentRef.value.clearFiles()
  file.uid = genFileId()
  consentRef.value.handleStart(file)
}

/**
 * 提交预约：本地校验 → 上传同意书 → 创建预约。
 *
 * 校验顺序（与后端 create() 的前置检查一一对应，越早失败越省一次网络往返）：
 *   标题非空 → 日期非空 → 时段非空 → 时段仍在 SLOTS 里 → 时段未被占用/未过 → 同意书已选。
 * 为什么本地已校验还要后端再校验：前端只挡住「正常操作」，绕过页面直接调接口时
 * 只有服务端校验有效（冲突、窗口、容量、附件归属都在后端最终裁决）。
 * 两步链路：POST /api/uploads（multipart，字段名 file）拿 {key,name,size}，
 *   再 POST /api/reservations 带 attachmentKey / attachmentName；缺 key 会被拒。
 * 上传成功但建单失败会留下孤儿文件，由后端 UploadCleanupService 定时清理（未被引用 + 超 24h）。
 * 成功后：关弹窗 + loadLabs()。重拉是因为卡片上的 todayReservations / currentStatus
 *   会因这条新预约变化，不刷新就会出现「刚提交成功、卡片还显示空闲」的错觉；
 *   抽屉里的时刻表不在这里刷新 —— 抽屉是 destroy-on-close，下次打开会重新挂载取数。
 * 副作用：submitting 开关、关闭弹窗、重取列表；失败由拦截器统一提示，catch 不再重复弹。
 */
async function submitBook() {
  if (!bookForm.title.trim()) return ElMessage.warning('请填写预约标题')
  if (!bookForm.date) return ElMessage.warning('请选择日期')
  if (!bookForm.slot) return ElMessage.warning('请选择预约时段')
  const slot = SLOTS.find((s) => s.value === bookForm.slot)
  if (!slot) return ElMessage.warning('预约时段无效，请重新选择')
  if (slotDisabled(slot)) return ElMessage.warning('该时段已被占用或已过时间，请选择其他时段')
  if (!consentFiles.value.length || !consentFiles.value[0].raw) {
    return ElMessage.warning('请上传导师同意书')
  }
  submitting.value = true
  try {
    /* 第一步：上传文件。返回 { key, name, size }，key 形如 u<userId>_<hex>.ext，
       带用户前缀；后端建单时会校验归属，拿到别人的 key 也挂不到自己名下 */
    const upload = await api.uploadAttachment(consentFiles.value[0].raw)
    /* 第二步：建预约。startTime / endTime 直接取 SLOTS 的字面量，与后端
       ReservationSlots 做严格字符串匹配；status 由后端固定写成 PENDING */
    await api.createReservation({
      labId: bookForm.labId,
      title: bookForm.title.trim(),
      purpose: bookForm.purpose.trim(),
      date: bookForm.date,
      startTime: slot.start,
      endTime: slot.end,
      headcount: bookForm.headcount,
      attachmentKey: upload.key,
      attachmentName: upload.name
    })
    ElMessage.success('预约已提交，等待管理员审批')
    bookVisible.value = false
    /* 刷新列表：新单是 PENDING 但也占用时段，卡片上的今日单数与实时状态应立刻反映出来 */
    loadLabs()
  } catch (e) { /* 拦截器已提示 */ } finally {
    submitting.value = false
  }
}

/**
 * 挂载：先手动拉一次（带 loading），再起 30 秒静默轮询刷新实时状态。
 * 轮询只刷列表，不刷已打开的弹窗/抽屉：弹窗里的占用情况由用户操作触发，
 * 抽屉里的时刻表由组件自己在挂载时取数。
 * 副作用：注册 setInterval，句柄存 pollTimer，卸载时必须清掉。
 */
onMounted(() => {
  loadLabs()
  pollTimer = setInterval(() => loadLabs(true), 30000)
})

/** 卸载：清掉轮询定时器，否则离开页面后仍会每 30 秒打一次 /api/labs。 */
onBeforeUnmount(() => {
  if (pollTimer) clearInterval(pollTimer)
})
</script>

<style scoped>
/* 表单小字提示：el-form-item 的内容区是 flex，必须给 width:100% 才会独占一行换行显示 */
.slot-tip {
  width: 100%;
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.5;
  color: #909399;
}

/* 卡片外观：描边 + 白底；hover 只加深描边和阴影、不做位移，
   一整屏卡片同时 hover 抬升会显得页面在抖 */
.lab-card {
  border: 1px solid #ebeef5;
  border-radius: 10px;
  padding: 16px;
  margin-bottom: 12px;
  background: #fff;
  position: relative;
  overflow: hidden;
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}

.lab-card:hover {
  border-color: #d2d5df;
  box-shadow: 0 2px 8px rgba(28, 36, 48, 0.08);
}

.card-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 6px;
}

.lab-code {
  font-size: 12px;
  color: #909399;
}

.lab-name {
  font-size: 16px;
  font-weight: 600;
  color: #303133;
  margin-bottom: 8px;
}

.lab-info {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: #606266;
  margin: 5px 0;
}

.lab-info .el-icon {
  color: #909399;
}

/* 卡片底部操作条：左右分置，上边框用虚线把「信息」与「操作」两类内容分开 */
.card-foot {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px dashed #ebeef5;
}

.hint {
  font-size: 12px;
  color: #909399;
}

.drawer-section {
  margin-top: 18px;
}

.book-target {
  margin-bottom: 16px;
  color: #606266;
  font-size: 14px;
}

.foot-left {
  display: flex;
  align-items: center;
  gap: 2px;
  flex-wrap: wrap;
}

</style>
