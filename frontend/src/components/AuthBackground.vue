<template>
  <div class="auth-bg" aria-hidden="true">
    <!-- 三层叠加：画布（会动的光斑）→ 顶部柔光 → 细网格。
         顺序即层叠顺序，网格盖在最上面，保证它能在光斑上仍然可见。 -->
    <canvas ref="bgCanvas" class="auth-bg__canvas"></canvas>
    <div class="auth-bg__top"></div>
    <div class="auth-bg__grid"></div>
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'

/* 登录 / 注册页共用背景 —— 光晕玻璃
   参考 deepseek.com 的克制风格：亮色底、大面积留白、极少的颜色。
   做法：少量大尺寸模糊光斑缓慢漂移 + 一层几乎看不见的细网格 + 顶部柔光。

   动的部分只有光斑，且被限制在很低的速度与不透明度 ——
   背景负责「有呼吸感」，真正的反馈留给表单微交互（聚焦、悬浮、提交态）。

   鼠标进入后：光斑按各自深度做视差位移，并把指针位置写到根元素的
   --px / --py / --pointer 上，供卡片的跟随高光与光斑增亮使用。

   可访问性：
   - prefers-reduced-motion 时不启动动画循环，只静态渲染一帧，也不监听指针
   - 运行中系统偏好变化也能响应（监听 media query 的 change）
   - canvas 对读屏隐藏（aria-hidden），纯装饰 */

/* 使用方：App.vue（/login、/register 时挂在路由出口之外，登录↔注册切换不重建）
   与 AuthShell.vue（作为卡片的绝对定位兄弟节点铺满整页）。
   props 契约：只有 orbs（光斑数量，默认 3）；没有 emits，不需要向外抛任何事件。
   尺寸策略：半径取 max(W, H) 的比例（0.40 / 0.33 / 0.27），小窗口下也铺得满；
   位置用百分比而非像素，窗口缩放时三团光的构图关系保持不变。 */
const props = defineProps({
  /* 光斑数量：3 个足够形成层次，再多会显得脏 */
  orbs: { type: Number, default: 3 }
})

const bgCanvas = ref(null)
let cleanup = null

