<template>
  <section class="request-detail">
    <header class="detail-head">
      <div class="inline"><ReservationStatus :row="row"/><span class="minor">申请单 #{{ row.id }}</span></div>
      <h2>{{ row.title }}</h2>
      <div class="detail-meta">
        <span><el-icon><Location/></el-icon>{{ row.labName }} · {{ row.room }}</span>
        <span><el-icon><Calendar/></el-icon>{{ row.date }}　{{ row.startTime }} – {{ row.endTime }}</span>
        <span><el-icon><User/></el-icon>{{ row.name }} · {{ row.username }} · {{ row.headcount }} 人</span>
      </div>
      <p v-if="row.purpose">{{ row.purpose }}</p>
    </header>
    <div v-if="row.status==='WAITLISTED'" class="position-banner">
      <el-icon><Tickets/></el-icon>
      <div>候补第 {{ row.queuePosition }} 位 · 前面还有 {{ row.queuePosition - 1 }} 人
        <small>空位释放后依序递补，再由管理员审批。</small>
      </div>
    </div>
    <section v-if="!admin || row.promotedAt || row.reviewedAt || row.reviewComment">
      <h3>申请进度</h3>
      <ol class="history">
        <li><span>{{ row.promotedAt || row.status === 'WAITLISTED' ? '加入候补' : '提交申请' }}</span><time>{{ stamp(row.createdAt) }}</time></li>
        <li v-if="row.promotedAt"><span>候补递补成功，进入待审批</span><time>{{ stamp(row.promotedAt) }}</time></li>
        <li v-if="row.reviewedAt"><span>{{ row.status==='REJECTED' ? '已驳回' : '审批通过' }} · {{ row.reviewedBy }}</span><time>{{ stamp(row.reviewedAt) }}</time></li>
        <li v-if="row.status==='CANCELLED'">已取消</li>
        <li v-if="row.status==='PENDING'">等待管理员审批</li>
        <li v-if="row.displayStatus==='FINISHED'">已完成</li>
      </ol>
      <p v-if="row.reviewComment" class="review-note">{{ row.reviewComment }}</p>
    </section>
    <section v-if="row.attachmentName">
      <h3>导师同意书</h3>
      <ConsentPreview :id="row.id" :name="row.attachmentName"/>
    </section>
    <div v-else class="minor">该记录未附同意书</div>
  </section>
</template>
<script setup>
import ConsentPreview from './ConsentPreview.vue'
import ReservationStatus from './ReservationStatus.vue'
defineProps({row:{type:Object,required:true},admin:Boolean})
function stamp(value) {
  return value?.replace('T',' ').slice(0,19)
}
</script>
<style scoped>
.request-detail {display:grid;gap:21px;min-width:0;overflow-wrap:anywhere}
.request-detail>* {min-width:0}
.detail-head h2 {margin:12px 0;font-size:22px;font-weight:550;line-height:1.4}
.detail-meta {display:flex;flex-wrap:wrap;gap:7px 16px;color:#4e5661;font-size:14px}
.detail-meta span {display:inline-flex;align-items:center;gap:7px}
.detail-meta .el-icon {font-size:17px}
.detail-head p, .review-note {white-space:pre-line;margin:13px 0 0;font-size:14px;line-height:1.65}
.review-note {border-radius:12px;padding:10px 14px;background:#f4f7fb}
.request-detail h3 {font-size:15px;font-weight:550;margin:0 0 10px}
.position-banner {display:flex;align-items:center;gap:12px;background:#f2ecff;color:#5e37a4;border-radius:15px;padding:13px 16px;line-height:1.65}
.position-banner .el-icon{font-size:22px}
.position-banner small {display:block;font-size:13px}
.history {list-style:none;margin:0;padding:0 0 0 6px;font-size:14px}
.history li {padding:0 0 15px 17px;position:relative;display:flex;gap:4px 12px;flex-wrap:wrap;justify-content:space-between;border-left:2px solid #c2dbff}
.history li:last-child {padding-bottom:0;border-color:transparent}
.history li:before {content:'';position:absolute;left:-6px;top:6px;width:10px;height:10px;background:#0b57d0;border-radius:50%}
time {font-size:12px;color:var(--muted);font-variant-numeric:tabular-nums}
</style>
