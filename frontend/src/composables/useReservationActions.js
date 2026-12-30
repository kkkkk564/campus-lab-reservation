import { ElMessage, ElMessageBox } from 'element-plus'
import api from '../api'
import { openAttachment } from '../utils/file'

export function notStarted(row) {
  return new Date(row.date+'T'+row.startTime) > new Date()
}
export function canCancel(row) {
  return ['WAITLISTED','PENDING','APPROVED'].includes(row.status) && notStarted(row)
}
export function stamp(time) {
  return time?.replace('T',' ').slice(0,19)
}
export async function viewAttachment(row) {
  try {
    const blob = await api.reservationAttachment(row.id)
    openAttachment(blob, row.attachmentName)
  } catch (error) {
    if (error.response?.status !== 401) ElMessage.error('附件读取失败，请重试')
  }
}
export async function cancelRecord(row) {
  const waiting = row.status === 'WAITLISTED'
  const action = waiting ? '退出候补' : '取消预约'
  try {
    await ElMessageBox.confirm(
      row.labName+' · '+row.date+' '+row.startTime+' – '+row.endTime+'，确定'+action+'吗？'+
      (waiting ? '重新加入将排在队尾。' : '取消后空位将优先分配给候补申请。'),
      action, { confirmButtonText:action, cancelButtonText:'返回', type:'warning' }
    )
    await api.cancelReservation(row.id)
    ElMessage.success(waiting ? '已退出候补' : '预约已取消')
    return true
  } catch {
    return false
  }
}
