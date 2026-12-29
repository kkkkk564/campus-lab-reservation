<template>
  <div class="page-card">
    <!-- 状态筛选条：分为「全部 + 5 个状态」，其中 FINISHED 是派生值（APPROVED 且已过结束时间），
         库里没有这个状态；选中值直接作为 ?status= 交给后端过滤，前端不做二次筛选 -->
    <div class="toolbar">
      <el-radio-group v-model="status">
        <el-radio-button value="">全部</el-radio-button>
        <el-radio-button value="PENDING">待审批</el-radio-button>
        <el-radio-button value="APPROVED">已生效</el-radio-button>
        <el-radio-button value="FINISHED">已完成</el-radio-button>
        <el-radio-button value="REJECTED">已驳回</el-radio-button>
        <el-radio-button value="CANCELLED">已取消</el-radio-button>
      </el-radio-group>
      <div class="spacer"></div>
      <el-button :icon="Refresh" @click="loadList">刷新</el-button>
    </div>

    <!-- 预约列表：后端已按「日期倒序 + 开始时间倒序」排好并切页，这里只负责渲染 -->
    <el-table v-loading="loading" :data="list" border stripe>
      <el-table-column label="实验室" min-width="150">
        <template #default="{ row }">
          <div>{{ row.labName }}</div>
          <div class="sub mono">{{ row.room }}</div>
        </template>
      </el-table-column>
      <el-table-column prop="title" label="用途标题" min-width="140" show-overflow-tooltip />
      <el-table-column label="日期" width="110">
        <template #default="{ row }">
          <span class="mono">{{ row.date }}</span>
        </template>
      </el-table-column>
      <el-table-column label="时段" width="120">
        <template #default="{ row }">
          <span class="mono">{{ row.startTime }}-{{ row.endTime }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="headcount" label="人数" width="70" />
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <!-- 用 displayStatus 而不是 status：前者把「APPROVED 且已结束」派生成 FINISHED，
               与筛选、大屏饼图三处口径一致；status 是库里的原始枚举（只有 4 种） -->
          <el-tag :type="statusType(row.displayStatus)">{{ statusText(row.displayStatus) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="同意书" width="90">
        <template #default="{ row }">
          <!-- 老数据可能没有附件，这时不渲染按钮，避免点开一个必然 400 的请求 -->
          <el-button v-if="row.attachmentName" link type="primary" size="small" @click="viewAttachment(row)">查看</el-button>
          <span v-else class="sub">—</span>
        </template>
      </el-table-column>
      <el-table-column label="审批意见" min-width="150" show-overflow-tooltip>
        <template #default="{ row }">
          <span v-if="row.reviewComment">{{ row.reviewComment }}</span>
          <span v-else class="sub">—</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="90" fixed="right">
        <template #default="{ row }">
          <!-- 只有 cancellable 成立才出现「取消」；取消成功后该行状态变 CANCELLED，
               按钮自然消失，不需要额外维护一个「已取消」标记 -->
          <el-button
            v-if="cancellable(row)"
            type="danger"
            link
            size="small"
            @click="doCancel(row)">
            取消
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- 分页：固定 10 条/页（与后端 size 默认值一致），只保留总数 + 上下页，不做跳页 -->
    <div class="pager">
      <el-pagination
        v-model:current-page="page"
        :page-size="size"
        :total="total"
        background
        layout="total, prev, pager, next"
        @current-change="onPageChange" />
    </div>
  </div>
</template>

<script setup>
/**
 * 我的预约（学生端，路由 meta.roles = ['STUDENT']；管理员的视角在「预约审批」页）。
 *
 * 数据来源：
 *   - GET /api/reservations?scope=mine&status=&page=&size=  → PageResult
 *     { items, total, page, size, totalPages }；后端按「日期倒序 + 开始时间倒序」
 *     排好序后做内存分页，默认 size=10，本页 size 也初始化成 10；
 *   - PUT /api/reservations/{id}/cancel   → 取消自己的预约（成功后不可恢复）；
 *   - GET /api/reservations/{id}/attachment → 导师同意书 Blob，交给 utils/file 打开。
 *
 * 状态口径（三处必须一致：本页筛选、后端 ?status= 过滤、大屏状态分布饼图）：
 *   PENDING 待审批 / APPROVED 已生效 / FINISHED 已完成（派生：APPROVED 且结束时间已过）/
 *   REJECTED 已驳回 / CANCELLED 已取消。数据库里只有 4 种，FINISHED 是算出来的。
 *   因此筛选值可以是 FINISHED，但它不能直接拿去和原始 status 比 —— 判断业务动作时
 *   （比如 cancellable）一律用 row.status，只有展示与筛选用 displayStatus。
 *
 * 刷新策略：不轮询。挂载、切筛选、翻页、取消成功后各取一次，避免学生端页面空转请求。
 */
import { onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import api from '../api'
import { openAttachment } from '../utils/file'

// ---- 筛选与分页状态 ----
/* status 为空串 = 不筛选；page 从 1 起，size 固定 10（el-pagination 只绑 current-page） */
const status = ref('')
const list = ref([])
const loading = ref(false)
const total = ref(0)
const page = ref(1)
const size = ref(10)

/* 状态筛选改由后端完成：FINISHED / APPROVED 的派生口径与列表展示一致 */
/* 为什么切换筛选要先把 page 归 1：否则停在「第 3 页」时换成只剩 2 条的新状态，
   后端会返回空 items（PageResult 页码上界不回落），页面看起来像「没有数据」 */
watch(status, () => {
  page.value = 1
  loadList()
})

/** 状态枚举 → 中文文案；unknown 原样返回，方便排查后端新增状态。 */
function statusText(s) {
  return {
    PENDING: '待审批',
    APPROVED: '已生效',
    FINISHED: '已完成',
    REJECTED: '已驳回',
    CANCELLED: '已取消'
  }[s] || s
}

/**
 * 状态 → el-tag 的 type。
 * 已完成与已取消都用 info：前者是历史记录，后者已失效，都不该抢视觉注意力；
 * 待审批 warning、已生效 success、已驳回 danger 对应「需要关注 / 正常 / 失败」。
 */
function statusType(s) {
  return {
    PENDING: 'warning',
    APPROVED: 'success',
    FINISHED: 'info',
    REJECTED: 'danger',
    CANCELLED: 'info'
  }[s] || 'info'
}

/* 可取消条件必须与后端 ReservationService.cancel 的三条判据严格对齐，
   否则会出现「按钮可见、点了必被拒绝」的死按钮。后端拒绝规则：
     1) 状态不是 PENDING / APPROVED
     2) 预约日期早于今天
     3) 就是今天、且当前时刻已达开始时间（已开始或已结束）
   原实现只看 `displayStatus !== 'FINISHED'`，漏掉了两种情况：
     - 今天且已开始但尚未结束 → displayStatus 仍是 APPROVED，按钮仍显示
     - PENDING 但日期已过 → displayStatus 仍是 PENDING，按钮仍显示
   两种情形点击后只会拿到一句后端报错。 */
function cancellable(row) {
  if (row.status !== 'PENDING' && row.status !== 'APPROVED') return false
  const today = todayStr()
  if (row.date < today) return false
  if (row.date === today && nowMinutes() >= toMinutes(row.startTime)) return false
  return true
}

/** 本地今天的 YYYY-MM-DD，与后端 LocalDate.now() 同口径。 */
function todayStr() {
  const d = new Date()
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

/** "HH:mm" → 当日分钟数；无法解析时返回 NaN。 */
function toMinutes(hm) {
  const [h, m] = String(hm || '').split(':')
  const hh = Number(h)
  const mm = Number(m)
  if (!Number.isFinite(hh) || !Number.isFinite(mm)) return NaN
  return hh * 60 + mm
}

/** 当前时刻的当日分钟数。 */
function nowMinutes() {
  const d = new Date()
  return d.getHours() * 60 + d.getMinutes()
}

/**
 * 拉取当前页。
 * 参数：scope=mine 表示只看自己（学生即使传 all 也无效，后端按角色裁剪）；
 *       status 为空时传 undefined，axios 会省略该参数，后端 matchStatus 视为「不过滤」。
 * 响应是 PageResult 而非数组：items 进表格，total 喂分页器。
 * 副作用：覆盖 list / total，切换 loading；失败由拦截器提示，catch 不重复弹。
 */
async function loadList() {
  loading.value = true
  try {
    const res = await api.reservations({
      scope: 'mine',
      status: status.value || undefined,
      page: page.value,
      size: size.value
    })
    list.value = res.items
    total.value = res.total
  } catch (e) { /* 拦截器已提示 */ } finally {
    loading.value = false
  }
}

/** 分页器点击：显式写回页码再请求，避免 current-change 与 v-model 更新时序不一致 */
function onPageChange(p) {
  page.value = p
  loadList()
}

/**
 * 取消后的重取：如果当前页被取空（最后一页只剩 1 条、又被取消掉），页码回退一页再拉。
 * 后端 PageResult 的页码上界不回落 —— 请求第 3 页而总数只剩 2 页时返回空 items，
 * 所以这个「自己往回退」的动作必须由前端做。
 */
async function reload() {
  await loadList()
  if (!list.value.length && page.value > 1) {
    page.value -= 1
    await loadList()
  }
}

/**
 * 查看导师同意书：取 Blob 后交给 utils/file 的 openAttachment
 * （图片 / PDF 新标签预览，Word 等触发下载并保留原文件名）。
 * 注意这个接口是 responseType: 'blob' + silent，拦截器既不会拆信封也不会弹提示，
 * 所以错误文案要在这里兜底；401 直接 return —— 拦截器已经清登录态并整页跳登录，
 * 再弹一句「附件打开失败」只会让用户以为是文件问题。
 * @param {object} row 当前行，需要 id 与 attachmentName
 */
async function viewAttachment(row) {
  try {
    const blob = await api.reservationAttachment(row.id)
    openAttachment(blob, row.attachmentName)
  } catch (err) {
    if (err && err.response && err.response.status === 401) return
    ElMessage.error('附件打开失败，请稍后重试')
  }
}

/**
 * 取消预约：二次确认 → PUT /api/reservations/{id}/cancel → 重取列表。
 * 后端三条判据与 cancellable 严格对齐（状态 PENDING/APPROVED、日期不早于今天、
 * 今天则未到开始时间），所以按钮可见 = 后端应当接受，不会出现「点了必被拒」。
 * 成功后该行 status 变 CANCELLED，cancellable 返回 false，按钮自动消失，无需本地删行。
 * catch 同时接住「用户点了取消」和「接口报错」：前者不该提示，后者拦截器已弹过，
 * 因此统一静默。副作用：成功后触发一次（可能需要回退页码的）请求。
 */
async function doCancel(row) {
  try {
    await ElMessageBox.confirm(
      `确定取消「${row.title}」（${row.date} ${row.startTime}-${row.endTime}）吗？`,
      '取消预约',
      { type: 'warning' }
    )
    await api.cancelReservation(row.id)
    ElMessage.success('预约已取消')
    reload()
  } catch (e) { /* 取消或错误 */ }
}

/** 首屏取第 1 页；默认筛选是「全部」，没有轮询，后续只有切筛选 / 翻页 / 取消才会再请求。 */
onMounted(loadList)
</script>

<style scoped>
/* 分页条靠右；列表下方的次要信息（房间号、无附件占位）统一用 .sub 弱化 */
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}

.sub {
  font-size: 12px;
  color: #909399;
}
</style>
