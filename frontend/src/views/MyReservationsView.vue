<template>
  <section class="my-page">
    <div class="page-top">
      <h1 class="page-title">我的预约</h1>
      <el-button type="primary" :icon="Plus" @click="router.push('/labs')">新建预约</el-button>
    </div>
    <div v-if="upcoming" class="next-booking">
      <div class="date-tile"><small>{{ Number(upcoming.date.slice(5,7)) }} 月</small><b>{{ upcoming.date.slice(8) }}</b></div>
      <div>
        <span>即将使用 · {{ upcoming.startTime }} – {{ upcoming.endTime }}</span>
        <h2>{{ upcoming.labName }} · {{ upcoming.room }}</h2>
        <div>{{ upcoming.title }}</div>
      </div>
      <el-button plain @click="detail=upcoming">查看详情</el-button>
    </div>
    <ReservationFilters v-model:status="status" v-model:date="date" v-model:keyword="keyword" @refresh="loadList"/>
    <div v-if="reservationId" class="focus-note inline">
      正在查看申请 #{{ reservationId }}
      <button class="soft-link" @click="router.replace('/my-reservations')">查看全部</button>
    </div>
    <div class="sheet my-list" v-loading="loading">
      <div class="booking-row row-label"><span>实验室与用途</span><span>日期与时段</span><span>申请状态</span><span>进度与意见</span><span>操作</span></div>
      <article v-for="row in list" :key="row.id" class="booking-row record" :data-id="row.id" @click="detail=row">
        <div class="record-title">
          <button @click.stop="detail=row">{{ row.title }}</button>
          <small>{{ row.labName }} · {{ row.room }}</small>
        </div>
        <div class="record-time">
          {{ row.date }}<small>{{ row.startTime }} – {{ row.endTime }} · {{ row.headcount }} 人</small>
        </div>
        <ReservationStatus :row="row"/>
        <div class="progress-copy">
          <template v-if="row.status==='WAITLISTED'">
            <b>第 {{ row.queuePosition }} 位</b>
            <small>前面还有 {{ row.queuePosition-1 }} 人</small>
          </template>
          <template v-else>
            <span v-if="row.promotedAt" class="promoted">候补递补 · {{ stamp(row.promotedAt).slice(5,16) }}</span>
            <div v-if="row.reviewComment" :title="row.reviewComment">{{ row.reviewComment }}</div>
            <small v-else-if="row.status==='PENDING'">等待管理员审批</small>
            <small v-else-if="row.reviewedBy">{{ row.reviewedBy }} 审批</small>
            <span v-else-if="!row.promotedAt" class="minor">—</span>
          </template>
        </div>
        <div class="inline row-actions" @click.stop>
          <button class="soft-link" @click="detail=row">详情</button>
          <button v-if="row.attachmentName" aria-label="查看同意书" title="查看同意书" class="icon-btn" @click="viewAttachment(row)">
            <el-icon><Paperclip/></el-icon>
          </button>
          <button v-if="canCancel(row)" class="cancel-btn" @click="cancel(row)">{{ row.status==='WAITLISTED'?'退出候补':'取消' }}</button>
        </div>
      </article>
      <el-empty v-if="!list.length && !loading" description="暂无符合条件的预约">
        <el-button v-if="status || date || keyword" @click="reset">清除筛选</el-button>
        <el-button v-else type="primary" @click="router.push('/labs')">去预约</el-button>
      </el-empty>
      <el-pagination v-if="total>size" :current-page="page" :page-size="size" :total="total"
        :pager-count="5" layout="total, prev, pager, next" @current-change="onPageChange"/>
    </div>
    <el-drawer :model-value="!!detail" title="预约详情" size="520px" append-to-body destroy-on-close @close="detail=null">
      <ReservationDetail v-if="detail" :row="detail"/>
      <template #footer>
        <el-button @click="detail=null">关闭</el-button>
        <el-button v-if="detail && canCancel(detail)" type="danger" plain @click="cancel(detail)">
          {{ detail.status==='WAITLISTED'?'退出候补':'取消预约' }}
        </el-button>
      </template>
    </el-drawer>
  </section>
</template>

