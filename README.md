# 校园实验室资源预约与状态监控系统

基于 **Spring Boot 3 + Vue 3 前后端分离架构**的全栈项目。

学生可以查看实验室周表、提交预约和导师同意书，管理员审批预约、处理设备报修并查看使用统计。

**建议先看预约流程** · [学生预约页](frontend/src/views/LabsView.vue) → [预约服务](backend/src/main/java/com/campus/lab/service/ReservationService.java) → [预约数据访问](backend/src/main/java/com/campus/lab/repository/ReservationRepository.java)

预约使用“实验室、日期、开始时间”作为固定时段的锁键。取消、审批和提交申请按相同顺序加锁。用户可在已占用的时段上传同意书并选择候补，原申请释放后按入队顺序递补到待审批。查看[并发测试与死锁分析](backend/bench/README.md)。

[快速启动](#quick-start) · [接口与配置](#api-config) · [后端测试](backend/src/test/java/com/campus/lab)

## 一、技术栈

| 端 | 技术 |
|---|---|
| 后端 | Java 17 · Spring Boot 3.2 · Spring Web / MyBatis / Validation · JWT (jjwt 0.11) · **MySQL 8**（数据库 `lab_system`，utf8mb4）· Flyway（迁移）· Caffeine（统计缓存）· springdoc-openapi（Swagger）· BCrypt |
| 前端 | Vue 3.5 · Vite 6 · Element Plus · ECharts 5 · Pinia · Vue Router · Axios |
| 通信 | REST JSON · Bearer Token · 前端 Vite 代理 `/api` → 后端 8080 |

## 二、功能模块

- **登录认证**：JWT（令牌 10 分钟，`jwt.expire-minutes` 可调）+ **滑动会话**（有操作时前端静默调 `/auth/refresh` 续签，活跃用户不会掉线；连续 10 分钟无操作则自动回到登录页）+ RBAC 双角色（学生 / 管理员），路由守卫按角色控制菜单
- **自助注册**：新用户可自行注册，系统只保留**学生**和**管理员**两种身份，自助注册一律创建学生账号（角色由服务端写死，请求里传任何 role 都不会生效）；管理员账号只能由现管理员在「用户管理」中创建。注册成功即自动登录
- **实时监控大屏**：8 项全局指标、近 14 天预约趋势、状态分布环形图、实验室使用时长排行、实验室实时状态卡片（空闲 / 使用中 / 即将开始 / 维护中 / 已关闭），30 秒自动刷新
- **实验室预约**（学生）：按名称、设备、楼栋和容量筛选。周视图可翻周和跳转到指定日期，手机默认显示日视图，左右滑动换日。点击空闲时段预约，点击已占用的未来时段候补。需上传导师同意书（≤10 MB），支持图片、PDF 预览及 Word 下载。
- **预约审批**（管理员）：仅在预约开始前可通过申请或撤销已通过的预约。到达开始时间后，待审批申请保留在列表中，管理员仍可填写意见并驳回。驳回需填写意见，处理后自动选中下一条。
- **我的预约**：按日期、状态或关键词筛选，查看下一次已生效的预约。候补时显示当前位次，点击详情可查申请、递补和审批时间。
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
│       ├── entity/                   # 5 个 数据实体
│       ├── repository/               # 5 个 MyBatis Mapper 接口，SQL 位于 resources/mapper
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
| GET | /reservations/window | 服务端可预约日期范围与开放时段 |
| GET | /reservations | 支持日期、状态、keyword、reservationId 筛选，view=upcoming 返回即将使用的预约，view=promotions 返回递补记录 |
| POST | /reservations | 提交预约（冲突检测 + 导师同意书必填） |
| POST | /reservations/waitlist | 主动候补已占用时段，参数与提交预约相同，需上传同意书 |
| POST | /uploads | 上传导师同意书（multipart，字段 `file`） |
| GET | /reservations/{id}/attachment | 查看 / 下载导师同意书（本人或管理员） |
| PUT | /reservations/{id}/cancel · /{id}/review | 取消预约或退出候补 / 审批 |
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

- **数据库迁移**：`backend/src/main/resources/db/migration/V1__init_schema.sql` 为基线；已有库首次启动会自动建立 baseline（不会重复建表），全新库则从 V1 建表。MyBatis 使用 XML 映射 SQL，启动时由 Flyway 管理迁移版本。
- **单元测试**：`cd backend && mvn test`（覆盖审批截止时间、过期驳回、预约时段与日期窗口、密码 BCrypt/旧哈希兼容、JWT 版本、附件存储与孤儿清理等 21 个用例）。

## 七、说明

- 密码默认使用 **BCrypt**；旧数据的 SHA-256 哈希仍可登录，登录成功后会自动升级为 BCrypt
- 登录 / 注册 / 上传接口按 IP 限流（默认 30 / 10 / 30 次每分钟），超限返回 HTTP 429
- 种子数据含近 14 天历史预约，保证监控大屏的趋势图、排行、状态分布开箱即有数据

## 时段锁与自动候补

学生在预约弹窗选择标有「可候补」的时段，上传同意书，点击「加入候补」。在「我的预约」筛选「候补中」可查看申请或退出队列。管理员可在审批页查看候补记录。递补成功后需按正常流程审批。

候补位次按同一实验室、日期和开始时段内排在本人之前的有效候补数加一计算。接口仅向本人或有权限的管理员返回当前申请的位次。退队、失效或递补后列表会重新计算。递补成功时，系统在释放原时段的事务内写入 `promoted_at`。学生端可见时每 10 秒检查一次最新递补，点击通知可以打开对应的申请。

Flyway V4 新增可空列 `promoted_at`。升级前已递补的历史记录缺少原始事件时间，该字段保留为空。

- 普通提交遇到冲突会返回业务提示。候补接口只对已占用的未来时段开放。本人已占用、已在队列中时无法再次排队。
- 取消占用、驳回待审批申请或撤销未开始的审批时，在同一事务内按候补记录 id 递增的顺序检查资格。第一条合格申请转为 PENDING，其余继续等待。退出候补不会触发递补。
- 递补时检查实验室开放状态、时间和容量、账号可用性及同意书归属。失效申请转为已取消，原因写入意见栏。定时任务每分钟结束已开始时段的候补。
- 提交、审批和取消使用 READ COMMITTED。实验室配置使用共享锁，修改配置前使用排他锁。固定时段通过 reservation_slot 的复合主键独占锁定。修改跨固定时段的旧记录时回退到实验室排他锁，保留区间重叠检测。
- Flyway V2 建立时段表并回填今天及以后的有效时段。生成列唯一索引约束每个时段至多一条 PENDING 或 APPROVED。V3 限制同一用户同一时段最多一条 WAITLISTED。已有数据库升级前先备份，在停写期间检查以下查询。若有返回记录，先人工核对重复占用，再启动后端执行迁移。

```sql
SELECT lab_id, `date`, start_time, COUNT(*) AS active_count
FROM reservation
WHERE status IN ('PENDING', 'APPROVED')
GROUP BY lab_id, `date`, start_time
HAVING COUNT(*) > 1;
```
