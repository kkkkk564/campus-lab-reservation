<template>
  <div class="page-card">
    <!-- 顶部工具栏：左侧切换「待审批 / 全部记录」，spacer 把刷新按钮推到最右 -->
    <div class="toolbar">
      <el-radio-group v-model="status">
        <el-radio-button value="PENDING">待审批（{{ pendingCount }}）</el-radio-button>
        <el-radio-button value="">全部记录</el-radio-button>
      </el-radio-group>
      <div class="spacer"></div>
      <el-button :icon="Refresh" @click="loadList">刷新</el-button>
    </div>

    <!-- 当前视图的预约列表：切到「全部记录」时后端不再按 PENDING 过滤，行里的 status 始终是原始状态 -->
    <el-table v-loading="loading" :data="list" border stripe>
      <!-- 展开行：主表格放不下的长文本（用途说明 + 审批留痕）都收在这里 -->
      <el-table-column type="expand">
        <template #default="{ row }">
          <div class="expand-box">
            <p><b>用途说明：</b>{{ row.purpose || '未填写' }}</p>
            <p><b>审批意见：</b>{{ row.reviewComment || '—' }}</p>
            <p><b>审批人：</b>{{ row.reviewedBy || '—' }}</p>
          </div>
        </template>
      </el-table-column>
      <!-- 申请人：姓名在上、登录名在下，同名时靠登录名区分 -->
      <el-table-column label="申请人" width="150">
        <template #default="{ row }">
          <div>{{ row.name }}</div>
          <div class="sub mono">{{ row.username }}</div>
        </template>
      </el-table-column>
      <!-- 实验室：名称 + 房间号，房间号便于管理员对照现场 -->
      <el-table-column label="实验室" min-width="140">
        <template #default="{ row }">
          <div>{{ row.labName }}</div>
          <div class="sub mono">{{ row.room }}</div>
        </template>
      </el-table-column>
      <el-table-column prop="title" label="用途标题" min-width="130" show-overflow-tooltip />
      <!-- 日期与时段：预约只能落在后端预设的固定时段里，等宽字体保证列对齐 -->
      <el-table-column label="日期" width="105">
        <template #default="{ row }">
          <span class="mono">{{ row.date }}</span>
        </template>
      </el-table-column>
      <el-table-column label="时段" width="115">
        <template #default="{ row }">
          <span class="mono">{{ row.startTime }}-{{ row.endTime }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="headcount" label="人数" width="65" />
      <!-- 状态：用 displayStatus 而不是原始 status —— 过期的 APPROVED 在这里显示为「已完成」 -->
      <el-table-column label="状态" width="95">
        <template #default="{ row }">
          <el-tag :type="statusType(row.displayStatus)">{{ statusText(row.displayStatus) }}</el-tag>
        </template>
      </el-table-column>
      <!-- 同意书：附件名由后端回填，为空说明这条预约没传过；
           显示「未上传」而不是给一个点了必然 400 的按钮 -->
      <el-table-column label="同意书" width="95">
        <template #default="{ row }">
          <el-button v-if="row.attachmentName" link type="primary" size="small" @click="viewAttachment(row)">查看</el-button>
          <span v-else class="sub">未上传</span>
        </template>
      </el-table-column>
      <!-- 操作列只认原始 status：
           PENDING → 通过 / 驳回；
           APPROVED 且 notStarted → 重新驳回（撤销审批）；
           已开始、已结束（显示为已完成）、已驳回、已取消 → 整列留空，
           不放「点了必被后端拒绝」的死按钮 -->
      <el-table-column label="操作" width="150" fixed="right">
        <template #default="{ row }">
          <template v-if="row.status === 'PENDING'">
            <el-button type="success" size="small" @click="doReview(row, 'approve')">通过</el-button>
            <el-button type="danger" size="small" plain @click="doReview(row, 'reject')">驳回</el-button>
          </template>
          <!-- 已通过但还没开始使用：允许管理员撤销（重新驳回），驳回后时段立即释放 -->
          <el-button
            v-else-if="row.status === 'APPROVED' && notStarted(row)"
            type="danger"
            size="small"
            plain
            @click="doReview(row, 'reject')">
            重新驳回
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- 分页：每页固定 10 条，只换页码，不做跳页 -->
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
/* 预约审批页（仅 ADMIN 可进，路由 meta.roles = ['ADMIN']）。
 *
 * 职责：把学生提交的预约从 PENDING 推向终态，并允许管理员撤回过早放行的预约。
 *
 * 数据来源：GET /api/reservations?scope=all。scope=all 只有在管理员身份下才会被后端
 *   放开成全量（ReservationService#list：scope=all 且 role=ADMIN 走 findAll，否则一律
 *   按 userId 查自己的），所以本页看到的是全校预约而不是自己的。
 *
 * 两个视图共用同一个接口，只差 status 参数：
 *   - 「待审批」status=PENDING，取数据库中原始状态为 PENDING 的记录；
 *   - 「全部记录」不传 status，拿到所有历史（含已完成 / 已驳回 / 已取消）。
 *   其中「已完成」不是数据库状态，而是 APPROVED 且结束时间已过的派生值（displayStatus）。
 *
 * 审批流转（每条分支都能在 ReservationService#review 找到对应实现）：
 *   PENDING  --approve--> APPROVED   通过时后端在锁内做二次冲突检测，时段已被占则整单失败
 *   PENDING  --reject（原因必填）--> REJECTED
 *   APPROVED 且未开始 --reject--> REJECTED   重新驳回 = 撤销审批，时段立即释放
 *   APPROVED 且已开始/已结束 --reject--> 后端拒绝（「预约已开始或已结束，不能再驳回」）
 *   APPROVED --approve--> 后端报「无需重复通过」，所以界面对已通过的行不显示「通过」按钮。
 *
 * 前端只做显示与提示，权限和状态机的最终判定都在后端。
 */
import { onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import api from '../api'
import { openAttachment } from '../utils/file'

// ---- 列表与筛选 ----
/* 当前视图：'PENDING' = 待审批；'' = 全部记录（请求时 `status.value || undefined` 会把它变成不带 status） */
const status = ref('PENDING')
const list = ref([])
const loading = ref(false)
const total = ref(0)
const page = ref(1)
const size = ref(10)
/* 顶部「待审批（N）」角标：与当前视图无关，永远反映全库 PENDING 的总数 */
const pendingCount = ref(0)

/* 切换视图必须回到第 1 页：否则会带着「待审批第 3 页」的页码去查全部记录，可能直接空页 */
watch(status, () => {
  page.value = 1
  loadList()
})

/**
 * 状态 → 中文文案。入参是 displayStatus 而不是库里的原始 status ——
 * 后端已把过期的 APPROVED 改写成 FINISHED，所以这里不需要再比时间；
 */
function statusText(s) {
  return {
    PENDING: '待审批',
    APPROVED: '已生效',
    FINISHED: '已完成',
    REJECTED: '已驳回',
    CANCELLED: '已取消'
  }[s] || s
}

/* 状态 → el-tag 主题色：待审批橙、已生效绿、已完成灰、已驳回红、已取消灰 */
function statusType(s) {
  return {
    PENDING: 'warning',
    APPROVED: 'success',
    FINISHED: 'info',
    REJECTED: 'danger',
    CANCELLED: 'info'
  }[s] || 'info'
}

/** "HH:mm" → 当日分钟数；无法解析时返回 NaN（与后端 LocalTime.parse 同口径，宁可返回 false 也不误判） */
function toMinutes(hm) {
  const [h, m] = String(hm || '').split(':')
  const hh = Number(h)
  const mm = Number(m)
  if (!Number.isFinite(hh) || !Number.isFinite(mm)) return NaN
  return hh * 60 + mm
}

/**
 * 预约是否「还没开始」，与后端 ReservationService.notStarted 保持同一判断：
 * 未来日期 = 未开始；今天则当前时刻早于开始时间才算未开始；过去日期一律视为已开始。
 * 用于决定「重新驳回」按钮是否出现 —— 按钮可见但点必被拒是死按钮，所以两边必须同口径。
 */
function notStarted(row) {
  const now = new Date()
  const p = (n) => String(n).padStart(2, '0')
  const today = `${now.getFullYear()}-${p(now.getMonth() + 1)}-${p(now.getDate())}`
  if (row.date > today) return true
  if (row.date < today) return false
  const start = toMinutes(row.startTime)
  return Number.isFinite(start) && now.getHours() * 60 + now.getMinutes() < start
}

/**
 * 拉取当前视图的一页数据，同时刷新「待审批」角标。
 * 参数：无，条件全部来自 status / page / size。
 * 副作用：写 list、total、pendingCount 与 loading；失败时交给响应拦截器提示。
 *
 * 两个请求并发发出：
 *   - 主列表按当前视图取数（「全部记录」时 status 为 undefined，即不带该过滤条件）；
 *   - 角标固定查 PENDING 的 size=1 第一页，只关心返回的 total，不需要真实数据。
 * 因此切到「全部记录」时角标也不会变成 0。
 */
async function loadList() {
  loading.value = true
  try {
    const [res, pending] = await Promise.all([
      api.reservations({
        scope: 'all',
        status: status.value || undefined,
        page: page.value,
        size: size.value
      }),
      api.reservations({ scope: 'all', status: 'PENDING', page: 1, size: 1 })
    ])
    list.value = res.items
    total.value = res.total
    pendingCount.value = pending.total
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
 * 审批 / 驳回成功后的刷新：先重载当前页，若这一页被清空（例如刚好处理掉「待审批」的最后一条）
 * 且不在第 1 页，则回退一页再取，避免用户停在空白页。
 * 副作用：可能改动 page，并触发 1~2 次 loadList（后者顺带刷新角标）。
 */
async function reload() {
  await loadList()
  if (!list.value.length && page.value > 1) {
    page.value -= 1
    await loadList()
  }
}

/**
 * 查看导师同意书：GET /api/reservations/{id}/attachment，本人或管理员可读。
 * 响应是 Blob（拦截器不拆包），按扩展名分三种走法，实现见 utils/file.js#openAttachment：
 *   图片 / PDF → 新标签页预览；弹窗被浏览器拦截 → 退回下载；Word 等不能内联的类型 → 直接下载。
 * 401 已由响应拦截器清登录态并整页跳转，这里不再重复提示。
 * 副作用：新建临时 object URL（openAttachment 内延时回收），可能新开标签页或触发下载。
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
 * 审批入口：通过 / 驳回 / 重新驳回共用这一个函数，靠 action 区分。
 *
 * @param {object} row    列表行（需要 id、status、姓名、日期与时段用于文案）
 * @param {string} action 'approve' | 'reject'，字面量与后端 ReviewRequest.action 完全一致
 *
 * 用 prompt 而不是 confirm：驳回原因要随请求落库到 reviewComment，管理员必须留下依据，
 * 所以 inputValidator 只在驳回时强制非空；通过时审批意见选填。
 * 对 APPROVED 行发起 reject 就是「重新驳回」，标题与提示语单独区分，
 * 明确写出「驳回后该时段会立即释放」，避免管理员误以为是普通审批操作。
 * 副作用：调用 PUT /reservations/{id}/review 成功后 reload()，列表与角标一起刷新。
 */
async function doReview(row, action) {
  const isReject = action === 'reject'
  /* 对「已通过」的记录再次驳回 = 撤销审批，措辞与普通驳回区分开，避免管理员误以为是普通审批 */
  const reReject = isReject && row.status === 'APPROVED'
  const verb = isReject ? '驳回' : '通过'
  const title = reReject ? '重新驳回预约' : `${verb}预约`
  const message = reReject
    ? `确定重新驳回「${row.name}」已通过、但尚未开始的预约（${row.date} ${row.startTime}-${row.endTime}）吗？驳回后该时段会立即释放。`
    : `确定${verb}「${row.name}」的预约申请（${row.date} ${row.startTime}-${row.endTime}）吗？`
  /* 弹窗被取消时 prompt 会以 reject 结束，由下面的 catch 静默吞掉，不会误报成功 */
  try {
    const { value } = await ElMessageBox.prompt(message, title, {
      inputPlaceholder: isReject ? '请填写驳回原因' : '审批意见（选填）',
      inputValidator: (v) => (!isReject || (v && v.trim()) ? true : '驳回时必须填写原因'),
      type: isReject ? 'warning' : 'success'
    })
    await api.reviewReservation(row.id, { action, comment: (value || '').trim() })
    ElMessage.success(`已${verb}该预约`)
    reload()
  } catch (e) { /* 取消或错误 */ }
}

onMounted(loadList)
</script>

<style scoped>
/* 分页条：右对齐，与表格留出间距 */
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}

/* 次级文字：登录名、房间号等辅助信息统一灰阶小字 */
.sub {
  font-size: 12px;
  color: #909399;
}

/* 展开行：缩进与行距，让长文本与表格正文保持同一阅读层级 */
.expand-box {
  padding: 6px 20px;
  color: #606266;
  font-size: 13px;
}

.expand-box p {
  margin: 6px 0;
}
</style>
