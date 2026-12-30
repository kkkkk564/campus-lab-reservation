/**
 * 统一 HTTP 客户端：全站所有后端请求都从这里发出，是「请求怎么发出去」的唯一出口。
 *
 * 这个模块解决三件事：
 * 1. 认证注入 —— 每个请求自动带 `Authorization: Bearer <token>`，业务代码不用关心令牌；
 * 2. 响应拆包 —— 后端统一返回 `{ code, msg, data }`，这里把 `data` 直接交给调用方，
 *    业务层写 `const list = await api.labs()` 拿到的就是数据本身，看不到信封；
 * 3. 统一异常 —— `code != 0` 弹后端 msg；HTTP 401 清登录态并跳登录页。
 *
 * baseURL 用相对路径 `/api` 而不是写死后端地址：开发时由 Vite 把 `/api` 代理到
 * `http://localhost:8080`（见 frontend/vite.config.js），生产部署时由反向代理
 * （Nginx 等，配置不在本仓库）把同一路径转发到后端。
 * 浏览器视角永远是同源请求，因此不需要处理 CORS，也不用为切换环境改代码。
 *
 * 返回值约定：拦截器已剥掉外层信封，失败时 Promise 以 Error 拒绝（message 为后端 msg）。
 * 调用方一般直接 try/catch 依赖全局提示即可，不需要再读 code。
 *
 * 使用方：store/auth.js（登录、注册、续签、改资料）与全部 views/components。
 */
import axios from 'axios'
import { ElMessage } from 'element-plus'

const http = axios.create({
  /* 相对路径：开发走 Vite 代理、生产走同域反代，避免 CORS 与跨域凭据问题 */
  baseURL: '/api',
  /* 20 秒兜底：导出报表、大屏聚合等请求略慢，超时按网络异常处理，避免页面无限转圈 */
  timeout: 20000
})

/* 请求拦截：发请求前把令牌挂到 Authorization 头。
   直接从 localStorage 读而不是读 Pinia：拦截器在组件之外执行，拿不到 store 实例；
   localStorage 里的 lab_token 是令牌的持久化真相，Pinia 只是它的内存镜像，
   两者的写入由 store/auth.js 的 applySession / logout 成对维护。
   注意拼的是 'Bearer ' + token（含空格），后端 JwtInterceptor 按该前缀剥离。 */
http.interceptors.request.use((config) => {
  const token = localStorage.getItem('lab_token')
  if (token) {
    config.headers.Authorization = 'Bearer ' + token
  }
  return config
})

/* 静默请求：轮询类调用带上 { silent: true }，失败时不弹全局提示。
   否则后端一旦短暂不可用，大屏（30 秒）与实验室列表（30 秒）会各自每 30 秒
   弹一次「网络异常」，两个页面同时开着就是一次两条。
   注意：silent 只抑制「提示」，不改变结果 —— 业务失败仍然 reject，401 仍然清登录态并跳转。 */
function isSilent(config) {
  return !!(config && config.silent)
}

/* 成功响应也未必是业务成功：后端把可预期的失败（参数校验、状态冲突、时段被占）放在
   body.code 里，HTTP 状态仍是 200。所以必须先看 code 再决定是否拆包。

   Blob 响应（附件预览、PDF 导出）是二进制，没有 code 字段，会落到最后的
   `return body` 原样交给调用方 —— 这就是 blob 请求为什么不能在这里统一按 JSON 解包：
   强行读 body.data 只会得到 undefined，还会把 Blob 丢掉。
   若后端在 blob 请求上返回业务错误，axios 拿到的仍是一个「内容是 JSON 的 Blob」，
   `'code' in body` 依旧为 false，同样原样返回，由调用方读文本取 msg
   （见 DevicesView.vue 导出 PDF 的 catch 分支）。 */
