/**
 * 读取 JWT 的过期时间，用于「有操作就续签、闲置才登出」的滑动会话。
 *
 * 只解析 payload，不做签名校验——签名校验是服务端的事，这里仅用于前端
 * 决定何时该静默续签、以及本地令牌是否已经没救了。
 *
 * 为什么前端不验签：HS256 是对称签名，校验需要和后端共享同一个密钥；
 * 把密钥打进前端包等于公开，任何人都能伪造任意身份的令牌。前端本来也无法
 * 判断令牌真伪，它只需要知道「本地这串东西还能不能拿去请求」——真正的把关
 * 在后端 JwtInterceptor（验签 + exp + tokenVersion 三重校验）。
 * 因此这里解析出的 role 之类字段只可用于展示，绝不能当权限依据。
 *
 * 被谁用：
 * - store/auth.js 的 renewIfNeeded：算剩余时间，判断要不要续签；
 * - router/index.js 的 isLoggedIn：判断本地令牌是否还值得放行。
 *
 * 令牌 payload 由后端 JwtUtil 签发：{ sub: userId, username, role, ver, iat, exp }。
 */

/* base64url → UTF-8 字符串（payload 可能含非 ASCII 字符） */
function decodeBase64Url(segment) {
  /* JWT 用的是 base64url：用 '-' 代替 '+'、'_' 代替 '/'，并去掉了末尾 '='。
     atob 只认标准 base64，所以先把两种字符还原，再补回 padding（长度补到 4 的倍数） */
  const base64 = segment.replace(/-/g, '+').replace(/_/g, '/')
  const padded = base64.padEnd(Math.ceil(base64.length / 4) * 4, '=')
  const binary = atob(padded)
  /* atob 返回的是「每字符一个字节」的 Latin-1 字符串，直接交给 JSON.parse 会让
     中文变成乱码。先按字节还原成 Uint8Array，再用 TextDecoder 按 UTF-8 解码 */
  const bytes = Uint8Array.from(binary, (ch) => ch.charCodeAt(0))
  return new TextDecoder().decode(bytes)
}

/** 返回过期时刻（毫秒时间戳）；无法解析时返回 0，调用方按「已失效」处理。 */
export function tokenExpiresAt(token) {
  /* 非法输入一律返回 0：调用方（守卫 / 续签）把 0 当作「不可用」，
     这样脏数据只会导致重新登录，而不是抛错打断导航 */
  if (!token || typeof token !== 'string') return 0
  /* JWT 是 header.payload.signature 三段，过期时间在第二段 */
  const segment = token.split('.')[1]
  if (!segment) return 0
  try {
    const payload = JSON.parse(decodeBase64Url(segment))
    /* exp 是「秒」级 UNIX 时间戳（JWT 规范），这里乘 1000 换成 JS 的毫秒 */
    const exp = Number(payload.exp)
    return Number.isFinite(exp) && exp > 0 ? exp * 1000 : 0
  } catch (e) {
    /* 结构损坏 / 非法 base64 / 非法 JSON 都走这里，统一视为不可解析 */
    return 0
  }
}

/** 剩余有效毫秒数；负数表示已过期，0 表示无法判断。 */
export function tokenRemainingMs(token) {
  const expiresAt = tokenExpiresAt(token)
  return expiresAt ? expiresAt - Date.now() : 0
}

/** 本地令牌是否可用：能解析出 exp 且尚未过期。 */
export function isTokenUsable(token) {
  const expiresAt = tokenExpiresAt(token)
  return expiresAt > Date.now()
}
