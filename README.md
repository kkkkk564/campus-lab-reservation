# 校园实验室资源预约与状态监控系统

基于 **Spring Boot 3 + Vue 3 前后端分离架构**的全栈项目。

课程项目整理版，面向学生和实验室管理员。学生查看实验室周表、提交预约和导师同意书，管理员审批预约、处理设备报修并查看使用统计。仓库从整理后的源码快照开始，演示数据由应用在本地生成。

**建议先看预约流程** · [学生预约页](frontend/src/views/LabsView.vue) → [预约服务](backend/src/main/java/com/campus/lab/service/ReservationService.java) → [预约数据访问](backend/src/main/java/com/campus/lab/repository/ReservationRepository.java)

同一实验室的两个请求可能同时查到空位。提交预约时，服务在事务内先锁定实验室记录，再检查时段冲突并写入预约。待审批的预约也占用时段，审批时会再次检查冲突。锁的范围是整个实验室，因此同一实验室不同日期的预约也会排队。

[快速启动](#quick-start) · [接口与配置](#api-config) · [后端测试](backend/src/test/java/com/campus/lab)

## 一、技术栈

| 端 | 技术 |
|---|---|
| 后端 | Java 17 · Spring Boot 3.2 · Spring Web / Data JPA / Validation · JWT (jjwt 0.11) · **MySQL 8**（数据库 `lab_system`，utf8mb4）· Flyway（迁移）· Caffeine（统计缓存）· springdoc-openapi（Swagger）· BCrypt |
| 前端 | Vue 3.5 · Vite 6 · Element Plus · ECharts 5 · Pinia · Vue Router · Axios |
| 通信 | REST JSON · Bearer Token · 前端 Vite 代理 `/api` → 后端 8080 |

## 二、功能模块

- **登录认证**：JWT（令牌 10 分钟，`jwt.expire-minutes` 可调）+ **滑动会话**（有操作时前端静默调 `/auth/refresh` 续签，活跃用户不会掉线；连续 10 分钟无操作则自动回到登录页）+ RBAC 双角色（学生 / 管理员），路由守卫按角色控制菜单
- **自助注册**：新用户可自行注册，系统只保留**学生**和**管理员**两种身份，自助注册一律创建学生账号（角色由服务端写死，请求里传任何 role 都不会生效）；管理员账号只能由现管理员在「用户管理」中创建。注册成功即自动登录
- **实时监控大屏**：8 项全局指标、近 14 天预约趋势、状态分布环形图、实验室使用时长排行、实验室实时状态卡片（空闲 / 使用中 / 即将开始 / 维护中 / 已关闭），30 秒自动刷新
- **实验室预约**（仅学生）：条件筛选浏览、详情抽屉（含当日时刻表）、**每张实验室卡片提供「周预约表」**（周一到周日 × 固定时段的课程表视图，绿色已批准 / 橙色待审批 / 灰色已过，可前后翻周）、预约提交（**固定时段五选一**：08:15-09:50 / 10:10-11:45 / 14:30-16:05 / 16:25-18:00 / 19:30-21:05，再叠加开放时段 / 容量 / **日期窗口（今天起 14 天内，含今天）** / 时段冲突校验；前端会把已占用或已过时间的时段置灰）；提交时**必须上传导师同意书**（图片 / Word / PDF，≤10MB），管理员可在「预约审批」中查看该附件
- **预约审批**（管理员）：通过 / 驳回（驳回必须填写原因）、审批时二次冲突检测；对**已通过但还没开始使用**的预约可「重新驳回」（撤销审批，该时段立即释放，可被其他人重新预约）
- **我的预约**：状态筛选、**未开始的预约可取消（含已通过 / 已生效的预约）**；管理员通过「预约审批」处理预约
- **设备管理**：台账 CRUD、师生报修、管理员处理修复，状态流转（正常→故障→维修中→正常）；管理员可一键查看全部故障设备清单，并将故障详情导出为 PDF
- **实验室管理**（管理员）：CRUD、开放状态切换（开放 / 维护 / 关闭）、**按实验室查看当日时刻表与周预约表**（只读，供管理员核占用情况）
- **公告通知**：置顶排序，管理员发布 / 编辑 / 删除
- **用户管理**（管理员）：CRUD、停用启用、密码重置
- **个人中心**：资料展示、修改联系方式（手机号 / 邮箱）、修改密码

## 三、目录结构

```
lab-system/
├── backend/                          # Spring Boot 后端（独立工程）
│   ├── pom.xml
│   └── src/main/java/com/campus/lab/
│       ├── LabSystemApplication.java # 启动类
│       ├── config/                   # JWT 拦截器、CORS 与拦截器注册
│       ├── common/                   # 统一响应 Result、业务异常、全局异常处理
│       ├── util/                     # JwtUtil、PasswordUtil(BCrypt，兼容旧 SHA-256)、Auths
│       ├── entity/                   # 5 个 JPA 实体
│       ├── repository/               # 5 个 Spring Data 接口
│       ├── dto/                      # 请求 / 响应记录类（Java record）
│       ├── service/                  # 业务层 + DataSeeder 种子数据
│       └── controller/               # 7 组 REST 控制器
│   └── src/main/resources/application.yml
└── frontend/                         # Vue 3 前端（独立工程）
    └── src/
        ├── api/index.js              # axios 封装 + 全部接口
        ├── store/auth.js             # Pinia 登录态
        ├── router/index.js           # 路由 + 权限守卫
        ├── layouts/MainLayout.vue    # 侧边栏主布局
        └── views/                    # 10 个页面（含监控大屏）
```

<a id='quick-start'></a>

## 四、快速启动

### 1. 数据库

```sql
CREATE DATABASE IF NOT EXISTS lab_system CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
```

默认连接 `localhost:3306`，用户名为 `root`。启动后端前，在运行进程的环境中设置 `DB_PASSWORD`（MySQL 密码）和 `JWT_SECRET`（至少 32 字节的随机密钥）。

### 2. 后端（需 JDK 17+）

```bash
# Bash 中执行，先设置当前终端的环境变量
read -rsp 'MySQL password: ' DB_PASSWORD
echo
export DB_PASSWORD
export JWT_SECRET="$(openssl rand -hex 32)"
cd backend
mvn package
java -jar target/lab-system-1.0.0.jar
# 启动于 http://localhost:8080
# 新库首次启动由 Flyway 建表，应用写入演示数据（sys_user/lab/device/reservation/announcement）
```

Windows PowerShell 可在项目根目录执行以下命令。示例每次生成新密钥，重启后需要重新登录。

```powershell
$env:DB_PASSWORD = [Net.NetworkCredential]::new('', (Read-Host 'MySQL password' -AsSecureString)).Password
$bytes = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
$env:JWT_SECRET = [Convert]::ToBase64String($bytes)
cd backend
mvn package
java -jar target/lab-system-1.0.0.jar
```

### 3. 前端（需 Node 18+）

```bash
cd frontend
npm ci
npm run dev
# 启动于 http://localhost:5173，/api 自动代理到 8080
```

### 4. 演示账号（密码均为 `123456`）

以下账号仅供本地演示。请使用新建的演示库和虚构附件。

| 账号 | 角色 | 能力 |
|---|---|---|
| admin | 管理员 | 审批、实验室 / 设备 / 公告 / 用户管理 |
| student1 ~ student8 | 学生 | 预约、报修、查看监控 |

> 除演示账号外，也可在登录页点「注册学生账号」自助注册（自助注册只会创建学生账号）。

## 五、主要 REST API（前缀 /api）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | /auth/login | 登录获取 token |
| POST | /auth/register | 自助注册（仅学生），成功即返回 token |
| POST | /auth/refresh | 滑动续签，换取新的完整有效期令牌（需带有效令牌） |
| PUT | /auth/profile | 修改本人联系方式（仅手机号 / 邮箱，不能改角色等身份信息） |
| GET | /stats/overview · /trends · /lab-usage · /status-distribution | 监控大屏数据 |
| GET | /labs · /labs/{id} · /labs/{id}/timetable?date= | 实验室列表 / 详情 / 当日时刻表 |
| GET | /labs/{id}/week?start=YYYY-MM-DD | 周预约表（start 起 7 天的 PENDING/APPROVED 预约） |
| POST | /reservations | 提交预约（冲突检测 + 导师同意书必填） |
| POST | /uploads | 上传导师同意书（multipart，字段 `file`） |
| GET | /reservations/{id}/attachment | 查看 / 下载导师同意书（本人或管理员） |
| PUT | /reservations/{id}/cancel · /{id}/review | 取消 / 审批 |
| GET | /devices · POST /devices/{id}/report · PUT /{id}/repair | 设备台账 / 报修 / 修复 |
| GET | /devices/faults/pdf | 导出故障设备报修清单 PDF（仅管理员） |
| CRUD | /labs /devices /announcements /users | 管理员维护接口 |

统一响应格式：`{ code: 0, msg: "ok", data: ... }`；未认证返回 HTTP 401。

列表分页：`/users`、`/devices`、`/announcements`、`/reservations` 支持 `page`（默认 1）与 `size`（默认 10，最大 100），返回 `{ items, total, page, size, totalPages }`；前端对应页面统一 10 条/页并接入分页器。

<a id='api-config'></a>

## 六、接口文档 / 环境变量 / 数据库迁移

- **在线接口文档（Swagger UI）**：启动后端后访问 `http://127.0.0.1:8080/swagger-ui.html`，OpenAPI JSON 在 `/v3/api-docs`
- **环境变量**（DB_PASSWORD 和 JWT_SECRET 必填，其余配置见下表）：

| 变量 | 默认值 | 说明 |
|---|---|---|
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | 本地 `lab_system` / root / 密码必填 | 数据库连接 |
| `JWT_SECRET` | 必填 | JWT 签名密钥（≥32 字节） |
| `UPLOAD_DIR` | `./data/uploads` | 导师同意书存储目录 |
| `CORS_ALLOWED_ORIGINS` | `http://127.0.0.1:5173,http://localhost:5173` | 逗号分隔 |
| `RATE_LIMIT_ENABLED` | `true` | 登录/注册/上传限流开关 |
| `RATE_LIMIT_LOGIN` / `RATE_LIMIT_REGISTER` / `RATE_LIMIT_UPLOAD` | 30 / 10 / 30 | 每分钟每 IP 上限 |
| `STATS_CACHE_SECONDS` | `30` | 大屏聚合缓存 TTL |
| `RESERVATION_MAX_ADVANCE_DAYS` | `14` | 可预约「今天起 N 天」（含今天，类似车票预售期）；前端日期选择器按 14 天实现，修改此值需同步 `LabsView.vue` 的 `MAX_ADVANCE_DAYS` |
| `FLYWAY_ENABLED` | `true` | 关闭后不再执行迁移（不建议） |

- **数据库迁移**：`backend/src/main/resources/db/migration/V1__init_schema.sql` 为基线；已有库首次启动会自动建立 baseline（不会重复建表），全新库则从 V1 建表。Hibernate 使用 `ddl-auto=validate` 只做结构校验。
- **单元测试**：`cd backend && mvn test`（覆盖密码 BCrypt/旧哈希兼容、JWT 版本、附件存储与孤儿清理等 16 个用例）。

## 七、说明

- 密码默认使用 **BCrypt**；旧数据的 SHA-256 哈希仍可登录，登录成功后会自动升级为 BCrypt
- 登录 / 注册 / 上传接口按 IP 限流（默认 30 / 10 / 30 次每分钟），超限返回 HTTP 429
- 种子数据含近 14 天历史预约，保证监控大屏的趋势图、排行、状态分布开箱即有数据