http.interceptors.response.use(
  (res) => {
    const body = res.data
    if (body && typeof body === 'object' && 'code' in body) {
      if (body.code !== 0) {
        // 业务失败：静默请求（轮询）不打扰用户，其余直接弹后端给的 msg
        if (!isSilent(res.config)) ElMessage.error(body.msg || '请求失败')
        return Promise.reject(new Error(body.msg))
      }
      return body.data
    }
    return body
  },
  /* 失败响应分两条互斥路径，语义完全不同：
     - HTTP 401 = 未登录 / 令牌失效（后端 JwtInterceptor 直接写 401，body 也是 code:401）：
       登录态已经不可用，清掉 lab_token 与 lab_user，整页跳登录页。
       这里用 location.href 而不是 router.push —— 拦截器在组件外执行拿不到 router；
       整页跳转还能顺带清空内存里的 Pinia 状态，避免残留的 auth.user 让页面继续渲染。
     - 其余错误（400/403/404/500、网络中断、超时）：只提示，绝不动登录态。
       403 是「权限不足」而不是「掉线」，清了 token 反而把用户无故踢出去。
     已在 /login 时不再跳转，否则一次登录失败的 401 会触发一次无意义的整页刷新；
     静默请求在这一分支同样不弹提示，避免轮询接口每 30 秒刷一次屏。 */
  (err) => {
    if (err.response && err.response.status === 401) {
      localStorage.removeItem('lab_token')
      localStorage.removeItem('lab_user')
      if (location.pathname !== '/login') {
        location.href = '/login'
      }
    } else if (!isSilent(err.config)) {
      // 优先用后端 msg（如「该时段已被预约」）；非 JSON 响应或断网时给一句通用兜底
      const msg = err.response && err.response.data && err.response.data.msg
      ElMessage.error(msg || '网络异常，请稍后重试')
    }
    return Promise.reject(err)
  }
)

/* 全部接口方法按业务域分组。每个方法都是「薄封装」：只负责拼路径 / 参数，
   鉴权、拆包、报错全部交给上面的拦截器，所以这里几乎没有业务判断。

   ---- 认证 ---- */

