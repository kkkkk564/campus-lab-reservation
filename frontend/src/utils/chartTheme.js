/* ============================================================
   图表配色与网格样式 —— ECharts 的唯一取色来源

   为什么需要这个文件：
   ECharts 是 canvas 渲染，**读不到 CSS 变量**（--el-color-primary 在
   canvas 里无效）。之前大屏把 '#1e3a5f' 直接写在 setOption 里，导致
   换主题时样式表变了、图表颜色纹丝不动。这里把所有图表用色集中一处，
   和 assets/styles.css 的 token 一一对应，改主题只需改这两个文件。

   品牌色分工（与登录页保持一致）：
   - brand  #4285f4  图表主数据色（柱、条、折线），比按钮蓝再深一点，
                     保证在浅蓝背景与白色卡片上都有足够对比度
   - brandBright #5786fe  高亮 / 次要数据 / 标记点
   - brandSoft  #e6ecff  数据底色块（如表格里的进度底）
   ============================================================ */

export const brand = {
  /* 主数据色：柱状图、排行条、折线 */
  main: '#4285f4',
  /* 与登录页主色一致的高亮色 */
  bright: '#5786fe',
  /* 主数据色的浅色变体：面积图渐变收尾、次级序列 */
  soft: '#e6ecff',
  /* 需要与主数据色区分开时的搭档色（青系，取自登录页光斑） */
  accent: '#3fb6c9'
}

/* 中性灰阶：坐标轴、网格线、提示框 */
export const ink = {
  text: '#5b6472',
  muted: '#98a1b0',
  axisLine: '#e4e8f0',
  splitLine: '#eef1f7',
  tooltipBg: 'rgba(30, 35, 44, 0.92)'
}

/* 语义色：与 styles.css 的 EP 语义色保持一致（高饱和，登录页同款） */
export const semantic = {
  success: '#34a853',
  warning: '#f9ab00',
  danger: '#ea4335',
  info: '#94a3b8'
}

/* 预约状态 -> 环形图配色。
   已完成为中性灰（历史数据，不抢眼），进行中的状态用语义色。

   key 是**中文文案**而不是 PENDING/APPROVED 枚举：后端 /stats/status-distribution
   返回的 status 已经是翻译好的中文（见 StatusCount），前端直接当图例用。
   代价是后端改了中文措辞这里会静默落到 statusColor 的兜底品牌色，改文案时需同步这张表。 */
export const STATUS_COLORS = {
  已完成: semantic.info,
  已生效: semantic.success,
  待审批: semantic.warning,
  已驳回: semantic.danger,
  候补中: '#9283e7',
  已取消: '#dfe4f2'
}

/**
 * 取预约状态对应的颜色。
 * @param {string} name 中文状态名（已完成 / 已生效 / 待审批 / 已驳回 / 已取消 / 候补中）
 * @returns {string} 十六进制色值；未知状态（含后端新增状态未登记）退回品牌主色
 */
export function statusColor(name) {
  return STATUS_COLORS[name] || brand.main
}

/* 实验室实时状态 -> 文字色（与各页面 .st-* 类保持一致）。
   这里的状态是「此刻这间实验室能不能用」，与预约状态是两套不同的枚举，不要混用。 */
export const LAB_STATUS_TEXT = {
  空闲: semantic.success,
  使用中: semantic.danger,
  即将开始: semantic.warning,
  维护中: '#7c8aa5',
  已关闭: '#5b6472'
}

/* 实验室状态卡片的底色与描边（比纯白卡片多一层极淡的状态染色，
   这样扫一眼就能分辨"使用中/即将开始"，而不必读文字） */
export const LAB_STATUS_SURFACE = {
  空闲: { bg: 'rgba(18, 183, 106, 0.05)', border: 'rgba(18, 183, 106, 0.20)' },
  使用中: { bg: 'rgba(244, 63, 94, 0.06)', border: 'rgba(244, 63, 94, 0.22)' },
  即将开始: { bg: 'rgba(245, 158, 11, 0.07)', border: 'rgba(245, 158, 11, 0.24)' },
  维护中: { bg: 'rgba(124, 138, 165, 0.07)', border: 'rgba(124, 138, 165, 0.22)' },
  已关闭: { bg: 'rgba(91, 100, 114, 0.06)', border: 'rgba(91, 100, 114, 0.18)' }
}

/**
 * 实验室状态文字色。
 * @param {string} status 后端返回的中文状态：空闲 / 使用中 / 即将开始 / 维护中 / 已关闭
 * @returns {string} 色值；未登记的状态按「空闲」的绿色处理（宁可显示得乐观，也不留黑白）
 */
export function labStatusText(status) {
  return LAB_STATUS_TEXT[status] || semantic.success
}

/**
 * 实验室卡片的底色与描边（成对返回，调用方同时用于 background 与 borderColor）。
 * @param {string} status 同上
 * @returns {{bg: string, border: string}} 半透明 rgba，保证叠在卡片白底上仍可读
 */
export function labStatusSurface(status) {
  return LAB_STATUS_SURFACE[status] || LAB_STATUS_SURFACE['空闲']
}

/* 大屏统计卡片的图标点缀色：只有真实状态语义才上色，普通指标用品牌色 */
export const STAT_ICON = {
  neutral: brand.main,
  success: semantic.success,
  warning: semantic.warning,
  danger: semantic.danger
}

/* 统一的坐标轴 / 网格配置，避免每个图各写一套。
   返回的对象故意不区分 x/y：柱状图给 xAxis.axisLine、折线图给 yAxis.splitLine，
   调用方按需 Object.assign 取值（见 MonitorView 的三个 render 函数）。
   注意：每次调用都返回新对象，ECharts 会按引用判断是否重绘，缓存起来会导致主题不生效。 */
export function axisStyle() {
  return {
    axisLine: { lineStyle: { color: ink.axisLine } },
    /* 刻度短线在大屏这种信息密集的界面上只会添乱，统一关掉 */
    axisTick: { show: false },
    axisLabel: { color: ink.text },
    splitLine: { lineStyle: { color: ink.splitLine } }
  }
}

/* 统一的 tooltip 外观。
   入参用于覆盖默认项（如 trigger / formatter），做的是浅合并：
   二级字段（textStyle 等）不会被深合并，需要改文字颜色时请显式传完整的 textStyle。 */
export function tooltipStyle(extra) {
  return Object.assign(
    {
      backgroundColor: ink.tooltipBg,
      /* 深色提示框自带圆角阴影，再加描边会显脏 */
      borderWidth: 0,
      padding: [8, 12],
      textStyle: { color: '#fff', fontSize: 12 },
      extraCssText: 'border-radius:10px;box-shadow:0 10px 28px -10px rgba(24,44,96,.45);'
    },
    extra || {}
  )
}

/* 统一的图例外观。itemWidth/itemHeight 调小是因为默认方块在大屏上过于抢眼；
   icon 用 roundRect 与卡片圆角语言一致。入参同样用于覆盖方向、位置等。 */
export function legendStyle(extra) {
  return Object.assign(
    { itemWidth: 10, itemHeight: 10, icon: 'roundRect', textStyle: { color: ink.text, fontSize: 12 } },
    extra || {}
  )
}