function setup() {
  const el = bgCanvas.value
  if (!el) return
  const ctx = el.getContext('2d')
  const root = el.parentElement
  const mq = window.matchMedia('(prefers-reduced-motion: reduce)')

  let W = 0
  let H = 0
  let raf = 0
  let running = false
  let last = 0
  let t = 0

  /* 调色板：品牌蓝为主，配一点青与更浅的蓝拉开层次 */
  const PALETTE = ['87, 134, 254', '115, 163, 210', '77, 107, 254']
  const orbs = []

  /* 缓慢漂移：两个不同频率的正弦叠加，避免看出明显的来回摆动 */
  function moveOrbs(dt) {
    t += dt
    for (const o of orbs) {
      o.x = o.bx + Math.sin(t * o.sx + o.px) * o.ax + Math.sin(t * o.sx * 0.43 + 2.1) * o.ax * 0.45
      o.y = o.by + Math.cos(t * o.sy + o.py) * o.ay + Math.cos(t * o.sy * 0.37 + 1.3) * o.ay * 0.45
    }
  }

  /**
   * 按当前光斑坐标重绘一整帧（先清空再逐个画）。
   * 只做「位置 + 渐变内 alpha 常量」的变化，不做透明度过渡/关键帧动画 ——
   * 一旦动画被打断（组件销毁、路由切换、标签页隐藏），停在半透明态就会出现
   * 「背景还在、内容像消失了」的错觉，所以透明度只作静态值使用。
   * @param {number} px 归一化指针 X（0~1，0.5 表示居中）
   * @param {number} py 归一化指针 Y（0~1）
   * @param {number} glow 0/1：指针在场时整体提亮 24%，制造「被照亮」的反馈
   */
  function render(px, py, glow) {
    ctx.clearRect(0, 0, W, H)
    for (const o of orbs) {
      // 指针视差：越大的光斑位移越小，形成前后景深
      const ox = o.x + (px - 0.5) * o.depth * 26
      const oy = o.y + (py - 0.5) * o.depth * 26
      const g = ctx.createRadialGradient(ox, oy, o.r * 0.06, ox, oy, o.r)
      g.addColorStop(0, `rgba(${o.rgb}, ${(o.a * (1 + glow * 0.24)).toFixed(3)})`)
      g.addColorStop(0.55, `rgba(${o.rgb}, ${(o.a * 0.34).toFixed(3)})`)
      g.addColorStop(1, `rgba(${o.rgb}, 0)`)
      ctx.fillStyle = g
      ctx.beginPath()
      ctx.arc(ox, oy, o.r, 0, Math.PI * 2)
      ctx.fill()
    }
  }

  /**
   * 重新测量画布并重建光斑列表。
   * 调用时机：首次挂载、窗口 resize、prefers-reduced-motion 变化（后者会换成静态构图）。
   * 副作用：改写 canvas 的 width/height（会清空像素），重置 ctx 变换，并立即渲染一帧。
   */
  function layout() {
    const dpr = Math.min(window.devicePixelRatio || 1, 2)
    W = el.clientWidth
    H = el.clientHeight
    el.width = Math.max(1, Math.round(W * dpr))
    el.height = Math.max(1, Math.round(H * dpr))
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0)

    orbs.length = 0
    const base = Math.max(W, H)
    for (let i = 0; i < props.orbs; i++) {
      orbs.push({
        rgb: PALETTE[i % PALETTE.length],
        /* 位置用相对值，窗口尺寸变化时光斑构图保持稳定 */
        bx: W * (i === 0 ? 0.24 : i === 1 ? 0.79 : 0.55),
        by: H * (i === 0 ? 0.3 : i === 1 ? 0.68 : 0.12),
        x: 0,
        y: 0,
        r: base * (i === 0 ? 0.4 : i === 1 ? 0.33 : 0.27),
        a: i === 1 ? 0.15 : 0.13,
        depth: i === 1 ? 0.45 : 1,
        ax: base * 0.045,
        ay: base * 0.035,
        sx: 0.14 + i * 0.05,
        sy: 0.11 + i * 0.04,
        px: i * 1.7,
        py: i * 2.3
      })
    }
    moveOrbs(0)
    render(0.5, 0.5, 0)
  }

  /**
   * 动画循环本体：每帧推进时间 → 移动光斑 → 重绘，然后预约下一帧。
   * dt 上限 0.05s：标签页切后台再回来时性能计时会跳很大一截，
   * 不夹住会让光斑瞬移一段距离（看起来像突然闪一下）。
   */
  function frame(now) {
    if (!running) return
    const dt = Math.min((now - last) / 1000, 0.05)
    last = now
    moveOrbs(dt)
    render(pointer.x, pointer.y, pointer.glowing ? 1 : 0)
    raf = requestAnimationFrame(frame)
  }

  /** 启动/恢复动画循环：running 置位后立刻排一帧，并记下起始时间戳（防止首帧 dt 巨大） */
  function start() {
    if (running) return
    running = true
    last = performance.now()
    raf = requestAnimationFrame(frame)
  }

  /** 停止动画循环：先关标志位让 frame 自己不再续帧，再撤销已排队的那一帧 */
  function stop() {
    running = false
    cancelAnimationFrame(raf)
  }

  /* ---------------- 指针交互 ---------------- */

  /* 指针状态：x/y 是当前渲染值，tx/ty 是鼠标真实目标值，两者之间用缓动逼近；
     glowing 表示指针是否还在页面内（离开后光斑回到中性亮度）。 */
  const pointer = { x: 0.5, y: 0.5, tx: 0.5, ty: 0.5, glowing: false }

  function writeVars() {
    root.style.setProperty('--px', `${(pointer.x * 100).toFixed(2)}%`)
    root.style.setProperty('--py', `${(pointer.y * 100).toFixed(2)}%`)
    root.style.setProperty('--pointer', pointer.glowing ? '1' : '0')
  }

  /* 指针位置按帧缓动逼近目标值（写进 CSS 变量），比直接跟随更有"重量感" */
  function follow() {
    if (!running) return
    const dx = pointer.tx - pointer.x
    const dy = pointer.ty - pointer.y
    pointer.x += dx * 0.075
    pointer.y += dy * 0.075
    writeVars()
    followRaf = requestAnimationFrame(follow)
  }
  let followRaf = 0

  /**
   * 指针移动：换算成相对 canvas 的 0~1 坐标写入 tx/ty（不直接改 x/y）。
   * 副作用：更新 CSS 变量 --px/--py（卡片高光用）；首帧时顺带启动缓动循环。
   * r.width/r.height 为 0 时直接返回 —— 隐藏容器里做除法会得到 Infinity/NaN。
   */
  function onMove(e) {
    const r = el.getBoundingClientRect()
    if (!r.width || !r.height) return
    pointer.tx = (e.clientX - r.left) / r.width
    pointer.ty = (e.clientY - r.top) / r.height
    pointer.glowing = true
    writeVars()
    if (!followRaf) followRaf = requestAnimationFrame(follow)
  }

  /** 指针离开文档：目标值归中、关掉增亮，缓动循环会把视差平滑地收回去 */
  function onLeave() {
    pointer.glowing = false
    pointer.tx = 0.5
    pointer.ty = 0.5
    writeVars()
    if (!followRaf) followRaf = requestAnimationFrame(follow)
  }

  /* ---------------- 生命周期 ---------------- */

  function onResize() {
    layout()
  }

  /**
   * 按当前的无障碍偏好决定「动」还是「静」：
   * reduce 时停掉 rAF 只静态画一帧（GLOW 也归 0），否则启动循环。
   * 系统偏好可能运行中被改，所以它会被 onMotionChange 反复调用。
   */
  function applyMotion() {
    if (mq.matches) {
      stop()
      /* 静态一帧即可，不监听指针 */
      render(0.5, 0.5, 0)
    } else {
      start()
    }
  }

  /** matchMedia 的 change 回调（运行中切换「减少动效」也会生效）：先重排，再决定启停 */
  function onMotionChange() {
    layout()
    applyMotion()
  }

  /* 初始化顺序很重要：先 layout（量尺寸、建光斑、画静态一帧），
     再由 applyMotion 决定是否接管为逐帧动画 —— 顺序反了首帧会是空画布。 */
  layout()
  applyMotion()

  /* pointermove 用 passive，避免每帧都让浏览器等待滚动监听是否 preventDefault；
     pointerleave 挂在 document 上：鼠标从任意方向离开窗口都能收回视差，
     只挂 canvas 的话（canvas 有 pointer-events: none）根本收不到事件。 */
  window.addEventListener('resize', onResize)
  window.addEventListener('pointermove', onMove, { passive: true })
  document.addEventListener('pointerleave', onLeave)
  if (mq.addEventListener) mq.addEventListener('change', onMotionChange)

  /* 返回拆解函数：由 onBeforeUnmount 调用。rAF 与事件监听都是全局资源，
     不在这里撤销的话，组件卸载后仍会持续跑（跟随高光的 follow 循环尤其明显）。 */
  return () => {
    stop()
    cancelAnimationFrame(followRaf)
    window.removeEventListener('resize', onResize)
    window.removeEventListener('pointermove', onMove)
    document.removeEventListener('pointerleave', onLeave)
    if (mq.removeEventListener) mq.removeEventListener('change', onMotionChange)
  }
}