<script setup>
import { ref, watch } from 'vue'
import { Plus } from '@element-plus/icons-vue'
import { useRouter, useRoute } from 'vue-router'
import { useReservationList } from '../composables/useReservationList'
import { canCancel, cancelRecord, stamp, viewAttachment } from '../composables/useReservationActions'
import ReservationStatus from '../components/ReservationStatus.vue'
import ReservationFilters from '../components/ReservationFilters.vue'
import ReservationDetail from '../components/ReservationDetail.vue'

const router=useRouter()
const route=useRoute()
const {status,list,loading,total,page,size,onPageChange,loadList,keyword,date,reservationId,upcoming}=useReservationList('mine')
const detail=ref(null)
function reset() {
  keyword.value=''
  date.value=''
  status.value=''
  if (reservationId.value) router.replace('/my-reservations')
}
watch(() => route.query.id,id => {
  if (id) {
    keyword.value=''
    date.value=''
    status.value=''
  }
  reservationId.value = Number(id) || undefined
}, {immediate:true})
watch([status,keyword,date], ([type,query,day]) => {
  if (reservationId.value && (type || query || day)) router.replace('/my-reservations')
})
watch(list, records => {
  if (!detail.value) return
  const next = records.find(r=>r.id===detail.value.id)
  if (next) detail.value=next
  else detail.value=null
})
async function cancel(row) {
  if (await cancelRecord(row)) {
    detail.value=null
    await loadList()
  }
}
</script>
<style scoped>
.next-booking {display:flex;align-items:center;gap:21px;border-radius:22px;padding:23px 28px;margin-bottom:24px;background:#e0edff;color:#153665;position:relative;overflow:hidden}
.next-booking h2 {margin:4px 0;font-weight:550;font-size:20px}
.next-booking>div {overflow-wrap:anywhere}
.next-booking .el-button {margin-left:auto;color:var(--blue);border:none}
.next-booking span {font-size:13px;color:#124d9e}
.date-tile {border-radius:17px;background:white;color:var(--blue);display:grid;place-items:center;flex:none;width:74px;height:78px;line-height:1.2;padding:9px}
.date-tile b {font-size:29px;font-weight:500}
.focus-note {margin-bottom:14px;color:var(--muted)}
.my-list {overflow:hidden}
.booking-row {display:grid;grid-template-columns:minmax(0,1.5fr) minmax(143px,1fr) 103px minmax(0,1.25fr) 153px;gap:13px;align-items:center;padding:20px 24px;border-bottom:1px solid var(--line)}
.booking-row:last-child {border:none}
.row-label {color:#5f6368;background:#f8fafe;font-size:13px;padding-block:14px}
.record {cursor:pointer;line-height:1.65;transition:background .18s}
.record:hover {background:#f6f9fe}
.record-title button,.progress-copy div {display:block;max-width:100%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.record-title button {font-weight:550;font-size:15px}
.record-title button:hover {color:var(--blue)}
.record-time {font-variant-numeric:tabular-nums}
.record small,.progress-copy,.promoted {font-size:13px;color:var(--muted);display:block}
.record small {margin-top:3px}
.progress-copy b,.promoted {color:#673ab7;font-weight:500}
.row-actions {gap:4px}
.row-actions .icon-btn {width:32px;height:32px;font-size:18px}
.cancel-btn {font-size:13px;color:#b3261e;padding:7px 8px;border-radius:18px}
.cancel-btn:hover{background:#fce8e6}
.el-pagination {padding:15px;justify-content:flex-end}
@media(max-width:1150px){
 .booking-row {grid-template-columns:minmax(0,1fr) auto;gap:8px 14px;padding:16px}
 .row-label{display:none}
 .record-time {grid-column:1/3;display:flex;gap:12px}
 .record-time small {margin:0}
 .record .status-badge {grid-area:1/2;justify-self:end}
 .row-actions {justify-content:flex-end}
}
@media(max-width:600px){
 .next-booking {padding:14px;gap:12px;flex-wrap:wrap}
 .next-booking h2 {font-size:16px}
 .next-booking>div:nth-child(2){flex:1}
 .next-booking .el-button {width:100%}
 .date-tile{width:54px;height:65px}
 .progress-copy .promoted {font-size:12px}
 .row-actions .icon-btn {display:none}
 .record-time {font-size:13px}
}
</style>
