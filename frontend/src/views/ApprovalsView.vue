<template>
  <section class="reviews">
    <div class="page-top">
      <h1 class="page-title">预约审批</h1>
      <span class="minor">每 10 秒自动更新</span>
    </div>
    <ReservationFilters admin v-model:status="status" v-model:date="date" v-model:keyword="keyword" :count="pendingCount" @refresh="loadList"/>
    <div class="sheet review-layout" :class="{'show-detail':showDetail && selected}" v-loading="loading">
      <section class="review-queue">
        <header class="queue-heading">
          <b>申请列表</b><span class="minor">共 {{ total }} 条</span>
        </header>
        <div class="queue-items">
          <button v-for="r in list" :key="r.id" :data-id="r.id" :aria-pressed="selected?.id===r.id"
            class="queue-row" @click="choose(r)">
            <div class="queue-line">
              <b>{{ r.name }}</b>
              <small>{{ r.username }}</small>
              <ReservationStatus :row="r"/>
            </div>
            <strong>{{ r.title }}</strong>
            <span>{{ r.labName }} · {{ r.room }}</span>
            <span>{{ r.date }}　{{ r.startTime }} – {{ r.endTime }}</span>
            <div v-if="r.queuePosition" class="purple">候补第 {{ r.queuePosition }} 位</div>
            <div v-if="r.promotedAt" class="purple">候补递补 · {{ stamp(r.promotedAt) }}</div>
          </button>
          <el-empty v-if="!list.length && !loading" :description="status==='PENDING'?'暂无待审批的申请':'暂无符合条件的记录'"/>
        </div>
        <el-pagination v-if="total>size" small :current-page="page" :total="total" :page-size="size"
            layout="prev,pager,next" :pager-count="5" @current-change="onPageChange"/>
      </section>
      <section v-if="selected" class="review-pane">
        <div class="review-actions">
          <button class="icon-btn mobile-back" aria-label="返回申请列表" @click="showDetail=false"><el-icon><ArrowLeft/></el-icon></button>
          <span class="minor">申请详情</span>
          <div class="inline">
            <button class="icon-btn" :disabled="index<=0" aria-label="上一条" @click="choose(list[index-1])"><el-icon><ArrowLeft/></el-icon></button>
            <span class="minor">{{ index+1 }} / {{ list.length }}</span>
            <button class="icon-btn" :disabled="index===list.length-1" aria-label="下一条" @click="choose(list[index+1])"><el-icon><ArrowRight/></el-icon></button>
          </div>
        </div>
        <div class="review-content" ref="scroller">
          <ReservationDetail :row="selected" :key="selected.id" admin/>
        </div>
        <footer v-if="selected.status==='PENDING' || (selected.status==='APPROVED' && !started)" class="decide">
          <span v-if="started" class="deadline" role="status">已过审批截止时间</span>
          <el-input v-model="comment" aria-label="审批意见" placeholder="审批意见（驳回时必填）" :maxlength="300" show-word-limit :disabled="sending"/>
          <div class="inline">
            <el-button type="danger" plain :disabled="sending" @click="review('reject')">{{ selected.status==='APPROVED'?'重新驳回':'驳回' }}</el-button>
            <el-button v-if="selected.status==='PENDING'" type="primary" :disabled="started" :loading="sending" :icon="Check" @click="review('approve')">通过</el-button>
          </div>
        </footer>
        <footer class="decide minor" v-else-if="selected.status==='WAITLISTED'">候补申请递补成功后可审批</footer>
      </section>
      <div v-else class="blank-review"><el-icon><Finished/></el-icon>请选择申请查看详情</div>
    </div>
  </section>
</template>
<script setup>
import { ref, watch, computed, nextTick } from 'vue'
import { Check } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useRoute } from 'vue-router'
import api from '../api'
import { useReservationList } from '../composables/useReservationList'
import { stamp, notStarted } from '../composables/useReservationActions'
import ReservationDetail from '../components/ReservationDetail.vue'
import ReservationFilters from '../components/ReservationFilters.vue'
import ReservationStatus from '../components/ReservationStatus.vue'

