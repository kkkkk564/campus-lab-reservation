/**
 * 空闲登出：连续 timeoutMs 内没有任何用户操作时触发 onIdle。
 *
 * 同时通过 onActivity 上报「用户有操作」（已按节流后的频率回调），
 * 供调用方做滑动续签等保活动作。
 *
 * 刻意不把「页面自身的自动轮询」算作操作（大屏 30s 刷新、顶栏时钟都不算），
 * 因此只是把页面挂着不动也会在超时后要求重新登录 —— 这是按需求如此。
 *
 * 为什么需要它：JWT 只有 10 分钟有效。若没有空闲检测，活跃用户会靠续签一直在线，
 * 但离开座位的人也会一直保持登录态，不符合「离开即登出」的安全要求。
 * 反过来若只有到期登出，用户每 10 分钟就被踢一次。两者配合才是「人在就续、人走就退」。
 *
 * 使用方只有一个：layouts/MainLayout.vue —— 挂载时装配，卸载时调用返回的 stop。
 * 把监听器放在「应用外壳」而不是 App.vue，是因为登录/注册页本就不需要空闲计时。
 */
export const IDLE_TIMEOUT_MS = 10 * 60 * 1000

/* 视为「有操作」的事件；用捕获阶段监听，避免被子组件 stopPropagation 影响 */
const ACTIVITY_EVENTS = ['mousedown', 'mousemove', 'keydown', 'wheel', 'scroll', 'touchstart', 'click']

/* 节流上限：mousemove 会高频触发，避免每秒重置几十次定时器。
   实际节流间隔取 min(此值, timeoutMs/4)，保证节流窗口远小于超时阈值——
   否则当节流间隔 >= 超时阈值时，活动事件会被节流吞掉，持续操作也会被误判为空闲。 */
const MAX_THROTTLE_MS = 1000

/**
 * 装配空闲计时器。
 *
 * @param {object}   [options]
 * @param {number}   [options.timeoutMs=IDLE_TIMEOUT_MS] 多久无操作算空闲
 * @param {Function} [options.onIdle]      超时回调（调用方在这里登出 + 提示 + 跳登录页）
 * @param {Function} [options.onActivity]  有操作回调，已节流；调用方在这里做静默续签
 * @returns {Function} stop：移除全部监听并清掉定时器。组件卸载时**必须**调用，
 *          否则 window 上的 7 个监听器和未触发的 setTimeout 会一直持有闭包，
 *          反复进出应用外壳就会累积成内存泄漏（并可能对已卸载组件调用 onIdle）。
 *
 * 副作用：在 window 上注册捕获阶段事件监听 + 一个 setTimeout。
 */
export function startIdleWatch({ timeoutMs = IDLE_TIMEOUT_MS, onIdle, onActivity } = {}) {
  /* 至少 1ms，避免调用方传入极小/负数 timeoutMs 时变成 0 而导致忙等 */
  const throttleMs = Math.max(1, Math.min(MAX_THROTTLE_MS, Math.floor(timeoutMs / 4)))
  let timer = null
  /* 上次「受理」活动的时间戳，节流的判据（不用 lodash 之类，几行足够） */
  let lastReset = 0

  /* 空闲触发：先停表再回调，保证 onIdle 里即使立刻跳路由也不会残留监听 */
  function fire() {
    stop()
    if (typeof onIdle === 'function') onIdle()
  }

  /* 每个活动事件都走这里：节流窗口内的重复事件直接丢弃，窗口外的才算一次「真操作」 */
  function reset() {
    const now = Date.now()
    if (now - lastReset < throttleMs) return
    lastReset = now
    if (typeof onActivity === 'function') onActivity()
    /* 重置为「从现在起再等 timeoutMs」——计时器只认最后一次操作，而不是固定周期 */
    if (timer) clearTimeout(timer)
    timer = setTimeout(fire, timeoutMs)
  }

  /* 清理：定时器与监听必须成对回收。removeEventListener 的第三个参数（捕获阶段）
     必须与 addEventListener 完全一致，否则移除不掉，监听会一直留着 */
  function stop() {
    if (timer) {
      clearTimeout(timer)
      timer = null
    }
    ACTIVITY_EVENTS.forEach((e) => window.removeEventListener(e, reset, true))
  }

  ACTIVITY_EVENTS.forEach((e) => window.addEventListener(e, reset, true))
  /* 挂载即开始计时：用户打开页面后一直不动，同样要在 timeoutMs 后登出 */
  timer = setTimeout(fire, timeoutMs)

  return stop
}
