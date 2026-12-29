/**
 * 全校统一的 5 个固定预约时段。
 *
 * 必须与后端 `ReservationSlots` 完全一致（起止时间字符串是提交预约时的比对依据）。
 * 目前只有两处消费：学生预约页（LabsView.vue）与实验室周预约表（LabWeekTable.vue）。
 * 审批页 / 我的预约展示的是后端返回的 startTime/endTime，不取自这里。
 *
 * 双份常量的坑（务必知道）：
 * - 后端没有「下发时段列表」的接口，是两份各自写死的常量；
 * - 后端 ReservationSlots.find 做的是**严格字符串匹配**（只 trim，不做 "9:00"→"09:00" 的宽容），
 *   任何一处改了字面量而另一处没改，用户会在提交时收到「预约时间必须选择固定时段」；
 * - 调规则（改时间、增删时段）必须前端 slot.js + 后端 ReservationSlots.java 两处同步改。
 *
 * 使用方：LabsView.vue（学生选时段）、LabWeekTable.vue（周表行头）。两处都按
 * `RESERVATION_SLOTS as SLOTS` 别名导入，此模块只读，不要在页面里再定义一份。
 */
export const RESERVATION_SLOTS = [
  /* value 用于展示与表单取值；start/end 才是提交给后端的字段，拆分是为了
     让时刻表能直接比较「某个时间点落在哪个时段内」，不必再去切字符串 */
  { value: '08:15-09:50', start: '08:15', end: '09:50' },
  { value: '10:10-11:45', start: '10:10', end: '11:45' },
  { value: '14:30-16:05', start: '14:30', end: '16:05' },
  { value: '16:25-18:00', start: '16:25', end: '18:00' },
  { value: '19:30-21:05', start: '19:30', end: '21:05' }
]
