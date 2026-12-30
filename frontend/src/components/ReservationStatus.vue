<template>
  <span :class="['status-badge',row.displayStatus]">{{ labels[row.displayStatus] || row.status }}</span>
</template>
<script setup>
defineProps({ row:{type:Object,required:true} })
const labels={PENDING:'待审批',APPROVED:'已生效',WAITLISTED:'候补中',REJECTED:'已驳回',CANCELLED:'已取消',FINISHED:'已完成'}
</script>
