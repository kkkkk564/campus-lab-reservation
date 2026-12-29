<template>
  <div class="page-card">
    <!-- 顶部：本地关键词搜索 + 新增；搜索只过滤已取回的数据，不会发请求 -->
    <div class="toolbar">
      <el-input v-model="keyword" placeholder="搜索实验室" clearable style="width: 200px" :prefix-icon="Search" />
      <div class="spacer"></div>
      <el-button type="primary" :icon="Plus" @click="openEdit(null)">新增实验室</el-button>
    </div>

    <!-- 台账表格：数据源是本地过滤后的 filtered，不是接口分页结果 -->
    <el-table v-loading="loading" :data="filtered" border stripe>
      <el-table-column prop="code" label="编号" width="100">
        <template #default="{ row }">
          <span class="mono">{{ row.code }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="name" label="名称" min-width="140" show-overflow-tooltip />
      <el-table-column label="位置" width="150" show-overflow-tooltip>
        <template #default="{ row }">{{ row.building }} {{ row.room }}</template>
      </el-table-column>
      <el-table-column prop="category" label="类别" width="90" />
      <el-table-column prop="capacity" label="容量" width="70" />
      <el-table-column label="开放时间" width="110">
        <template #default="{ row }">
          <span class="mono">{{ row.openTime }}-{{ row.closeTime }}</span>
        </template>
      </el-table-column>
      <!-- 开放状态：管理员配置的开关，只有 OPEN 的实验室才允许被预约（后端 create 会拒绝其余两种） -->
      <el-table-column label="开放状态" width="100">
        <template #default="{ row }">
          <el-tag :type="labTagType(row.status)">{{ labStatusText(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <!-- 实时状态：后端算好的中文串（使用中 / 即将开始 / 空闲 / 维护中 / 已关闭），只读展示 -->
      <el-table-column label="实时状态" width="95">
        <template #default="{ row }">
          <el-tag :type="currentTagType(row.currentStatus)" effect="plain">{{ row.currentStatus }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="deviceCount" label="设备" width="65" />
      <!-- 查看：只读入口，弹层里没有任何写操作（管理员不代学生预约） -->
      <el-table-column label="查看" width="150" align="center">
        <template #default="{ row }">
          <div class="op-cell">
            <el-button link type="primary" size="small" @click="openTimetable(row)">时刻表</el-button>
            <el-button link type="primary" size="small" @click="openWeek(row)">周表</el-button>
          </div>
        </template>
      </el-table-column>
      <!-- 操作列：状态用下拉而不是三个并排按钮 —— 三种状态互斥，下拉能顺带把「当前值」置灰，
           既表达了当前状态又省下横向空间；选中后统一走 onStatusCmd 确认再提交 -->
      <el-table-column label="操作" width="235" fixed="right">
        <template #default="{ row }">
          <div class="op-cell">
            <el-button size="small" plain type="primary" @click="openEdit(row)">编辑</el-button>
            <el-dropdown trigger="click" popper-class="status-pop" @command="(cmd) => onStatusCmd(cmd, row)">
              <el-button size="small" plain type="warning">
                状态<el-icon class="el-icon--right"><ArrowDown /></el-icon>
              </el-button>
              <!-- 当前状态对应的项置灰，避免发出「改成自己」的无效请求 -->
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="OPEN" :disabled="row.status === 'OPEN'">
                    <span class="st-dot" style="background: var(--el-color-success)"></span>开放
                  </el-dropdown-item>
                  <el-dropdown-item command="MAINTENANCE" :disabled="row.status === 'MAINTENANCE'">
                    <span class="st-dot" style="background: var(--el-color-warning)"></span>维护中
                  </el-dropdown-item>
                  <el-dropdown-item command="CLOSED" :disabled="row.status === 'CLOSED'">
                    <span class="st-dot" style="background: var(--el-color-info)"></span>关闭
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
            <el-button size="small" plain type="danger" @click="doDelete(row)">删除</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <!-- 新增 / 编辑弹窗：台账全字段都在这里改，提交走 update（含 status），与列表的状态下拉是两条路径 -->
    <el-dialog append-to-body v-model="editVisible" :title="editForm.id ? '编辑实验室' : '新增实验室'" width="540px">
      <el-form :model="editForm" label-width="90px">
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="编号" required>
              <el-input v-model="editForm.code" maxlength="30" placeholder="如 LAB-103" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="名称" required>
              <el-input v-model="editForm.name" maxlength="60" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="楼栋">
              <el-input v-model="editForm.building" maxlength="30" placeholder="实验楼A" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="房间号">
              <el-input v-model="editForm.room" maxlength="30" placeholder="A-103" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="类别">
              <el-input v-model="editForm.category" maxlength="20" placeholder="计算机 / 电子信息" />
            </el-form-item>
          </el-col>
          <!-- 容量：输入框只限制 1-500 的范围；能否调小取决于已有预约，由后端判定后提示 -->
          <el-col :span="12">
            <el-form-item label="容量(人)">
              <el-input-number v-model="editForm.capacity" :min="1" :max="500" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="负责人">
              <el-input v-model="editForm.manager" maxlength="30" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="联系电话">
              <el-input v-model="editForm.phone" maxlength="30" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="开放时间">
              <el-time-select v-model="editForm.openTime" start="00:00" end="23:30" step="00:30" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="关闭时间">
              <el-time-select v-model="editForm.closeTime" :start="editForm.openTime || '00:30'" end="23:59" step="00:30" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <!-- 弹窗里也能改开放状态，取值与列表下拉一致；区别只是这里随整条台账一起提交 -->
        <el-form-item label="开放状态">
          <el-radio-group v-model="editForm.status">
            <el-radio value="OPEN">开放</el-radio>
            <el-radio value="MAINTENANCE">维护中</el-radio>
            <el-radio value="CLOSED">关闭</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="简介">
          <el-input v-model="editForm.description" type="textarea" :rows="2" maxlength="500" />
        </el-form-item>
        <el-form-item label="主要设备">
          <el-input v-model="editForm.equipment" type="textarea" :rows="2" maxlength="500" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 管理员查看预约情况：与 student 端共用同一组组件，只读 -->
    <!-- 当日时刻表：destroy-on-close 保证每次打开都是新实例，不会残留上一次实验室的列表 -->
    <el-dialog
      append-to-body
      destroy-on-close
      v-model="timetableVisible"
      :title="`${scheduleLab.name || ''} · 当日时刻表`"
      width="620px">
      <LabTimetablePanel v-if="scheduleLab.id" :lab-id="scheduleLab.id" />
    </el-dialog>

    <!-- 周预约表：mode="admin" 只切换右下角提示语（管理员只读），取数与渲染与学生端完全一致 -->
    <el-dialog
      append-to-body
      destroy-on-close
      v-model="weekVisible"
      :title="`${scheduleLab.name || ''} · 周预约表`"
      width="980px"
      top="6vh">
      <LabWeekTable
        v-if="scheduleLab.id"
        :lab-id="scheduleLab.id"
        :lab-code="scheduleLab.code"
        :building="scheduleLab.building"
        :room="scheduleLab.room"
        mode="admin" />
    </el-dialog>
  </div>
</template>

<script setup>
/* 实验室管理页（仅 ADMIN，meta.roles = ['ADMIN']）：台账 CRUD + 开放状态切换 + 预约情况只读查看。
 *
 * 数据来源：GET /api/labs 一次取全量（LabService#list 在内存里过滤排序），本页不分页；
 *   搜索框是对已取回数据的本地 computed 过滤，敲字不会发请求。
 *   每行除台账字段外还带 deviceCount / faultyCount / todayReservations / currentStatus，
 *   都是后端批量聚合好的，前端只负责展示。
 *
 * 写操作与后端的对应关系：
 *   create  POST   /api/labs
 *   update  PUT    /api/labs/{id}        全字段覆盖，含容量与开放时段
 *   status  PUT    /api/labs/{id}/status 只改状态，status 走 query 参数
 *   delete  DELETE /api/labs/{id}        后端校验：有预约或有设备则拒绝
 *
 * 只读查看：时刻表 / 周表复用学生端的 LabTimetablePanel 与 LabWeekTable（mode="admin"），
 *   两个组件自己按 labId 取数，本页只负责选中目标实验室并打开弹层。
 */
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowDown, Plus, Search } from '@element-plus/icons-vue'
import api from '../api'
import LabTimetablePanel from '../components/LabTimetablePanel.vue'
import LabWeekTable from '../components/LabWeekTable.vue'

// ---- 列表与本地筛选 ----
/* 搜索关键词：只在已取回的全量 labs 上过滤，不触发请求 */
const keyword = ref('')
const labs = ref([])
const loading = ref(false)

// ---- 预约情况查看（只读） ----
/* 两个独立的只读弹窗（时刻表 / 周表）共用 scheduleLab 记录目标实验室，打开前先写这里 */
const scheduleLab = ref({})
const timetableVisible = ref(false)
const weekVisible = ref(false)

// ---- 编辑弹窗 ----
const editVisible = ref(false)
const submitting = ref(false)
/* 编辑表单默认值：新增时就是这一套（容量 40、08:00-22:00、OPEN），后端 fillDefault 与之同口径 */
const editForm = reactive({
  id: null, code: '', name: '', building: '', room: '', category: '', capacity: 40,
  manager: '', phone: '', openTime: '08:00', closeTime: '22:00', status: 'OPEN',
  description: '', equipment: ''
})

/* 本地过滤：命中名称 / 编号 / 楼栋 / 房间号任一即可，与后端 list 的 keyword 字段范围一致 */
const filtered = computed(() => labs.value.filter((l) =>
  !keyword.value || [l.name, l.code, l.building, l.room].some((v) => (v || '').includes(keyword.value))
))

/* 开放状态（台账里的配置项）→ 文案：只有 OPEN / CLOSED / MAINTENANCE 三个合法值 */
function labStatusText(s) {
  return { OPEN: '开放中', MAINTENANCE: '维护中', CLOSED: '已关闭' }[s] || s
}

/* 开放状态 → 标签色：开放绿、维护中橙、关闭灰（与状态下拉里的圆点颜色同义） */
function labTagType(s) {
  return { OPEN: 'success', MAINTENANCE: 'warning', CLOSED: 'info' }[s] || 'info'
}

/**
 * 实时状态 → 标签色。
 * currentStatus 是后端 LabService#currentStatus 算好的中文串（使用中 / 即将开始 / 空闲 /
 * 维护中 / 已关闭），前端只做配色，不重复计算：判断依赖当日预约与当前时刻，两边各算一次必然分叉。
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

/** 拉取全量实验室（含实时状态与设备计数）。副作用：写 labs 与 loading；失败由拦截器提示 */
async function loadLabs() {
  loading.value = true
  try {
    labs.value = await api.labs()
  } catch (e) { /* 拦截器已提示 */ } finally {
    loading.value = false
  }
}

/**
 * 打开新增 / 编辑弹窗。
 * 参数：row 有值为编辑（回填台账字段，空字段用默认值兜底），null 为新增（重置为默认值）。
 * 副作用：写 editForm 与 editVisible；纯本地操作，不发请求。
 */
function openEdit(row) {
  if (row) {
    Object.assign(editForm, {
      id: row.id, code: row.code, name: row.name, building: row.building || '',
      room: row.room || '', category: row.category || '', capacity: row.capacity || 40,
      manager: row.manager || '', phone: row.phone || '',
      openTime: row.openTime || '08:00', closeTime: row.closeTime || '22:00',
      status: row.status, description: row.description || '', equipment: row.equipment || ''
    })
  } else {
    Object.assign(editForm, {
      id: null, code: '', name: '', building: '', room: '', category: '', capacity: 40,
      manager: '', phone: '', openTime: '08:00', closeTime: '22:00', status: 'OPEN',
      description: '', equipment: ''
    })
  }
  editVisible.value = true
}

/**
 * 保存实验室：有 id → PUT /labs/{id}，无 id → POST /labs，payload 为 editForm 的浅拷贝。
 *
 * 前端只做三项便利校验：编号必填、名称必填、关闭时间必须晚于开放时间。
 * 容量下限（不能小于「今天及以后有效预约的最大人数」）不在前端预判：那条规则要查预约表，
 * 前端没有同口径数据，硬编只会两套判断打架；改小容量时由后端 LabService#update 抛
 * 「该实验室已有 N 人的预约，容量不能小于该值」，拦截器直接弹出这句原文。
 * 副作用：写 submitting；成功后关弹窗并 loadLabs()（列表与实时状态一起刷新）。
 */
async function submitEdit() {
  if (!editForm.code.trim()) return ElMessage.warning('请填写实验室编号')
  if (!editForm.name.trim()) return ElMessage.warning('请填写实验室名称')
  if (editForm.openTime >= editForm.closeTime) return ElMessage.warning('关闭时间必须晚于开放时间')
  submitting.value = true
  try {
    const payload = { ...editForm, code: editForm.code.trim(), name: editForm.name.trim() }
    if (editForm.id) {
      await api.updateLab(editForm.id, payload)
    } else {
      await api.createLab(payload)
    }
    ElMessage.success('保存成功')
    editVisible.value = false
    loadLabs()
  } catch (e) { /* 拦截器已提示 */ } finally {
    submitting.value = false
  }
}

/**
 * 打开只读「当日时刻表」：只记下目标实验室，取数交给 LabTimetablePanel
 * （组件内部按 labId + 日期调 GET /labs/{id}/timetable，只返回 PENDING / APPROVED）。
 */
function openTimetable(row) {
  scheduleLab.value = row
  timetableVisible.value = true
}

/**
 * 打开只读「周预约表」：mode="admin" 只影响组件右下角的提示语（管理员视图不可代预约），
 * 数据与渲染和学生端完全一致，取数走 GET /labs/{id}/week（start 为周一）。
 */
function openWeek(row) {
  scheduleLab.value = row
  weekVisible.value = true
}

/**
 * 状态下拉被选中后的处理：确认 → PUT /labs/{id}/status?status=cmd → 重新拉列表。
 *
 * @param {string} cmd OPEN / CLOSED / MAINTENANCE，直接来自 el-dropdown-item 的 command
 * @param {object} row 目标实验室，只用于确认文案与 id
 *
 * 用下拉而不是三个并排按钮：三种状态互斥，下拉能把「当前值」置灰一并表达出来，
 * 也省下操作列的横向空间。副作用：成功后 loadLabs()，该行的开放状态与实时状态同步变化。
 */
async function onStatusCmd(cmd, row) {
  try {
    await ElMessageBox.confirm(
      `确定将「${row.name}」设置为「${labStatusText(cmd)}」吗？`,
      '变更开放状态',
      { type: 'warning' }
    )
    await api.updateLabStatus(row.id, cmd)
    ElMessage.success('状态已更新')
    loadLabs()
  } catch (e) { /* 取消或错误 */ }
}

/**
 * 删除实验室。前端只弹一次确认，真正的引用检查在 LabService#delete：
 *   有预约记录 → 「该实验室存在 N 条预约记录，不允许删除」（含历史与未来）；
 *   有设备     → 「该实验室下存在设备，请先转移或删除设备」。
 * 这两类拒绝都由响应拦截器把后端原文弹出来，前端不重复判断，避免与后端两套口径。
 * 副作用：成功后 loadLabs()；本页无分页，不需要空页回退。
 */
async function doDelete(row) {
  try {
    await ElMessageBox.confirm(`确定删除实验室「${row.name}」吗？`, '删除实验室', { type: 'warning' })
    await api.deleteLab(row.id)
    ElMessage.success('已删除')
    loadLabs()
  } catch (e) { /* 取消或错误 */ }
}

onMounted(loadLabs)
</script>

<style scoped>
/* 操作列：主题按钮等距排列 */
.op-cell {
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 8px;
}

/* el-dropdown 自带外边距，抹掉后由父级 gap 统一控制按钮间距 */
.op-cell :deep(.el-dropdown) {
  margin: 0;
}
</style>

<style>
/* 状态切换弹层：teleport 到 body，需全局样式 */
.status-pop.el-popper {
  border-radius: 12px;
  border: 1px solid rgba(35, 44, 90, 0.08);
  box-shadow: 0 14px 40px rgba(23, 32, 74, 0.16);
  padding: 6px;
  min-width: 148px;
}

/* 去掉浮层箭头，纯卡片式圆角 */
.status-pop .el-popper__arrow {
  display: none;
}

.status-pop .el-dropdown-menu__item {
  border-radius: 6px;
  padding: 8px 12px;
  margin: 2px 3px;
  font-size: 13.5px;
  color: #45536b;
  display: flex;
  align-items: center;
  gap: 8px;
  transition: background 0.15s ease, color 0.15s ease;
}

.status-pop .el-dropdown-menu__item:not(.is-disabled):hover {
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
}

.status-pop .el-dropdown-menu__item.is-disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

/* 下拉项左侧的状态色点：与 el-tag 的语义色一致（开放绿 / 维护中橙 / 关闭灰） */
.status-pop .st-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  flex-shrink: 0;
}
</style>