export const api = {
  /* 登录：返回 { token, user }，由 store/auth.js 负责落地（内存 + localStorage） */
  login: (data) => http.post('/auth/login', data),
  /* 自助注册：系统只有学生/管理员两种身份，注册一律创建学生账号，角色由服务端写死 */
  register: (data) => http.post('/auth/register', data),
  /* 拉取当前登录人信息（含最新角色）：目前前端未调用，刷新页面时用户信息取自 localStorage */
  me: () => http.get('/auth/me'),
  /* 修改密码：成功后服务端会让所有旧令牌立即失效，调用方需引导重新登录 */
  changePassword: (data) => http.put('/auth/password', data),
  /* 个人中心：修改自己的联系方式（仅电话 / 邮箱） */
  updateProfile: (data) => http.put('/auth/profile', data),
  /* 滑动续签：凭当前仍有效的令牌换一个新的完整有效期令牌（响应体同为 { token, user }） */
  refresh: () => http.post('/auth/refresh'),

  /* ---- 实验室 ---- */

  /* 实验室列表：params 支持关键字 / 状态等筛选；opts 用于透传 silent 等 axios 配置。
     第二个可选参数是老接口的纯加法扩展：老调用方不传 opts，行为完全不变。 */
  labs: (params, opts) => http.get('/labs', { params, ...(opts || {}) }),
  labDetail: (id) => http.get(`/labs/${id}`),
  /* 某天已有的预约（仅 PENDING / APPROVED）：date 为 YYYY-MM-DD，
     前端据此把与该天预约区间重叠的固定时段置灰，后端提交时仍会最终校验 */
  labTimetable: (id, date) => http.get(`/labs/${id}/timetable`, { params: { date } }),
  /* 周预约表：start 为周一（YYYY-MM-DD），返回 7 天内的 PENDING/APPROVED 预约 */
  bookingWindow: (opts) => http.get('/reservations/window',opts),
  labWeek: (id, start, opts) => http.get(`/labs/${id}/week`, { params: { start }, ...opts }),
  createLab: (data) => http.post('/labs', data),
  updateLab: (id, data) => http.put(`/labs/${id}`, data),
  /* 起停用实验室：状态走 query 参数（后端 @RequestParam），body 显式传 null */
  updateLabStatus: (id, status) => http.put(`/labs/${id}/status`, null, { params: { status } }),
  deleteLab: (id) => http.delete(`/labs/${id}`),

  /* ---- 设备 ---- */

  devices: (params) => http.get('/devices', { params }),
  /* 故障设备报修清单 PDF（仅管理员）：返回 Blob，错误提示由调用方按 Blob 内容解析 */
  faultDevicesPdf: () => http.get('/devices/faults/pdf', { responseType: 'blob', silent: true }),
  createDevice: (data) => http.post('/devices', data),
  updateDevice: (id, data) => http.put(`/devices/${id}`, data),
  deleteDevice: (id) => http.delete(`/devices/${id}`),
  /* 学生上报设备故障：data 为 { description }，后端据此生成故障记录并更新设备状态 */
  reportDevice: (id, data) => http.post(`/devices/${id}/report`, data),
  /* 管理员标记修复完成，设备恢复可用 */
  repairDevice: (id) => http.put(`/devices/${id}/repair`),

  /* ---- 预约 ---- */

  /* 预约列表：学生只看自己的，管理员看全部（由后端按角色裁剪，前端不传 userId） */
  reservations: (params, opts) => http.get('/reservations', { params, ...opts }),
  createReservation: (data) => http.post('/reservations', data),
  joinWaitlist: (data) => http.post('/reservations/waitlist', data),
  /* 上传导师同意书（图片 / Word / PDF），返回 {key,name,size}；
     必须是 multipart/form-data，这里不手写 Content-Type，交给浏览器自动补 boundary */
  uploadAttachment: (file) => {
    const form = new FormData()
    form.append('file', file)
    return http.post('/uploads', form)
  },
  /* 预约附件（导师同意书）：Blob，图片/PDF 预览、Word 下载由调用方决定 */
  reservationAttachment: (id) => http.get(`/reservations/${id}/attachment`, { responseType: 'blob', silent: true }),
  /* 学生取消自己的预约：仅 PENDING / APPROVED 且尚未开始时可取消 */
  cancelReservation: (id) => http.put(`/reservations/${id}/cancel`),
  /* 管理员审批：data 为 { action, comment }，action 取 approve / reject（区分大小写） */
  reviewReservation: (id, data) => http.put(`/reservations/${id}/review`, data),

  /* ---- 公告 ---- */

  announcements: (params) => http.get('/announcements', { params }),
  createAnnouncement: (data) => http.post('/announcements', data),
  updateAnnouncement: (id, data) => http.put(`/announcements/${id}`, data),
  deleteAnnouncement: (id) => http.delete(`/announcements/${id}`),

  /* ---- 统计（大屏） ---- */

  statsOverview: () => http.get('/stats/overview'),
  statsTrends: (days = 14) => http.get('/stats/trends', { params: { days } }),
  statsLabUsage: (days = 14) => http.get('/stats/lab-usage', { params: { days } }),
  statsStatusDistribution: () => http.get('/stats/status-distribution'),
  /* 大屏聚合：一次取回 overview/trends/labUsage/statusDistribution 四块数据 */
  statsDashboard: (days = 14, opts) => http.get('/stats/dashboard', { params: { days }, ...(opts || {}) }),

  /* ---- 用户管理（仅管理员） ---- */

  users: (params) => http.get('/users', { params }),
  createUser: (data) => http.post('/users', data),
  updateUser: (id, data) => http.put(`/users/${id}`, data),
  deleteUser: (id) => http.delete(`/users/${id}`),
  resetUserPassword: (id) => http.put(`/users/${id}/reset-password`)
}

export default api
