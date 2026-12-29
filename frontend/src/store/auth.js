/**
 * 登录态的唯一权威（Pinia store）：谁在登录、是什么角色、令牌还剩多久。
 *
 * 为什么 token 与 user 要同时存：
 * - token 用来发请求 —— api/index.js 的请求拦截器从 localStorage 读 lab_token 拼 Authorization；
 * - user 用来渲染界面 —— 顶栏姓名、角色菜单、只给管理员的按钮都直接读 auth.user / auth.isAdmin。
 * 两者都同时写进 Pinia（内存）和 localStorage（持久化），缺一不可：只存内存刷新即丢，
 * 只存本地则页面响应式更新失效。
 *
 * 刷新页面怎么恢复：Pinia 实例会被重建，所以 state 的初始值直接取自 localStorage。
 * 没有额外的「初始化时拉一次用户信息」请求 —— 本地有未过期的 token 就认为已登录，
 * 是否可用由 router/index.js 的守卫用 utils/jwt.js 判断，过期就地清空并跳登录页。
 *
 * 会话生命周期：令牌只有 10 分钟。用户有操作时 renewIfNeeded 静默续签；
 * 连续 10 分钟无操作由 utils/idle.js 判定空闲，调用 logout 并回登录页。
 *
 * 使用方：LoginView / RegisterView（登录、注册）、MainLayout（登出、活动上报）、
 * ProfileView（改资料）、各业务页（角色判断）。
 */
import { defineStore } from 'pinia'
import api from '../api'
import { tokenRemainingMs } from '../utils/jwt'

/* 剩余有效期低于该阈值时，下一次用户操作触发静默续签。
   令牌寿命 10 分钟，取一半 → 活跃用户大约每 5 分钟续签一次。 */
const RENEW_THRESHOLD_MS = 5 * 60 * 1000

export const useAuthStore = defineStore('auth', {
  state: () => ({
    /* JWT 原文（不含 "Bearer " 前缀）。初值取 localStorage，这是「刷新不掉线」的关键 */
    token: localStorage.getItem('lab_token') || '',
    /* 当前登录人 { id, username, name, role, phone, email, ... }；本地以 JSON 字符串存放，
       解析失败（被手改成非法 JSON）会在创建 store 时直接抛错，因此写入必须走 applySession */
    user: JSON.parse(localStorage.getItem('lab_user') || 'null'),
    /* 续签进行中标记，避免并发重复续签 */
    renewing: false
  }),
  getters: {
    /* 是否有令牌（只看有无，不看是否过期——过期判断交给路由守卫与 jwt.js） */
    isLogin: (s) => !!s.token,
    /* 是否管理员：各页面用它控制「新增/审批/删除」等入口的显隐 */
    isAdmin: (s) => !!s.user && s.user.role === 'ADMIN',
    /* 角色中文名，用于顶栏与个人中心的身份标签 */
    roleText: (s) => ({ ADMIN: '管理员', STUDENT: '学生' }[(s.user && s.user.role) || ''] || '未知')
  },
  actions: {
    /**
     * 登录：调接口拿 { token, user } 并落地会话。
     * 失败会由 api 拦截器弹出后端提示并 reject，这里不吞异常，交给调用方做抖动动画等反馈。
     * @returns {object} 登录人信息，供页面拼「欢迎回来，xxx」文案
     */
    async login(form) {
      const data = await api.login(form)
      this.applySession(data)
      return data.user
    },
    /* 自助注册：成功后后端直接签发令牌，等同于登录 */
    async register(form) {
      const data = await api.register(form)
      this.applySession(data)
      return data.user
    },
    /**
     * 登出：内存与 localStorage 四处状态一起清，缺一项都会留下「半登录」的脏状态。
     * 典型错位：只清内存不清 localStorage，当前页面看着像退出了，
     * 但守卫读的是 localStorage，下次导航又会把你当已登录放行；
     * 反过来只清 localStorage 不清内存，界面上 auth.user 还在，能继续渲染出管理按钮。
     * 纯本地操作，不调后端 —— 令牌是无状态的 JWT，服务端没有可注销的会话。
     * 调用方：顶栏「退出登录」、空闲超时（utils/idle.js 的 onIdle）。
     */
    logout() {
      this.token = ''
      this.user = null
      localStorage.removeItem('lab_token')
      localStorage.removeItem('lab_user')
    },
    /**
     * 个人中心：更新联系方式。令牌不变，只刷新本地用户信息。
     *
     * 必须同时写回 lab_user：刷新页面后 user 是从 localStorage 重建的，
     * 只改内存的话，用户改完电话一刷新就变回旧值；顶栏与各页面也依赖这里的新对象
     * 触发响应式更新，否则得重新登录才能看到新数据。
     * @returns {object} 后端返回的最新用户对象
     */
    async updateProfile(form) {
      const user = await api.updateProfile(form)
      this.user = user
      localStorage.setItem('lab_user', JSON.stringify(user))
      return user
    },
    /**
     * 写入令牌与用户信息（登录、注册、续签三处共用）。
     * 顺序无关但必须成对：内存给 Vue 响应式用，localStorage 给请求拦截器
     * （api/index.js 读 token）与路由守卫（router/index.js 读两者）用。
     * 只写一半会出现「守卫认为已登录、请求却没带令牌」这类难查的错位。
     * @param {{token: string, user: object}} data 后端 LoginResponse 结构
     */
    applySession(data) {
      this.token = data.token
      this.user = data.user
      localStorage.setItem('lab_token', data.token)
      localStorage.setItem('lab_user', JSON.stringify(data.user))
    },
    /**
     * 滑动续签：用户有操作时调用（由 utils/idle.js 的活动回调触发，已节流）。
     * 仅在令牌剩余有效期不足阈值时才真正发请求，因此活跃用户不会掉线，
     * 而闲置用户不会续签——闲置超时由空闲检测负责登出。
     * 副作用：成功后整份换掉 token 与 user（后端会一并回最新用户信息）。
     * @returns {Promise<void>} 失败不抛出，调用方不需要 catch
     */
    async renewIfNeeded() {
      if (!this.token || this.renewing) return
      const remaining = tokenRemainingMs(this.token)
      /* remaining <= 0：已过期或无法解析，续签必然 401，留给拦截器统一登出；
         remaining > 阈值：还够用，不发请求，避免每个操作都打一次后端 */
      if (remaining <= 0 || remaining > RENEW_THRESHOLD_MS) return
      this.renewing = true
      try {
        this.applySession(await api.refresh())
      } catch (e) {
        /* 续签失败不打断操作：令牌到期后由 401 统一兜底 */
      } finally {
        this.renewing = false
      }
    }
  }
})
