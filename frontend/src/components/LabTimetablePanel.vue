<template>
  <!-- 标题行右侧直接放日期选择器：查询维度只有「哪一天」，不另开工具条 -->
  <div class="timetable-panel">
    <div class="panel-title">
      当日时刻表
      <!-- value-format 让 v-model 直接是 'YYYY-MM-DD' 字符串，与后端 @RequestParam LocalDate 对得上，
           省掉一次 Date → 字符串的转换；:disabled-date 只禁过去的日子（本表是只读查询，未来不限） -->
      <el-date-picker
        v-model="date"
        size="small"
        style="width: 140px"
        value-format="YYYY-MM-DD"
        :disabled-date="disablePast"
        @change="load" />
    </div>
    <!-- 表格直接渲染接口原样返回的预约列表：一行 = 一条占用，没有预约的时段不会出现在表里，
         所以「空表」等于「当天全天可用」 -->
    <el-table v-loading="loading" :data="list" size="small" border class="timetable-table">
      <!-- 时段列不加 prop，直接拼 row.startTime/endTime：后端存的就是固定时段之一（见 utils/slots.js），
           不需要前端再换算成第几节 -->
      <el-table-column label="时段" width="130">
        <template #default="{ row }">
          <span class="mono">{{ row.startTime }} - {{ row.endTime }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="title" label="用途" min-width="140" show-overflow-tooltip />
      <!-- 状态只有两种可能：后端 /labs/{id}/timetable 只返回 PENDING 与 APPROVED，
           所以用「是不是 APPROVED」二分即可，不必再写 status 映射表 -->
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag size="small" :type="row.status === 'APPROVED' ? 'success' : 'warning'">
            {{ row.status === 'APPROVED' ? '已批准' : '待审批' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="headcount" label="人数" width="70" />
    </el-table>
  </div>
</template>

<script setup>
/* 实验室「当日时刻表」：自己按 labId + 日期取 /labs/{id}/timetable。
   学生页（详情抽屉）与管理员页（实验室管理）共用同一个组件，保证口径与样式一致。
   细节：
   - 初始化时按 labId 首次加载；父组件切换实验室（labId 变化）时重置为今天并重新取数。
   - 父级弹层建议加 destroy-on-close：每次打开都是新实例，数据不会停留在上次的旧结果。 */

/* props 契约：只有一个 labId（Number | String，两种都收是因为路由参数与接口返回混用）。
   没有 emits —— 组件自己负责取数和展示，父级只决定「看哪间实验室」。
   取数依赖 props.labId + 内部 date，父级切实验室时日期会被重置回今天（见文件末尾的 watch）。 */
import { ref, watch } from 'vue'
import api from '../api'

const props = defineProps({
  labId: { type: [Number, String], default: null }
})

// ---- 局部状态 ----
/* date 用字符串而不是 Date：与 el-date-picker 的 value-format 一致，可直接进查询参数 */
const date = ref(todayStr())
/* list 是接口原样返回的预约数组（每项含 startTime/endTime/title/status/headcount） */
const list = ref([])
const loading = ref(false)

/** 返回本地时区的今天，格式 YYYY-MM-DD（不能用 toISOString，那是 UTC，东八区早八点前会差一天） */
function todayStr() {
  const d = new Date()
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

/** 时刻表只禁止选过去的日期（未来不限，只读查询） */
function disablePast(value) {
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  return value.getTime() < today.getTime()
}

/**
 * 拉取当前实验室 + 当前日期的一天占用情况。
 * 无参数：数据源就是 props.labId 与 date.value，两者任一为空时直接跳过（如弹层刚打开、labId 未就绪）。
 * 副作用：改 loading（驱动 v-loading）与 list；失败时清空列表而不是保留上一次的结果，
 *         避免把 A 实验室的数据当成 B 实验室的展示。
 */
async function load() {
  if (!props.labId || !date.value) return
  loading.value = true
  try {
    list.value = (await api.labTimetable(props.labId, date.value)) || []
  } catch (e) {
    /* 拦截器已提示，保留空表即可 */
    list.value = []
  } finally {
    loading.value = false
  }
}

/* 只监听 labId 一个依赖：immediate 让首次挂载就取一次数；
   labId 变了说明父级换了一间实验室，日期同时重置回今天，否则会停在上一间实验室选的日期上。 */
watch(
  () => props.labId,
  (id) => {
    if (!id) return
    date.value = todayStr()
    load()
  },
  { immediate: true }
)
</script>

<style scoped>
/* 标题行：flex 让日期选择器与标题同一水平线、间距由 gap 统一控制；
   不用 float/绝对定位，窄屏时会自然换行而不是叠在标题上 */
.panel-title {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
  font-size: 14px;
  font-weight: 600;
}

.timetable-table {
  width: 100%;
}
</style>
