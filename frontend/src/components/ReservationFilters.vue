<template>
  <div class="reservation-tools">
    <div class="status-filters">
      <button v-for="(label,key) in labels" :key="key" :aria-pressed="key===status"
        @click="emit('update:status',key)">
        {{ label }}<b v-if="key==='PENDING' && admin">{{ count }}</b>
      </button>
    </div>
    <div class="inline list-ops">
      <el-input :model-value="keyword" :prefix-icon="Search" clearable :placeholder="admin?'申请人、实验室或标题':'实验室或标题'"
        @update:model-value="emit('update:keyword',$event)" />
      <el-date-picker :model-value="date" type="date" value-format="YYYY-MM-DD" placeholder="预约日期"
        @update:model-value="emit('update:date',$event)"/>
      <button aria-label="刷新" class="icon-btn" title="刷新" @click="emit('refresh')"><el-icon><Refresh/></el-icon></button>
    </div>
  </div>
</template>
<script setup>
import { Search } from '@element-plus/icons-vue'
const props = defineProps({admin:Boolean,count:Number,status:String,keyword:String,date:String})
const emit = defineEmits(['update:status','update:date','update:keyword','refresh'])
const labels=props.admin ? {PENDING:'待审批', WAITLISTED:'候补中', '':'全部记录'}
  : {'':'全部',WAITLISTED:'候补中',PENDING:'待审批',APPROVED:'已生效',FINISHED:'已完成',REJECTED:'已驳回',CANCELLED:'已取消'}
</script>
<style scoped>
.reservation-tools {display:flex;align-items:center;gap:13px;justify-content:space-between;flex-wrap:wrap;margin:0 0 18px}
.status-filters {display:flex;gap:6px;max-width:100%;overflow:auto;scrollbar-width:none}
.status-filters button {display:inline-flex;align-items:center;gap:6px;white-space:nowrap;border:1px solid #cbd2dc;background:transparent;border-radius:22px;color:#454c57;padding:8px 16px;line-height:20px;font-size:14px;transition:background .16s}
.status-filters button:hover {background:#e3eaf4}
.status-filters button[aria-pressed=true] {background:#d3e3fd;border-color:#d3e3fd;color:#0842a0;font-weight:550}
.status-filters button b {background:#0b57d0;color:white;min-width:21px;text-align:center;border-radius:20px;font-size:12px;padding:0 5px}
.list-ops {gap:8px;max-width:100%}
.list-ops :deep(.el-date-editor) {width:147px}
.list-ops>.el-input:first-child {width:215px}
.list-ops :deep(.el-input__wrapper) {border-radius:22px;padding-left:14px}
@media(max-width:640px){
 .list-ops {width:100%}
 .list-ops>.el-input:first-child{flex:1;min-width:0}
 .list-ops :deep(.el-date-editor) {width:125px}
 .status-filters button {padding:6px 13px}
}
</style>
