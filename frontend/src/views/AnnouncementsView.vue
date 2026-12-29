<template>
  <div v-loading="loading">
    <!-- 顶部操作栏：刷新人人可用，「发布公告」只对管理员出现（后端写接口也会再校验一次） -->
    <div class="toolbar" style="margin-bottom: 14px">
      <el-button :icon="Refresh" @click="loadList">刷新</el-button>
      <div class="spacer"></div>
      <el-button v-if="auth.isAdmin" type="primary" :icon="Plus" @click="openEdit(null)">发布公告</el-button>
    </div>

    <!-- 列表：每条公告是一张卡片，整卡可点开详情；pinned 由后端排序保证已在最前，
         这里只用 pinned 类加左侧色条做视觉区分，不再重排 -->
    <div v-for="a in list" :key="a.id" class="ann-card" :class="{ pinned: a.pinned }" @click="openDetail(a)">
      <div class="ann-head">
        <div class="ann-title">
          <el-tag v-if="a.pinned" type="danger" size="small" effect="dark">置顶</el-tag>
          <b>{{ a.title }}</b>
        </div>
        <!-- 管理员操作：@click.stop 阻止冒泡，否则点「编辑」会同时触发整卡的打开详情 -->
        <div class="ann-actions" v-if="auth.isAdmin" @click.stop>
          <el-button size="small" plain type="primary" @click="openEdit(a)">编辑</el-button>
          <el-button size="small" plain type="danger" @click="doDelete(a)">删除</el-button>
        </div>
      </div>
        <!-- 摘要文案：列表里全文塞进 ann-content，由 CSS 截断成 3 行（全文在详情弹窗看） -->
      <div class="ann-content">{{ a.content }}</div>
      <div class="ann-foot">
        <span>{{ a.publisher }}</span>
        <span class="mono">{{ formatTime(a.createdAt) }}</span>
      </div>
    </div>
    <!-- 空态：只在「没有数据」时出现，加载中由最外层 v-loading 遮罩表示 -->
    <el-empty v-if="list.length === 0" description="暂无公告" />

    <!-- 分页：total 为 0 时整块隐藏，避免空列表下面挂一排禁用按钮 -->
    <div v-if="total > 0" class="pager">
      <el-pagination
        v-model:current-page="page"
        :page-size="size"
        :total="total"
        background
        layout="total, prev, pager, next"
        @current-change="onPageChange" />
    </div>

    <!-- 发布/编辑弹窗：同一个弹窗两用，靠 editForm.id 有无区分模式（标题与提交接口随之切换） -->
    <el-dialog append-to-body v-model="editVisible" :title="editForm.id ? '编辑公告' : '发布公告'" width="560px">
      <el-form :model="editForm" label-width="70px">
        <el-form-item label="标题" required>
          <el-input v-model="editForm.title" maxlength="150" />
        </el-form-item>
        <el-form-item label="内容">
          <el-input v-model="editForm.content" type="textarea" :rows="7" maxlength="2000" />
        </el-form-item>
        <el-form-item label="置顶">
          <el-switch v-model="editForm.pinned" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 详情弹窗：只读展示标题/置顶标记/发布人/时间/全文，与编辑弹窗互不复用状态 -->
    <el-dialog append-to-body v-model="detailVisible" width="640px">
      <template #header>
        <div class="detail-title">
          <el-tag v-if="detail.pinned" type="danger" size="small" effect="dark">置顶</el-tag>
          <b>{{ detail.title }}</b>
        </div>
      </template>
      <div class="detail-meta">
        <span>{{ detail.publisher }}</span>
        <span class="mono">{{ formatTime(detail.createdAt) }}</span>
      </div>
      <div class="detail-content">{{ detail.content || '（无正文）' }}</div>
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
/**
 * 公告通知页（路由 /announcements，登录即可访问；学生只读，管理员可增删改）。
 *
 * 接口清单：
 * - GET    /api/announcements?page=&size=  列表（分页信封 { items, total }）
 * - POST   /api/announcements              发布（仅 ADMIN）
 * - PUT    /api/announcements/{id}         编辑（仅 ADMIN）
 * - DELETE /api/announcements/{id}         删除（仅 ADMIN）
 *
 * 排序在前端还是后端：全在后端。AnnouncementService 用
 * findAllByOrderByPinnedDescCreatedAtDesc() 先排好序，再在有序结果上切片分页 ——
 * 前端只按返回顺序渲染，自己再排一次会让「翻页后置顶又跑到后面」。
 *
 * 关键流程：进页面 loadList → 点卡片 openDetail（纯前端，不请求详情接口，
 * 列表项已含全文）→ 管理员发布/编辑走同一个弹窗，删除需 ElMessageBox 二次确认。
 */
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import api from '../api'
import { useAuthStore } from '../store/auth'

const auth = useAuthStore()
// ---- 列表与分页 ----
// size 固定 10，与后端默认值一致；模板里分页器只允许改页码，不支持改每页条数
const list = ref([])
const loading = ref(false)
const total = ref(0)
const page = ref(1)
const size = ref(10)

// ---- 弹窗与表单 ----
// editVisible 同时被「发布」与「编辑」复用，靠 editForm.id 是否为空区分模式
const editVisible = ref(false)
const submitting = ref(false)
const editForm = reactive({ id: null, title: '', content: '', pinned: false })

/**
 * 时间显示：后端给的是 ISO 串（LocalDateTime 序列化为 2026-10-28T09:30:00），
 * 这里只做「T 换空格 + 截到分钟」，不引日期库 —— 需求只到分钟精度。
 */
function formatTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

// ---- 详情弹窗 ----
const detailVisible = ref(false)
// 直接持有列表项的引用（浅拷贝没必要）：详情只读，不会改它
const detail = ref({})

/**
 * 打开详情弹窗。@param a 列表项（含 id/title/content/pinned/publisher/createdAt）
 * 副作用：写 detail 与 detailVisible；不发请求。
 */
function openDetail(a) {
  detail.value = a
  detailVisible.value = true
}

/**
 * 拉取当前页公告。无参数，读 page/size。
 * 副作用：改 loading/list/total；失败时拦截器已弹提示，这里保持旧列表不动，便于用户重试。
 * 定序由后端完成，前端不做本地排序。
 */
async function loadList() {
  loading.value = true
  try {
    const res = await api.announcements({ page: page.value, size: size.value })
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
 * 增删改之后刷新列表。
 * 副作用：先重载当前页；若该页已空（例如删掉本页最后一条）且不在第 1 页，则回退一页再拉，
 * 否则用户会看到一页空白而不是「剩下的公告」。
 */
async function reload() {
  await loadList()
  // 回退后不再递归：只回一页，最多两次请求，避免后端异常空页时来回打转
  if (!list.value.length && page.value > 1) {
    page.value -= 1
    await loadList()
  }
}

/**
 * 打开发布/编辑弹窗。@param row 传 null 表示新增，传列表项表示编辑
 * 副作用：整份覆盖 editForm（含 id）后置 editVisible = true；
 * 编辑时把 content 的空值兜成 ''，避免 textarea 里显示 null。
 */
function openEdit(row) {
  if (row) {
    Object.assign(editForm, {
      id: row.id, title: row.title, content: row.content || '', pinned: !!row.pinned
    })
  } else {
    Object.assign(editForm, { id: null, title: '', content: '', pinned: false })
  }
  editVisible.value = true
}

/**
 * 保存公告。无参数，读 editForm；无返回值。
 * 有 id 走 PUT 编辑，无 id 走 POST 新建；只提交 title/content/pinned，
 * publisher 与 createdAt 由后端按当前登录人和服务器时间填（前端传了也不认）。
 * 副作用：成功关弹窗并 reload；失败由拦截器提示。
 */
async function submitEdit() {
  // 标题是唯一必填项（后端 validate 同样只强制标题），空标题直接拦下少一次往返
  if (!editForm.title.trim()) return ElMessage.warning('请填写公告标题')
  submitting.value = true
  try {
    const payload = { title: editForm.title.trim(), content: editForm.content.trim(), pinned: editForm.pinned }
    if (editForm.id) {
      await api.updateAnnouncement(editForm.id, payload)
    } else {
      await api.createAnnouncement(payload)
    }
    ElMessage.success('保存成功')
    editVisible.value = false
    reload()
  } catch (e) { /* 拦截器已提示 */ } finally {
    submitting.value = false
  }
}

/**
 * 删除公告。@param row 列表项，只用 id 与 title（标题进确认文案）
 * 副作用：ElMessageBox 二次确认 → DELETE → reload；用户点「取消」会 reject，
 * 与接口报错共用一个 catch 且都不提示 —— 取消不是错误。
 */
async function doDelete(row) {
  try {
    // 物理删除不可恢复，所以确认框写明标题，避免误删相邻那条
    await ElMessageBox.confirm(`确定删除公告「${row.title}」吗？`, '删除公告', { type: 'warning' })
    await api.deleteAnnouncement(row.id)
    ElMessage.success('已删除')
    reload()
  } catch (e) { /* 取消或错误 */ }
}

onMounted(loadList)
</script>

<style scoped>
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}

/* 卡片列表：整卡可点击，hover 只改描边与阴影、不做位移，避免鼠标移动时卡片抖动影响点击 */
.ann-card {
  background: #fff;
  border: 1px solid #ebeef5;
  border-radius: 10px;
  padding: 16px 18px;
  margin-bottom: 12px;
  cursor: pointer;
  transition: border-color 0.2s, box-shadow 0.2s;
}

.ann-card:hover {
  border-color: #d2d5df;
  box-shadow: 0 2px 8px rgba(28, 36, 48, 0.08);
}

/* 置顶公告：琥珀左侧标识条，与普通公告形成层级 */
.ann-card.pinned {
  border-left: 3px solid var(--accent);
}

.ann-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 10px;
}

.ann-title {
  font-size: 15px;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.ann-actions {
  display: flex;
  gap: 6px;
  flex-shrink: 0;
}

.ann-actions .el-button {
  margin-left: 0;
}

/* 正文摘要：截断到 3 行（line-clamp），高度统一，列表滚动时不跳动；全文在详情弹窗 */
.ann-content {
  color: #606266;
  font-size: 13px;
  line-height: 1.8;
  margin: 10px 0;
  white-space: pre-wrap;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.ann-foot {
  display: flex;
  justify-content: space-between;
  color: #909399;
  font-size: 12px;
}

.detail-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 16px;
}

.detail-meta {
  display: flex;
  gap: 14px;
  color: #909399;
  font-size: 12px;
  margin-bottom: 14px;
}

/* 详情正文：限高 55vh 内部滚动，长公告不会把弹窗撑到屏幕外、也保留关闭按钮可见 */
.detail-content {
  color: #303133;
  font-size: 14px;
  line-height: 1.9;
  white-space: pre-wrap;
  max-height: 55vh;
  overflow-y: auto;
}
</style>