onMounted(() => {
  cleanup = setup()
})

onBeforeUnmount(() => {
  if (cleanup) cleanup()
  cleanup = null
})
</script>

<style scoped>
/* 背景铺满整个未登录页面（父级 .auth-flow 需 position: relative） */
/* 两个硬约束：pointer-events: none 让整层"可穿透"，否则它盖住页面后表单就点不到；
   overflow: hidden 兜住漂到画布外的那一圈光晕，避免撑出滚动条。 */
.auth-bg {
  position: absolute;
  inset: 0;
  z-index: 0;
  overflow: hidden;
  pointer-events: none;
  background: #f7f9fd;
}

/* 模糊交给 CSS 做一层而不是在 canvas 里逐光斑 shadowBlur：一次合成比每帧多次
   高斯计算便宜得多，光斑数量增加时开销几乎不变 */
.auth-bg__canvas {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  /* 光斑本身已经很柔，再补一层模糊让边缘彻底化开 */
  filter: blur(26px);
}

/* 顶部柔光：让页面重心略微上移，卡片落在更亮的位置上 */
.auth-bg__top {
  position: absolute;
  inset: 0;
  background:
    radial-gradient(1100px 520px at 50% -8%, rgba(87, 134, 254, 0.13), transparent 66%),
    linear-gradient(180deg, rgba(255, 255, 255, 0.75), transparent 30%);
}

/* 细网格：几乎看不见，只负责给大面积留白一点质感 */
.auth-bg__grid {
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(rgba(30, 35, 44, 0.028) 1px, transparent 1px),
    linear-gradient(90deg, rgba(30, 35, 44, 0.028) 1px, transparent 1px);
  background-size: 52px 52px;
  -webkit-mask-image: radial-gradient(ellipse 78% 66% at 50% 42%, #000 12%, transparent 78%);
  mask-image: radial-gradient(ellipse 78% 66% at 50% 42%, #000 12%, transparent 78%);
}
</style>
