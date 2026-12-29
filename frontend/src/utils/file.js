/**
 * 后端附件（Blob）的前端打开方式。
 *
 * 图片与 PDF 直接在新标签页预览，方便管理员在审批时查看导师同意书；
 * Word 等浏览器无法内联展示的类型则触发下载并保留原始文件名。
 *
 * 使用方：ApprovalsView.vue（管理员审批时看附件）、MyReservationsView.vue（学生回看自己上传的附件）。
 * 入参 blob 来自 api.reservationAttachment（responseType: 'blob'，拦截器不会拆包）。
 *
 * 注意：这里只管「怎么打开」，不做大小与类型校验 —— 那部分在提交预约的
 * LabsView.vue 里（CONSENT_EXTS / CONSENT_MAX，选文件时校验），后端也会再校验一遍。
 */
const PREVIEWABLE = ['jpg', 'jpeg', 'png', 'gif', 'bmp', 'webp', 'pdf']

/**
 * 打开或下载一个附件。
 *
 * @param {Blob}   blob     后端返回的二进制内容
 * @param {string} fileName 原始文件名（用于判断扩展名，也用于下载时的默认文件名）
 *
 * 判断依据是扩展名而不是 MIME：后端返回的 Content-Type 可能是
 * application/octet-stream 这类通用类型，扩展名更可靠。
 * 副作用：创建临时 object URL、可能新开标签页或触发下载，并在延时后回收 URL。
 */
export function openAttachment(blob, fileName) {
  const name = fileName || 'attachment'
  /* 取最后一段并转小写：文件名可能是 A.PDF，也可能没有扩展名（此时 ext 为整个名字，不会命中预览） */
  const ext = (name.split('.').pop() || '').toLowerCase()
  const url = URL.createObjectURL(blob)
  if (PREVIEWABLE.includes(ext)) {
    /* 浏览器允许内联展示的格式：新标签页预览，管理员看完直接关掉即可 */
    const win = window.open(url, '_blank')
    if (!win) {
      /* 被弹窗拦截器挡下时退回下载，否则用户点了没反应会以为按钮坏了 */
      triggerDownload(url, name)
    }
    // 给预览页留足加载时间，过早 revoke 会让新标签页白屏
    setTimeout(() => URL.revokeObjectURL(url), 60000)
  } else {
    /* Word / 其它格式：浏览器无法内联渲染，直接下载（下载是即时的，5 秒足够） */
    triggerDownload(url, name)
    setTimeout(() => URL.revokeObjectURL(url), 5000)
  }
}

/**
 * 用隐藏的 <a download> 触发下载。
 * 必须 append 到文档再 click：Firefox 对未挂载到 DOM 的链接不触发下载。
 */
function triggerDownload(url, fileName) {
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  document.body.appendChild(link)
  link.click()
  link.remove()
}