const route = useRoute()
const {status,list,page,size,total,pendingCount,keyword,date,onPageChange,loadList,loading}=useReservationList('all')
const selectedId=ref(null)
const selected=computed(() => list.value.find(r => r.id===selectedId.value))
const started=ref(false)
const deadlineMessage='预约时段已开始，无法通过审批'
// 轮询会替换整行对象。仅切换申请时重置截止状态，保留服务端对慢时钟的纠正。
watch(selectedId, (id, previous, onCleanup) => {
  const row=selected.value
  started.value=!!row && !notStarted(row)
  if (!row || started.value || !['PENDING','APPROVED'].includes(row.status)) return
  const timer=setTimeout(() => {
    started.value=true
  }, new Date(row.date+'T'+row.startTime).getTime()-Date.now())
  onCleanup(() => clearTimeout(timer))
})
const index=computed(() => list.value.findIndex(r => r.id===selectedId.value))
const showDetail=ref(false)
const comment=ref('')
const sending=ref(false)
const scroller=ref()
function choose(row) {
  if (!row || sending.value) return
  showDetail.value=true
  selectedId.value=row.id
}
watch(selectedId, async ()=>{
  comment.value=''
  await nextTick()
  scroller.value?.scrollTo({top:0})
})
watch([status,keyword,date,page], () => {
  showDetail.value=false
  selectedId.value=null
})
watch(list,(records,previous)=>{
  if (!selected.value) {
    const oldIndex=previous.findIndex(r=>r.id===selectedId.value)
    selectedId.value=records[Math.max(0,Math.min(oldIndex,records.length-1))]?.id
  }
})
watch(()=>route.query.status, value => { if(value==='PENDING') status.value=value },{immediate:true})
async function review(action) {
  const row=selected.value
  if (!row || sending.value) return
  const reject=action==='reject'
  const verb=reject ? (row.status==='APPROVED'?'重新驳回':'驳回'):'通过'
  const note=comment.value.trim()
  if (reject && !note) return ElMessage.warning('请填写驳回原因')
  sending.value=true
  try {
    await ElMessageBox.confirm(
      row.name+' · '+row.labName+'，'+row.date+' '+row.startTime+' – '+row.endTime+
        (reject?'。驳回后，系统将尝试自动递补下一位候补人。':'。确认通过该申请吗？'),
      verb+'预约', {confirmButtonText:'确认'+verb,cancelButtonText:'返回',type:reject?'warning':'info'}
    )
    await api.reviewReservation(row.id, {action,comment:note})
    ElMessage.success('已'+verb+'预约')
    // 全部记录中原记录仍在，主动前移选中项。待审批列表交由刷新后的行号接续。
    if (!status.value && selectedId.value===row.id) {
      selectedId.value=list.value[index.value+1]?.id || list.value[index.value-1]?.id || row.id
    }
    comment.value=''
    await loadList()
  } catch (error) {
    if (error.response?.data?.msg===deadlineMessage && selectedId.value===row.id) started.value=true
    if (error!=='cancel' && error!=='close') await loadList()
  } finally {
    sending.value=false
  }
}
</script>
<style scoped>
.review-layout {display:grid;grid-template-columns:minmax(290px,34%) minmax(0,1fr);height:calc(100dvh - 235px);min-height:530px;overflow:hidden}
.review-queue,.review-pane {display:flex;flex-direction:column;min-width:0;min-height:0}
.review-queue {border-right:1px solid var(--line)}
.queue-heading,.queue-line,.review-actions,.decide {display:flex;align-items:center;justify-content:space-between;gap:10px}
.queue-heading {padding:20px 23px;border-bottom:1px solid var(--line)}
.queue-heading b {font-weight:550;font-size:16px}
.queue-items,.review-content {flex:1;overflow:auto;scrollbar-width:thin;overscroll-behavior:contain}
.queue-items {padding:9px}
.queue-row {width:100%;border-radius:15px;text-align:left;padding:15px 16px;color:#464d59;display:grid;gap:3px;line-height:1.55;font-size:13px;margin-bottom:4px}
.queue-row>* {min-width:0}
.queue-row:hover {background:#f2f6fc}
.queue-row[aria-pressed=true] {background:#e8f0fe}
.queue-line {justify-content:flex-start;gap:6px;flex-wrap:wrap}
.queue-line b {font-size:14px;font-weight:550}
.queue-line small {font-size:12px;color:var(--muted)}
.queue-line .status-badge {margin-left:auto}
.queue-row strong {font-size:16px;color:var(--ink);font-weight:550;margin-block:4px;text-overflow:ellipsis;overflow:hidden;white-space:nowrap}
.purple {color:#673ab7;margin-top:3px}
.el-pagination {padding:13px;justify-content:center;border-top:1px solid var(--line)}
.review-content {padding:4px 26px 26px}
.review-actions {padding:13px 22px;min-height:65px}
.review-actions>.inline{margin-left:auto}
.review-actions .icon-btn {width:32px;height:32px;font-size:18px}
.decide {padding:15px 20px;gap:15px;border-top:1px solid var(--line)}
.deadline {color:var(--el-color-danger);font-size:13px;white-space:nowrap}
.blank-review {display:grid;gap:12px;place-content:center;justify-items:center;color:var(--muted)}
.blank-review .el-icon {font-size:48px;color:#99bfff}
.mobile-back {display:none}
@media(max-width:1100px){
 .decide {flex-direction:column;align-items:end}
}
@media(max-width:760px){
 .review-layout {display:block;height:auto;min-height:380px}
 .review-queue {border:0}
 .review-pane,.blank-review,.show-detail .review-queue {display:none}
 .show-detail .review-pane {display:flex}
 .mobile-back {display:grid}
 .review-content{padding:0 16px 22px}
 .decide {position:sticky;bottom:0;background:white;z-index:3;padding:14px}
 .review-actions {padding:10px 14px}
 .queue-row[aria-pressed=true]{background:transparent}
}
</style>
