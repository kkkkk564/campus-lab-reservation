<template>
  <div class="page-card">
    <!-- 筛选区：关键词（防抖 300ms）/ 所属实验室 / 设备状态；右侧两个按钮仅管理员可见 -->
    <div class="toolbar">
      <el-input v-model="query.keyword" placeholder="搜索设备 / 型号 / 实验室" clearable style="width: 220px" :prefix-icon="Search" />
      <el-select v-model="query.labId" placeholder="所属实验室" clearable filterable style="width: 180px">
        <el-option v-for="l in labs" :key="l.id" :label="l.name" :value="l.id" />
      </el-select>
      <el-select v-model="query.status" placeholder="设备状态" clearable style="width: 130px">
        <el-option label="正常" value="NORMAL" />
        <el-option label="故障" value="FAULTY" />
        <el-option label="维修中" value="REPAIRING" />
        <el-option label="已报废" value="SCRAPPED" />
      </el-select>
      <el-button :icon="Refresh" @click="loadDevices">刷新</el-button>
      <div class="spacer"></div>
      <el-button v-if="auth.isAdmin" :icon="WarningFilled" @click="openFaultList">故障设备</el-button>
      <el-button v-if="auth.isAdmin" type="primary" :icon="Plus" @click="openEdit(null)">新增设备</el-button>
    </div>

    <!-- 设备台账：操作列的按钮由「当前状态 + 是否管理员」共同决定，逐条见列内注释 -->
    <el-table v-loading="loading" :data="devices" border stripe>
      <el-table-column prop="name" label="设备名称" min-width="140" show-overflow-tooltip />
      <el-table-column prop="model" label="型号" min-width="120" show-overflow-tooltip />
      <el-table-column prop="labName" label="所属实验室" min-width="130" show-overflow-tooltip />
      <!-- 状态：4 态由 deviceTagType / deviceStatusText 映射，未知值兜底为灰 + 原样输出 -->
      <el-table-column label="状态" width="95">
        <template #default="{ row }">
          <el-tag :type="deviceTagType(row.status)">{{ deviceStatusText(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <!-- 购入日期与价格都是选填：空值与 0 都显示破折号，避免出现「¥0」这种误导性数字 -->
      <el-table-column prop="purchaseDate" label="购入" width="95">
        <template #default="{ row }">
          <span class="mono sub">{{ row.purchaseDate || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="价格" width="100" align="right">
        <template #default="{ row }">
          <span class="mono">{{ row.price ? '¥' + Number(row.price).toLocaleString() : '—' }}</span>
        </template>
      </el-table-column>
      <!-- 操作列：按钮按「状态 + 角色」组合出现
           报修     —— 仅 NORMAL 且所有登录用户可见（后端 report 只接受 NORMAL，其它态点了必 400）
           故障详情 —— faultDesc 非空即显示；恢复正常时后端会清空工单，所以它等价于「仍在故障流程中」
           标记修复 —— 仅管理员，且状态为 FAULTY / REPAIRING（SCRAPPED 不给入口）
           编辑/删除 —— 仅管理员，任何状态都有
           注意：没有独立的「报废」按钮，SCRAPPED 只能在编辑弹窗的状态下拉里设置 -->
      <el-table-column label="操作" width="265" fixed="right">
        <template #default="{ row }">
          <div class="op-cell">
            <el-button v-if="row.status === 'NORMAL'" size="small" plain type="warning" @click="openReport(row)">报修</el-button>
            <el-button v-if="row.faultDesc" size="small" plain type="info" @click="openFault(row)">故障详情</el-button>
            <template v-if="auth.isAdmin">
              <el-button
                v-if="row.status === 'FAULTY' || row.status === 'REPAIRING'"
                size="small" plain type="success"
                @click="doRepair(row)">标记修复</el-button>
              <el-button size="small" plain type="primary" @click="openEdit(row)">编辑</el-button>
              <el-button size="small" plain type="danger" @click="doDelete(row)">删除</el-button>
            </template>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <!-- 分页：每页固定 10 条，只换页码 -->
    <div class="pager">
      <el-pagination
        v-model:current-page="page"
        :page-size="size"
        :total="total"
        background
        layout="total, prev, pager, next"
        @current-change="onPageChange" />
    </div>

    <!-- 新增 / 编辑弹窗：status 下拉是唯一能手工置为「维修中 / 已报废」的入口 -->
    <el-dialog append-to-body v-model="editVisible" :title="editForm.id ? '编辑设备' : '新增设备'" width="460px">
      <el-form :model="editForm" label-width="90px">
        <el-form-item label="所属实验室" required>
          <el-select v-model="editForm.labId" filterable style="width: 100%">
            <el-option v-for="l in labs" :key="l.id" :label="l.name" :value="l.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="设备名称" required>
          <el-input v-model="editForm.name" maxlength="60" />
        </el-form-item>
        <el-form-item label="型号">
          <el-input v-model="editForm.model" maxlength="60" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="editForm.status" style="width: 100%">
            <el-option label="正常" value="NORMAL" />
            <el-option label="故障" value="FAULTY" />
            <el-option label="维修中" value="REPAIRING" />
            <el-option label="已报废" value="SCRAPPED" />
          </el-select>
        </el-form-item>
        <el-form-item label="购入日期">
          <el-input v-model="editForm.purchaseDate" placeholder="如 2024-03" />
        </el-form-item>
        <el-form-item label="价格(元)">
          <el-input-number v-model="editForm.price" :min="0" :step="100" style="width: 100%" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="editForm.remark" type="textarea" :rows="2" maxlength="200" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 报修弹窗：故障描述必填；提交成功后设备状态由后端改成 FAULTY 并记录当前登录人为报修人 -->
    <el-dialog append-to-body v-model="reportVisible" title="设备报修" width="440px">
      <div class="report-target">
        <b>{{ reportDevice.name }}</b>（{{ reportDevice.labName }}）
      </div>
      <el-input v-model="reportDesc" type="textarea" :rows="4" maxlength="300" placeholder="请描述故障现象，如：屏幕无显示，无法开机…" />
      <template #footer>
        <el-button @click="reportVisible = false">取消</el-button>
        <el-button type="warning" :loading="submitting" @click="submitReport">提交报修</el-button>
      </template>
    </el-dialog>

    <!-- 故障清单弹窗（仅管理员）：前端按 FAULTY + REPAIRING 过滤后的快照，底部可导出全量 PDF -->
    <el-dialog append-to-body v-model="faultListVisible" :title="`故障报修设备清单（${faultDevices.length}）`" width="980px" top="6vh">
      <div class="fault-toolbar">
        <span class="fault-summary">
          共 {{ faultDevices.length }} 台设备处于「故障 / 维修中」，点击下方按钮可下载完整报修记录
        </span>
      </div>
      <el-table
        v-loading="faultLoading"
        :data="faultDevices"
        border
        stripe
        max-height="58vh"
        empty-text="当前没有故障报修设备">
        <el-table-column type="index" label="#" width="48" align="center" />
        <el-table-column prop="name" label="设备名称" min-width="130" show-overflow-tooltip />
        <el-table-column prop="model" label="型号" min-width="110" show-overflow-tooltip />
        <el-table-column prop="labName" label="所属实验室" min-width="120" show-overflow-tooltip />
        <el-table-column label="状态" width="88">
          <template #default="{ row }">
            <el-tag size="small" :type="deviceTagType(row.status)">{{ deviceStatusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="报修人" width="90">
          <template #default="{ row }">{{ row.reportBy || '—' }}</template>
        </el-table-column>
        <el-table-column label="报修时间" width="140">
          <template #default="{ row }">
            <span class="mono sub">{{ formatTime(row.reportAt) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="故障描述" min-width="240">
          <template #default="{ row }">
            <span class="fault-text">{{ row.faultDesc || '—' }}</span>
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="faultListVisible = false">关闭</el-button>
        <el-button type="primary" :icon="Download" :loading="exporting" @click="exportFaultPdf">下载 PDF</el-button>
      </template>
    </el-dialog>

    <!-- 故障详情弹窗：只读展示工单；管理员可直接在底部标记修复（修复后关闭弹窗并刷新列表） -->
    <el-dialog append-to-body v-model="faultVisible" title="故障详情" width="480px">
      <el-descriptions :column="1" border size="small">
        <el-descriptions-item label="设备名称">
          {{ faultDevice.name }}<span v-if="faultDevice.model" class="sub">（{{ faultDevice.model }}）</span>
        </el-descriptions-item>
        <el-descriptions-item label="所属实验室">{{ faultDevice.labName || '—' }}</el-descriptions-item>
        <el-descriptions-item label="当前状态">
          <el-tag size="small" :type="deviceTagType(faultDevice.status)">{{ deviceStatusText(faultDevice.status) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="故障描述">
          <div class="fault-text">{{ faultDevice.faultDesc || '—' }}</div>
        </el-descriptions-item>
        <el-descriptions-item label="报修人">{{ faultDevice.reportBy || '—' }}</el-descriptions-item>
        <el-descriptions-item label="报修时间">
          <span class="mono sub">{{ formatTime(faultDevice.reportAt) }}</span>
        </el-descriptions-item>
      </el-descriptions>
      <template #footer>
        <el-button
          v-if="auth.isAdmin && (faultDevice.status === 'FAULTY' || faultDevice.status === 'REPAIRING')"
          type="success"
          plain
          @click="faultVisible = false; doRepair(faultDevice)">
          标记修复
        </el-button>
        <el-button @click="faultVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { useRoute } from 'vue-router'
/* 设备台账页（路由 /devices 未限制角色，学生也能进）。
 *
 * 权限差异全部由 auth.isAdmin 控制显隐：
 *   - 学生：看列表、对 NORMAL 设备提交「报修」、查看已有故障详情；
 *   - 管理员：额外拥有新增 / 编辑 / 删除、标记修复、故障清单与 PDF 导出。
 *   但真正的边界在后端：DeviceService 的增删改与 repair 需管理员，report 任何登录用户可调。
 *
 * 数据来源：GET /api/devices（keyword / status / labId + 页码）；实验室下拉取 GET /api/labs。
 *
 * 报修流转（DeviceService 注释里的四态状态机）：
 *   NORMAL --report（写故障描述 / 报修人 / 报修时间）--> FAULTY
 *   FAULTY --repair（清空故障工单）--> NORMAL
 *   REPAIRING（维修中）没有独立接口，只能由管理员在编辑弹窗里手工置入，表示「已送修」；
 *   SCRAPPED（已报废）不进入维修流程：后端拒绝报修，但编辑仍可把它改回其它状态。
 *   另外 repair 不做前置状态校验，界面上只对 FAULTY / REPAIRING 显示入口。
 *
 * 故障口径 = FAULTY + REPAIRING，与后端 DeviceService#faults()（PDF 的数据源）保持一致。
 */
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Download, Plus, Refresh, Search, WarningFilled } from '@element-plus/icons-vue'
import api from '../api'
import { useAuthStore } from '../store/auth'

const auth = useAuthStore()
// ---- 列表与筛选 ----
/* 三个筛选条件：keyword 走 300ms 防抖，labId / status 是离散选择，立即触发查询 */
const route = useRoute()
const query = reactive({ keyword: '', labId: Number(route.query.lab) || null, status: '' })
watch(() => route.query.lab, id => {
  query.labId = Number(id) || null
})
/* 实验室下拉的数据源：新增 / 编辑设备时也复用这份列表，不再单独请求 */
const labs = ref([])
const devices = ref([])
const loading = ref(false)
const total = ref(0)
const page = ref(1)
const size = ref(10)
/* 关键词防抖定时器：连续输入时不断重置，只有停下来 300ms 才真正发请求 */
let searchTimer = null

// ---- 设备编辑弹窗 ----
const editVisible = ref(false)
// ---- 报修与故障详情（下面的 submitting 是编辑弹窗与报修弹窗共用的提交中标志） ----
const reportVisible = ref(false)
const faultVisible = ref(false)
const faultDevice = ref({})
const submitting = ref(false)
const reportDevice = ref({})
const reportDesc = ref('')

// ---- 故障清单与 PDF 导出（仅管理员） ----
/* 管理员「故障设备」清单：弹窗内展示 + 一键导出 PDF */
const faultListVisible = ref(false)
const faultDevices = ref([])
const faultLoading = ref(false)
const exporting = ref(false)

/* 故障报修设备 = 故障 + 维修中。后端 DeviceService.faults() 用同一口径生成 PDF，
   两处过滤条件保持一致，避免弹窗与 PDF 数量对不上。 */
function isFaultDevice(device) {
  return device.status === 'FAULTY' || device.status === 'REPAIRING'
}

/**
 * 打开管理员「故障设备」清单。
 *
 * 取数方式：GET /api/devices?page=1&size=100，再在前端按状态过滤，并不是专用接口。
 * 限制（后端 DeviceService#faults 的注释里也记了同一件事）：只覆盖前 100 台设备，
 *   设备总数超过 100 时弹窗条数可能少于 PDF（PDF 走全量 faults()），以 PDF 为准。
 * 排序：按 reportAt 升序，先报先修；没有报修时间的历史数据会被空串排到最前面，
 *   与后端 nullsLast（排最后）存在细微差异，属于已知不一致。
 *
 * 副作用：写 faultListVisible / faultDevices / faultLoading；失败时清空列表，避免显示上一次的残留。
 */
async function openFaultList() {
  faultListVisible.value = true
  faultLoading.value = true
  try {
    const res = await api.devices({ page: 1, size: 100 })
    faultDevices.value = res.items
      .filter(isFaultDevice)
      .sort((a, b) => String(a.reportAt || '').localeCompare(String(b.reportAt || '')))
  } catch (e) {
    faultDevices.value = []
  } finally {
    faultLoading.value = false
  }
}

/** 生成下载文件名：故障设备报修清单-YYYYMMDD-HHmm.pdf，用本地时间到分钟，便于区分不同批次 */
function pdfFileName() {
  const now = new Date()
  const pad = (n) => String(n).padStart(2, '0')
  return `故障设备报修清单-${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}.pdf`
}

/**
 * 导出故障清单 PDF：GET /api/devices/faults/pdf（仅管理员，后端生成 A4 横向）。
 *
 * 处理链路：responseType 为 blob 的静默请求 → 拿到 Blob 后建临时 object URL →
 *   造一个隐藏 <a download> 挂到 body 再 click（Firefox 对未挂载的链接不触发下载）→
 *   3 秒后 revokeObjectURL，下载是即时的，留这点余量是为了慢磁盘。
 * exporting 兼作按钮 loading 与重复点击保护。
 *
 * 失败分支必须单独解析：后端出错时返回的是「内容是 JSON 的 Blob」，响应拦截器
 *   对 Blob 不拆包，所以要读回文本再取 msg，否则只能提示一句「网络异常」。
 * 副作用：触发一次浏览器下载、写 exporting；不修改列表数据。
 */
async function exportFaultPdf() {
  if (exporting.value) return
  exporting.value = true
  try {
    const blob = await api.faultDevicesPdf()
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = pdfFileName()
    document.body.appendChild(link)
    link.click()
    link.remove()
    setTimeout(() => URL.revokeObjectURL(url), 3000)
    ElMessage.success('PDF 已开始下载')
  } catch (err) {
    if (err && err.response && err.response.status === 401) return
    /* 后端出错时返回的是 JSON（400/500），但本次响应类型是 blob，
       这里把它读回文本再取 msg，避免只提示一句「网络异常」。 */
    let msg = '导出失败，请稍后重试'
    const data = err && err.response && err.response.data
    if (data instanceof Blob) {
      try {
        const body = JSON.parse(await data.text())
        msg = body.msg || msg
      } catch (e) { /* 非 JSON 错误体，保留默认文案 */ }
    } else if (data && data.msg) {
      msg = data.msg
    }
    ElMessage.error(msg)
  } finally {
    exporting.value = false
  }
}

/** 后端把 LocalDateTime 序列化成 2024-05-01T09:30:00，这里截成 2024-05-01 09:30；空值显示破折号 */
function formatTime(t) {
  if (!t) return '—'
  return String(t).replace('T', ' ').slice(0, 16)
}

/**
 * 打开单台设备的故障详情。数据直接取自列表行（同一份 DeviceDTO），不再发请求；
 * 因此它是打开那一刻的快照，修复后需要重新打开才会看到已清空的工单。
 */
function openFault(row) {
  faultDevice.value = row
  faultVisible.value = true
}

/* 编辑表单：id 为空表示新增；status 是唯一能手工置成「维修中 / 已报废」的字段 */
const editForm = reactive({
  id: null, labId: null, name: '', model: '', status: 'NORMAL', purchaseDate: '', price: 0, remark: ''
})

/* 状态文案：四个取值与后端白名单 NORMAL / FAULTY / REPAIRING / SCRAPPED 严格一一对应 */
function deviceStatusText(s) {
  return { NORMAL: '正常', FAULTY: '故障', REPAIRING: '维修中', SCRAPPED: '已报废' }[s] || s
}

/* 状态 → el-tag 主题色：正常绿、故障红、维修中橙、已报废灰；未知值兜底灰 */
function deviceTagType(s) {
  return { NORMAL: 'success', FAULTY: 'danger', REPAIRING: 'warning', SCRAPPED: 'info' }[s] || 'info'
}

/** 拉取全部实验室，供筛选下拉与编辑弹窗的「所属实验室」共用；失败由拦截器提示，下拉留空 */
async function loadLabs() {
  try {
    labs.value = await api.labs()
  } catch (e) { /* 拦截器已提示 */ }
}

/**
 * 拉取当前筛选条件下的一页设备。
 * 空筛选条件统一转成 undefined，避免把空串当成「搜索空字符串」发给后端；
 * 过滤与排序都在后端内存里做（要跨表匹配实验室名），前端只负责翻页。
 * 副作用：写 devices、total 与 loading。
 */
async function loadDevices() {
  loading.value = true
  try {
    const res = await api.devices({
      keyword: query.keyword || undefined,
      status: query.status || undefined,
      labId: query.labId || undefined,
      page: page.value,
      size: size.value
    })
    devices.value = res.items
    total.value = res.total
  } catch (e) { /* 拦截器已提示 */ } finally {
    loading.value = false
  }
}

/** 分页器点击：显式写回页码再请求，避免 current-change 与 v-model 更新时序不一致 */
function onPageChange(p) {
  page.value = p
  loadDevices()
}

/**
 * 保存 / 报修 / 修复 / 删除后的刷新：先重载当前页，若这一页被清空（例如删掉的正是本页最后一条）
 * 且不在第 1 页，则回退一页再取，避免用户停在空白页。
 * 副作用：可能改动 page，并触发 1~2 次 loadDevices。
 */
async function reload() {
  await loadDevices()
  if (!devices.value.length && page.value > 1) {
    page.value -= 1
    await loadDevices()
  }
}

/* 关键词输入：300ms 防抖 + 回到第 1 页，避免每敲一个字符就查一次库 */
watch(
  () => query.keyword,
  () => {
    clearTimeout(searchTimer)
    searchTimer = setTimeout(() => {
      page.value = 1
      loadDevices()
    }, 300)
  }
)

/* 实验室 / 状态下拉是离散选择，不做防抖；筛选变化一定回到第 1 页 */
watch([() => query.labId, () => query.status], () => {
  page.value = 1
  loadDevices()
})

/**
 * 打开新增 / 编辑弹窗。
 * 参数：row 为要编辑的行（字段回填），传 null 表示新增。
 * 新增时把 labId 预选成下拉第一项（没有任何实验室时为 null，提交会被拦下），状态默认 NORMAL。
 * 副作用：写 editForm 与 editVisible；纯本地操作，不发请求。
 */
function openEdit(row) {
  if (row) {
    Object.assign(editForm, {
      id: row.id, labId: row.labId, name: row.name, model: row.model || '',
      status: row.status, purchaseDate: row.purchaseDate || '',
      price: row.price || 0, remark: row.remark || ''
    })
  } else {
    Object.assign(editForm, {
      id: null, labId: labs.value.length ? labs.value[0].id : null,
      name: '', model: '', status: 'NORMAL', purchaseDate: '', price: 0, remark: ''
    })
  }
  editVisible.value = true
}

/**
 * 保存设备：有 id → PUT /devices/{id}，无 id → POST /devices，payload 为手工挑出的字段
 * （不直接展开 editForm，避免把 id 之类的本地字段发给后端）。
 *
 * 前端只挡「所属实验室 / 设备名称」两项必填；长度上限与状态白名单由后端
 * DeviceService#validateFields / validateStatus 兜底，报错文案由拦截器统一弹出。
 * 注意 status 每次都会随表单提交：改回 NORMAL 时后端会顺手清空故障工单（clearFault），
 * 所以「编辑里把状态改回正常」与「标记修复」是等效的两条入口。
 * 副作用：写 submitting（按钮 loading）；成功后关弹窗并 reload()。
 */
async function submitEdit() {
  if (!editForm.labId) return ElMessage.warning('请选择所属实验室')
  if (!editForm.name.trim()) return ElMessage.warning('请填写设备名称')
  submitting.value = true
  try {
    const payload = {
      labId: editForm.labId,
      name: editForm.name.trim(),
      model: editForm.model.trim(),
      status: editForm.status,
      purchaseDate: editForm.purchaseDate.trim(),
      price: editForm.price,
      remark: editForm.remark.trim()
    }
    if (editForm.id) {
      await api.updateDevice(editForm.id, payload)
    } else {
      await api.createDevice(payload)
    }
    ElMessage.success('保存成功')
    editVisible.value = false
    reload()
  } catch (e) { /* 拦截器已提示 */ } finally {
    submitting.value = false
  }
}

/** 打开报修弹窗：记下目标设备并清空上一次的描述，避免把上一台设备的故障说明带过来 */
function openReport(row) {
  reportDevice.value = row
  reportDesc.value = ''
  reportVisible.value = true
}

/**
 * 提交报修：POST /devices/{id}/report，body 为 { description }。
 * 后端把设备状态改成 FAULTY，同时写入故障描述、报修人（取令牌里的姓名，不接受前端传）与报修时间，
 * 所以成功后列表里该行会变成「故障」，「报修」按钮随之消失，而管理员能看到「标记修复」。
 *
 * 前置条件：只有 NORMAL 能报修，SCRAPPED / FAULTY / REPAIRING 一律被后端拒绝（400），
 * 界面上的「报修」按钮也只在 NORMAL 行出现，两处条件是同一套口径。
 * 副作用：写 submitting；成功后关弹窗并 reload()。
 */
async function submitReport() {
  if (!reportDesc.value.trim()) return ElMessage.warning('请填写故障描述')
  submitting.value = true
  try {
    await api.reportDevice(reportDevice.value.id, { description: reportDesc.value.trim() })
    ElMessage.success('报修已提交，等待管理员处理')
    reportVisible.value = false
    reload()
  } catch (e) { /* 拦截器已提示 */ } finally {
    submitting.value = false
  }
}

/**
 * 标记修复：PUT /devices/{id}/repair，后端把状态置回 NORMAL 并清空故障工单（描述 / 报修人 / 时间）。
 * 参数 row：当前行，可能来自主表格，也可能来自故障详情弹窗。
 * 注意后端 repair 不校验前置状态（甚至 SCRAPPED 也能被标成 NORMAL），
 * 拦截完全依赖界面的按钮显示条件，所以这里再补一次确认框。
 * 副作用：成功后 reload() 刷新主表格；故障清单弹窗里的快照不会自动更新，需关闭后重新打开。
 */
async function doRepair(row) {
  try {
    await ElMessageBox.confirm(`确认「${row.name}」已完成维修并恢复正常吗？`, '标记修复', { type: 'success' })
    await api.repairDevice(row.id)
    ElMessage.success('设备已恢复正常')
    reload()
  } catch (e) { /* 取消或错误 */ }
}

/**
 * 删除设备（物理删除，后端 DeviceService#delete 没有引用检查）：
 * 预约只关联实验室、不关联具体设备，所以删设备不会产生悬挂外键；
 * id 已被别人删掉时后端返回 400「设备不存在」，由拦截器提示。
 * 副作用：成功后 reload()；删掉本页最后一条会自动回退一页。
 */
async function doDelete(row) {
  try {
    await ElMessageBox.confirm(`确定删除设备「${row.name}」吗？`, '删除设备', { type: 'warning' })
    await api.deleteDevice(row.id)
    ElMessage.success('已删除')
    reload()
  } catch (e) { /* 取消或错误 */ }
}

onMounted(() => {
  loadLabs()
  loadDevices()
})
</script>

<style scoped>
/* 次级文字：型号、报修时间等辅助信息统一灰阶小字 */
.sub {
  font-size: 12px;
  color: #909399;
}

/* 分页条：右对齐，与表格留出间距 */
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}

/* 报修弹窗顶部：标出本次要报修的设备与所属实验室，避免报错对象 */
.report-target {
  margin-bottom: 12px;
  color: #606266;
}

/* 操作列：弹性容器统一间距，按钮多时自动两行居中排列 */
.op-cell {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  align-items: center;
  gap: 6px 8px;
}

/* 抵消相邻按钮的默认 margin-left，间距全部交给 gap 控制 */
.op-cell .el-button {
  margin-left: 0;
}

/* 故障描述：保留用户输入的换行与空白，长描述自动折行 */
.fault-text {
  white-space: pre-wrap;
  line-height: 1.7;
  color: #303133;
}

/* 故障清单工具条：左侧统计说明、右侧预留操作位 */
.fault-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

/* 故障清单顶部的汇总说明文字 */
.fault-summary {
  font-size: 13px;
  color: #5b6472;
}
</style>
