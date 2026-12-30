# BugFlow · 禅道缺陷同步与 AI 修复闭环

项目根目录：`F:\BUGFLOW\`。目录组织与命名严格参考 `F:\WH`：后端工程为 `BF-RDPM`（对应 `WH-RDPM`），前端工程为 `cmbp-ui-admin-vue3-dev`（与参考项目同名同分层），数据库与文档分目录放置。

**闭环链路**：禅道 REST API → 本地需求与缺陷清单（按项目分模块） → Codex 通过 JSON API 抓取并创建任务 → Cursor 无头 CLI 修改代码 → 结果回传清单并人工复核。

## 一、目录结构

```
F:\BUGFLOW\
├── BF-RDPM\                        # 后端工程（对应 WH-RDPM，模块名 bf-* 对应 rdpm-*）
│   ├── pom.xml                     # 父 POM：聚合 6 个后端模块
│   ├── bf-dependencies/            # 依赖版本 BOM（对应 rdpm-dependencies）
│   ├── bf-framework/               # 通用响应、异常、配置、审计、登录鉴权（对应 rdpm-framework）
│   │   └── cn.bugflow.framework.{common,config,audit,auth}
│   ├── bf-module-bug/              # 禅道同步、项目模块、需求清单、缺陷清单
│   │   └── cn.bugflow.bug.{entity,mapper,dto,service,controller}
│   ├── bf-module-task/             # 任务编排、结果回传、Cursor 执行器
│   │   └── cn.bugflow.task.{entity,mapper,dto,service,controller}
│   ├── bf-module-system/           # 系统管理：用户/角色/菜单/部门 + 消息提醒 + 定时任务（参考 rdpm-module-system / infra 轻量重写）
│   │   └── cn.bugflow.system.{entity,mapper,dto,service,controller,job}
│   └── bf-server/                  # 启动模块与配置（对应 rdpm-server）
│       └── cn.bugflow.BugFlowApplication
├── cmbp-ui-admin-vue3-dev\         # 前端工程（与参考项目同名；Vue 3 + Vite + TS + Element Plus）
│   ├── src/
│   │   ├── api/{auth,bugflow,system}/  # 接口层，按业务模块分目录
│   │   ├── appviews/               # 应用级页面（Home 等）
│   │   ├── assets/ components/ config/ directives/ hooks/
│   │   ├── layout/                 # 布局（Layout.vue）
│   │   ├── locales/ plugins/ store/ styles/ types/ utils/
│   │   ├── views/bugflow/{bug,requirement,task,settings}/  # 业务页面按模块分层
│   │   ├── views/login/            # 登录页
│   │   └── views/system/{User,Role,Menu,Dept}View.vue  # 系统管理页面
│   ├── .env / .env.local / .env.dev / .env.prod
│   └── vite.config.ts              # 按 mode 读取环境变量（对齐参考项目写法）
├── sql/
│   └── schema.sql                  # 可移植建库脚本（任意本地 MySQL，含示例数据）
├── db/                             # 项目专用 MySQL 实例（方式 B，可选）
│   ├── my.ini                      # 端口 3307，仅监听 127.0.0.1
│   ├── data/                       # 数据目录
│   └── start-db.sh / stop-db.sh（另有 .bat 版本）
├── docs/                           # 需求说明书
├── .gitignore
└── README.md
```

模块依赖方向：`framework ← module-bug ← module-task ← server`、`framework ← module-system ← server`（单向，无循环）。跨缺陷与任务的编排控制器放在 `bf-server`。Java 包名保留 `cn.bugflow.*`，仅工程与模块目录名对齐参考项目。

**系统管理模块**（参考 `F:\WH` 的 `rdpm-module-system` 轻量重写）：未照搬 WH 的 480 个 Java 文件与 10 多个私有 starter，而是用项目现有技术栈实现等价的用户、角色、菜单、部门管理与登录鉴权，保证本机可编译可运行。所有 `/api/**` 接口除登录与任务机器人回调外均需 Bearer Token；系统管理写操作要求 admin 角色。

## 二、环境要求（已在本机确认）

| 组件 | 版本 | 说明 |
| --- | --- | --- |
| JDK | 17 | `D:\JDK17`，需设置 `JAVA_HOME` |
| Maven | 3.9.14 | `D:\apache-maven-3.9.14` |
| Node.js | 22.23.4 | npm 10.9.9 |
| MySQL | 8.0.45 | 项目专用实例在 `F:\BUGFLOW\db\data`，端口 3307 |

## 三、启动步骤

### 1. 准备数据库（两种方式任选其一）

**方式 A：用你自己本地的 MySQL 建库（推荐，脚本可移植）**

`sql/schema.sql` 是一份完整、幂等的建库脚本：自动 `CREATE DATABASE bugflow`、建 18 张表及约束（业务表 + 需求表 + 项目成员 + 系统管理 + 消息提醒 + 定时任务）、插入 3 个示例模块、6 条示例缺陷、4 条示例需求，以及 3 个角色、4 个用户、15 个菜单、3 个部门、2 个消息模板和 3 个示例定时任务，重复执行不会产生重复数据。适用 MySQL 5.7 / 8.0，任意端口。

已有旧库不想删库重建时，依次执行 `sql/patch_sys_user.sql`、`sql/patch_project_team.sql`、`sql/patch_notify_job.sql`、`sql/patch_requirement.sql` 与 `sql/patch_project_config.sql` 增量升级：前两者补齐系统管理、团队项目结构；第三者新增消息模板/消息/定时任务/调度日志 4 张表、2 个菜单、3 个示例任务并完成角色授权；第四者新增 `requirement` 需求表、「需求清单」菜单与 4 条示例需求；最后者新增项目级连接配置字段与 `project_member` 项目成员表、项目负责人 `manager` 角色、示例账号 `leader` / `admin123`（负责人默认负责订单服务项目）。另有 `sql/patch_project_repo.sql`：给项目增加代码仓库地址与默认基准分支字段，把仓库配置从「缺陷建任务」上移到「项目配置」；`sql/patch_source_type.sql`：给项目增加禅道同步维度字段（product/project），支持按项目维度拉取挂在 execution 下的 bug；`sql/patch_bug_status.sql`：给缺陷增加禅道双维度状态字段（resolve_status / confirm_status / source_status_name），列表与统计卡改以禅道状态为准。三者同样幂等，需在上述脚本之后执行。九者全幂等。全新安装直接用 `schema.sql` 即可（已含全部改动）。示例定时任务默认暂停，避免升级后立刻发送通知。首次启动后端仅会在空库时写入默认管理员 `admin` / `admin123`（登录后请尽快改密码）。

```bash
# 以本机 3306 实例为例，按提示输入你的 MySQL 密码
"/c/Program Files/MySQL/MySQL Server 8.0/bin/mysql.exe" --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p < F:/BUGFLOW/sql/schema.sql
```

> 导入脚本务必带 `--default-character-set=utf8mb4`，否则中文菜单/部门名称在有些客户端下会写入成乱码。

建完后**必须**让后端连到你这个实例——改 `BF-RDPM/bf-server/src/main/resources/application.yml` 的三行，或用环境变量覆盖（推荐后者，不改代码）：

```bash
export DB_URL='jdbc:mysql://localhost:3306/bugflow?useUnicode=true&characterEncoding=utf8&serverTimezone=UTC&allowPublicKeyRetrieval=true&useSSL=false'
export DB_USER=root
export DB_PASSWORD=你的MySQL密码
```

> 注意：端口、账号、密码必须三者与你的本地实例一致。之前 IDE 报 `Access denied ... (using password: YES)`，原因就是连接用了默认 3306 且带了错的密码，而项目脚本配的是 3307 空密码——两边不一致。用方式 A 时统一按上面三个变量设即不会再出现该错误。

**方式 B：用项目自带的 3307 专用实例**

```bash
bash /f/BUGFLOW/db/start-db.sh     # 或双击 F:\BUGFLOW\db\start-db.bat
```

账号 `root`、密码为空，只监听 `127.0.0.1`，与本机原有 3306 实例隔离。关闭用 `bash /f/BUGFLOW/db/stop-db.sh`（或 `stop-db.bat`）。此方式下后端无需改配置（默认已连 3307 空密码）。

### 2. 编译并启动后端

```bash
export JAVA_HOME=/d/JDK17
export PATH=/d/JDK17/bin:$PATH

cd /f/BUGFLOW/BF-RDPM
mvn -DskipTests clean install                       # 全模块编译并安装到本地仓库
mvn -f bf-server/pom.xml spring-boot:run            # 启动服务
```

接口根地址 `http://localhost:8080/api`，Swagger `http://localhost:8080/swagger-ui/index.html`。**数据源默认连项目专用 3307 空密码实例**；若用你自己的 3306 库，必须用 `DB_URL` / `DB_USER` / `DB_PASSWORD` 覆盖（见上一节方式 A）。在 IDE 里运行时，同样把这三个变量配到 Run Configuration 的环境变量中即可。服务端口可用 `SERVER_PORT` 覆盖（默认 8080）。

> 排错：登录时报 `Unknown column 'dept_id' in 'field list'`，说明后端连到了**尚未升级**的旧库（通常是 3307）。该实例已执行过增量脚本；两个实例数据互相独立，确认你配的 `DB_URL` 指向哪一个。

### 3. 业务功能与系统管理（需求 / 缺陷 / 登录 / 用户 / 角色 / 菜单 / 部门 / 界面设计 / 列表设计 / 消息提醒 / 定时任务）

后端首次启动在空 `sys_user` 表写入默认管理员：**账号 `admin`，密码 `admin123`**。若已执行 `sql/schema.sql` 或 `sql/patch_project_team.sql`，还会内置两个示例用户用于验证团队隔离：`dev`（研发中心，密码 `admin123`，只见订单/支付服务）、`ops`（运营中心，密码 `admin123`，只见用户中心）。前端访问 `http://localhost:5173` 会先跳登录页，登录后先进入「我的项目」，侧边栏根据 `/api/menus/my` 返回的授权菜单动态渲染；在「菜单管理」里调整目录/菜单或改角色授权后，刷新页面即可生效。Mock 模式或接口暂不可用时自动回退到静态菜单。

| 模块 | 接口前缀 | 主要接口 |
| --- | --- | --- |
| 登录鉴权 | `/api/auth` | `POST /login`、`GET /me`、`POST /logout`、`GET /theme`、`PUT /theme` 读取/保存个人界面设计 |
| 用户管理 | `/api/users` | 分页列表、`POST` 新增、`PUT /{id}` 编辑、`DELETE /{id}` 删除、`POST /{id}/reset-password` 重置为 123456、`GET /{id}/roles` 查角色绑定 |
| 角色管理 | `/api/roles` | 列表、`GET /{id}/menus` 查菜单授权、增删改（新增/编辑时带 `menuIds` 保存授权） |
| 菜单管理 | `/api/menus` | 列表、`GET /my` 当前用户可见菜单、增删改（树形，`type` 为 D 目录 / M 菜单 / B 按钮） |
| 部门管理 | `/api/depts` | 列表与增删改（树形，有子部门或已挂用户时禁止删除） |
| 外观与列表 | 前端 `/system/theme` | Tab「界面外观」：深浅色、主色/自定义、侧栏、圆角、字号、内容宽、一键预设、登录品牌；Tab「列表设计」：分页/表格样式、列显隐、高级筛选、模糊查询。个人配置写入 `sys_user.theme`；管理员可「设为组织默认」（`sys_config.org_default_theme`）。旧地址 `/system/list-design` 会跳转到本页列表 Tab |
| 消息提醒 | `/api/notify` | 我的消息（分页/未读数/最近消息/标记已读）、管理员维护消息模板、按模板给用户发送站内信；顶部铃铛显示未读数，`${key}` 占位符支持模板参数 |
| 定时任务 | `/api/jobs` | 任务增删改、启停、立即执行、下次执行时间、处理器列表、调度器同步、调度日志；内置 `zentaoSyncJob`、`pendingBugNotifyJob`、`fixTaskTimeoutJob`、`demoJob` |

鉴权规则：除 `/api/auth/login` 与任务机器人回调（`/api/tasks/next`、`/api/tasks/*/result`）外，所有接口需请求头 `Authorization: Bearer <token>`；系统管理的写操作（新增/编辑/删除/重置密码/授权）额外要求当前用户 `role=admin`。项目新增/编辑、项目凭证与成员维护要求 `role=admin` 或 `role=manager`，且负责人只能维护自己负责的项目。界面设计、列表设计属于个人偏好，任何登录用户都可通过 `PUT /api/auth/theme` 保存自己的样式；消息提醒写操作（模板维护、发送）和定时任务全部需要 admin。初始授权中普通用户可见缺陷清单、任务中心、界面设计、列表设计和消息提醒；项目负责人额外可见「系统配置」页面；定时任务仅管理员可见。

**多项目与团队隔离**：禅道同步脚本按 `project_module.zentao_product_id`（禅道产品 ID）逐个产品抓取缺陷与需求，写库时给每条记录打上 `module_id`，因此多个项目的数据在库里天然隔离。每个项目通过 `project_module.dept_id` 归属一个团队（部门）；进入系统后默认打开「我的项目」入口页，只展示当前用户所属团队的项目卡片（admin 看全部），卡片上显示缺陷总数、待修复数与需求总数，并提供「需求 / 缺陷」两个入口按钮；点击进入对应项目的需求清单或缺陷清单（URL 带 `moduleId`），页面顶部显示当前项目名并可返回项目列表。后端 `/api/modules`、`/api/modules/cards`、`/api/bugs`、`/api/requirements` 按当前用户部门过滤，并通过 `project_member` 追加「被加入为项目成员」的项目，普通用户即使手改 URL 或直接调接口也看不到其他团队的数据。项目在「系统配置 → 项目配置」中新增与编辑，用户所属部门在「系统管理 → 用户管理」设置。

**项目需求**：需求与缺陷并列为项目对象，菜单在「缺陷管理 → 需求清单」。数据来自禅道 story（`/api.php/v1/products/{id}/stories`）或页面手工新建，幂等键 `(source_system, source_story_id)` 保证重复同步不产生重复行；本地状态分为 `DRAFT / REVIEWING / DEVELOPING / TESTING / DONE`，禅道原始状态保留在 `source_status`。需求页支持按项目、状态、优先级、负责人、变更时间和关键字筛选，支持新增/编辑/删除。执行禅道同步时缺陷与需求一起拉取，完成提示会分别给出需求新增/更新数。

**缺陷统计卡（禅道双维度）**：缺陷清单顶部四张卡以**禅道真实状态**为准，分两个独立维度：**已解决 / 未解决**（`resolve_status`，依据禅道 `resolution` 是否为空）、**已确认 / 未确认**（`confirm_status`，依据禅道 `confirmed` 字段）。两维度数字可重叠，不要求合计等于总数；列表「解决/确认」列与详情同时展示这两个维度及禅道中文状态名。点击卡片写入对应维度筛选并刷新列表，再次点击取消；统计卡数字本身稳定（忽略状态维度筛选，只随项目/严重度/优先级/责任人/日期/关键词变化）。系统内部的 `fix_status`（PENDING/RESOLVED/FIXED 等）仅用于建任务、标记已解决等修复闭环流程，不再作为列表主状态。

高级筛选在缺陷清单支持：项目模块、解决状态（已解决/未解决）、确认状态（已确认/未确认）、禅道原始状态、修复状态、严重程度、优先级、责任人、变更时间区间；在需求清单支持：项目模块、需求状态、优先级、负责人、变更时间区间；在任务中心支持：任务状态、执行人、仓库、创建时间区间。各列表只显示自己支持的字段，字段的显示与顺序由「列表设计 → 高级筛选」全局控制。

**模糊查询**：所有列表页（缺陷清单、需求清单、任务中心、用户、角色、菜单、部门）顶部都有一个共用的关键字搜索框，由「列表设计 → 模糊查询」全局配置是否显示、占位提示与是否即时查询。缺陷/任务走后端多字段 LIKE（标题、步骤、责任人、状态、仓库、分支等）；用户管理走后端 `keyword`；角色/菜单/部门在本地按名称、编码等字段匹配，菜单与部门按树形保留命中节点及其祖先。

**消息提醒与定时任务**：消息提醒迁移自 WH 的站内信（模板 / 消息 / 我的消息 / 未读徽标），但去掉了会员体系与邮件短信依赖。定时任务迁移自 WH 的 `infra_job + infra_job_log` 模型，用 Spring `TaskScheduler` 替代 Quartz，仍支持 CRON（兼容 Quartz 7 段写法，自动去掉年份段）、启停、立即执行、失败重试和调度日志。任务与处理器通过 `handler_name` 解耦，新增处理器只需实现 `cn.bugflow.system.job.JobHandler` 并注册为 Spring Bean。任务执行结果会写入 `infra_job_log`，其中内置任务会调用消息提醒服务发送站内信。CRON 示例：`0 0/15 * * * ?` 表示每 15 分钟执行一次。

**项目配置与项目成员**：「系统配置 → 项目配置」新增/编辑项目时分为四个页签：基础信息（编码、名称、禅道产品 ID、负责人、描述、启用）、问题记录连接（地址、账号、密码、扩展配置 JSON）、代码仓库（仓库地址、默认基准分支）、项目成员。代码仓库是项目级配置：在缺陷清单点「建任务」时不再填写仓库/分支，弹窗只读展示所属项目配置的仓库（未配置时给出引导，负责人可点「去配置」直接跳到该项目的代码仓库页签）；后端 `POST /api/tasks` 按缺陷所属项目的 `repo/default_branch` 写入任务，忽略前端传值，因此任务保存的是创建时项目配置的快照，之后改项目配置不影响历史任务。每个项目可单独填写问题记录系统的地址/账号/密码，同步时优先使用项目自己的凭证，未填写才回退全局环境变量；缺陷与需求的原链接也会按项目地址生成可点击 URL。密码用 AES-GCM 加密落库，列表接口不返回密码，只有管理员或项目负责人可通过 `GET /api/modules/{id}/credentials` 读取解密值；编辑时留空表示不修改。加密密钥来自环境变量 `BUGFLOW_CRYPTO_SECRET`（默认 `bugflow-local-secret-change-me`，部署时务必修改；修改后旧密文无法解密）。项目成员分 `OWNER` 与 `MEMBER`：创建项目的用户自动成为负责人且不可被移除，普通成员可在自己团队的「我的项目」中看到该项目；负责人只能维护自己负责的项目，管理员可维护全部。禅道真实接入环境变量：`ZENTAO_BASE_URL`、`ZENTAO_ACCOUNT`、`ZENTAO_PASSWORD`、`ZENTAO_SYNC_ENABLED`；一次同步会同时拉取 bugs 与 stories，接口返回的 `inserted/updated` 为两者合计，`storyInserted/storyUpdated` 为其中需求数。Cursor 执行开关 `CURSOR_ENABLED`（默认关闭）。

**同步维度（关键）**：项目配置里的「同步维度」决定用哪个禅道接口——`product`（按产品，默认）走 `/products/{id}/bugs`，`project`（按项目）走 `/projects/{id}/bugs`。禅道里 bug 既可挂产品也可挂项目/执行，很多项目（如本例「科研数字化管理运营平台」）在产品维度查不到 bug、但项目维度有数百条，此时必须选「按项目」并把禅道 ID 填成**项目 ID**。判断方法：用 token 分别请求两个接口看 `total` 哪个不为 0。

**同步排错要点**：①「问题记录地址」必须填禅道**根地址**（如 `http://10.10.7.161/zentao`），不能填 `project-bug-1693.html` 之类的具体页面地址——后端会在根地址后拼 `/api.php/v1/tokens`、`/api.php/v1/products/{id}/bugs` 等接口路径；填错会得到 302 跳登录页而非 JSON。②「禅道 ID」要按同步维度填真实 ID：按产品填产品 ID、按项目填项目 ID（bug 详情页 URL 里的数字常常是项目 ID 而非产品 ID）；先用对应接口 + Token 头验证 `total`。③字段映射已兼容禅道 REST 真实返回：`pri`→优先级、`severity` 数字 1-4→致命/严重/一般/轻微、`assignedTo` 对象/账号、ISO 带 Z 的 UTC 时间与 `openedDate/lastEditedDate` 兜底、steps HTML 清洗为纯文本。④同步会遍历所有启用且配了禅道 ID 的项目，**未配置连接的项目会被跳过**（结果里的 `skippedProjects`），单个项目连接失败也不影响其它项目，错误累积在 `error` 字段；不再出现"一个项目没配导致整批同步中断"。⑤禅道需 16.5+ 才支持 REST API v1。

### 4. 启动前端

```bash
cd /f/BUGFLOW/cmbp-ui-admin-vue3-dev
npm install
npm run dev            # http://localhost:5173，自动加载 .env + .env.local
```

`npm run dev:dev` 走 dev 模式，`npm run build` 走 prod 模式构建，`npm run build:prod` 同上，`npm run ts:check` 只做类型检查。环境变量命名对齐参考项目：`VITE_PORT`（端口）、`VITE_BASE_URL`（后端地址）、`VITE_API_URL`（接口前缀）、`VITE_API_BASE`（前端 baseURL）、`VITE_USE_MOCK`（是否用内置示例数据，当前 `false` 读真实后端）。

## 四、主要接口

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| POST | `/api/auth/login` | 账号密码登录，返回 token 与用户信息 |
| GET | `/api/auth/me` | 当前登录用户 |
| POST | `/api/auth/logout` | 退出登录 |
| GET | `/api/modules` | 当前用户可见的项目列表（按部门 + 项目成员过滤） |
| GET | `/api/modules/cards` | 项目入口卡片（含缺陷总数/待修复数/需求总数） |
| POST | `/api/modules` | 新增项目（admin / manager） |
| PUT | `/api/modules/{id}` | 编辑项目与项目级连接配置（admin / 负责人） |
| GET | `/api/modules/{id}/credentials` | 读取项目连接凭证，密码解密（admin / 负责人） |
| GET | `/api/modules/{id}/members` | 项目成员列表 |
| PUT | `/api/modules/{id}/members` | 维护普通成员，负责人固定保留（admin / 负责人） |
| GET | `/api/bugs` | 缺陷清单（moduleId / fixStatus / severity / keyword / 分页） |
| GET | `/api/bugs/stats` | 缺陷统计（禅道双维度：已解决/未解决/已确认/未确认/合计，忽略状态维度筛选） |
| GET | `/api/bugs/{id}` | 缺陷详情 |
| GET | `/api/bugs/{id}/tasks` | 缺陷关联任务 |
| POST | `/api/bugs/{id}/ignore` | 标记忽略 |
| POST | `/api/bugs/{id}/resolve` | 标记已解决（进入 `RESOLVED`） |
| GET | `/api/requirements` | 需求清单（moduleId / status / priority / assignee / keyword / 分页） |
| GET | `/api/requirements/{id}` | 需求详情 |
| POST | `/api/requirements` | 新建需求 |
| PUT | `/api/requirements/{id}` | 编辑需求 |
| DELETE | `/api/requirements/{id}` | 删除需求 |
| POST | `/api/sync/run` | 手动触发禅道同步 |
| GET | `/api/sync/logs` | 最近 20 条同步日志 |
| POST | `/api/tasks` | 创建任务（幂等键必填） |
| POST | `/api/tasks/{id}/assign` | 指派任务 |
| GET | `/api/tasks/next` | 执行器领取任务 |
| GET | `/api/tasks/{id}` | 任务详情与修复结果 |
| POST | `/api/tasks/{id}/result` | 回传修复结果（幂等键必填） |
| POST | `/api/tasks/{id}/review` | 人工复核 |
| POST | `/api/tasks/{id}/rework` | 复核不通过后重新修改（新建返工任务并带复核意见） |
| GET | `/api/tasks/{id}/chat` | AI 修复对话历史（每轮改了什么、如何改） |
| POST | `/api/tasks/{id}/chat` | 对话追问：在同一 Cursor 会话中追加修改条件 |
| GET | `/api/notify/my` | 我的消息分页（`keyword/readStatus` 筛选） |
| GET | `/api/notify/my/unread-count` | 当前用户未读消息数（顶部铃铛轮询） |
| PUT | `/api/notify/my/read` | 批量标记消息为已读 |
| GET/POST | `/api/notify/templates` | 管理员查询/新增消息模板 |
| POST | `/api/notify/send` | 管理员按模板给用户发送站内信 |
| GET/POST | `/api/jobs` | 定时任务分页/新增 |
| PUT | `/api/jobs/{id}/status` | 启动或暂停任务 |
| PUT | `/api/jobs/{id}/trigger` | 立即执行一次任务 |
| GET | `/api/jobs/{id}/next-times` | 查看接下来 N 次执行时间 |
| GET | `/api/jobs/logs` | 调度日志分页（`jobId/status/keyword` 筛选） |

## 五、已实现与未实现

**已实现**：多模块后端骨架；项目负责人角色与项目级连接配置（地址/账号/密码/扩展配置）、项目成员管理、项目凭证加密存储与按项目同步；禅道 REST 客户端（bugs + stories 同步）；按 `(source_system, source_bug_id)` 与 `(source_system, source_story_id)` 唯一键的幂等同步；按项目模块分页筛选的需求清单与缺陷清单、缺陷四状态统计卡与点击筛选；任务幂等创建/指派/领取/回传/复核；审计日志；登录鉴权（`sys_user` + Bearer Token，默认账号 `admin` / `admin123`）；用户/角色/菜单/部门管理与按授权动态渲染的侧边栏；界面设计（主题模式/主色/侧边栏/尺寸/圆角）与列表设计（全局分页、表格样式、列显隐排序、高级筛选与模糊查询配置），均按账号持久化；消息提醒（模板/站内信/我的消息/未读徽标）与定时任务（CRON 调度/启停/立即执行/重试/调度日志/内置任务处理器）；前端页面与 Mock 模式；项目专用数据库。除登录与执行器领取/回传外，其余 `/api/**` 需携带登录 token。

**未实现（后续迭代）**：禅道状态回写；邮件/短信/企微告警渠道；操作日志与登录日志页面。

**安全边界**：Cursor 执行器默认关闭；代码修改必须经隔离分支 + 人工复核，不自动合并主干。

## 六、需求说明书

`docs/禅道缺陷同步与AI修复闭环系统需求说明书.docx`

---

## 七、连接本地代码仓库

在「系统配置 → 项目配置 → 代码仓库」页签中，每个项目可维护：

- **仓库地址**：远程仓库 URL，例如 `https://github.com/wangdesmond798-cloud/buglow.git`；
- **默认基准分支**：如 `main` / `master`，留空默认 `main`；
- **本地工作副本**：本机要修改代码的目录绝对路径，例如 `F:\NFProject1` 或 `F:\BUGFLOW`。**不要求是 Git 仓库**，任意本地目录都可以让 Cursor 直接改代码。

保存前可点 **测试连接**：后端会检查目录是否存在。若目录恰好是 Git 仓库，额外回显当前分支与 `origin`；若不是 Git 仓库，只确认目录存在，不影响一键修复。该检查只读取信息，不会拉取代码、切换分支或修改文件。

创建修复任务时，后端会把项目的仓库地址、基准分支和本地工作副本路径写入任务。AI 执行器（`CURSOR_ENABLED=true` 时）优先使用任务携带的本地工作副本作为工作目录，未配置时回退到全局 `ai.cursor.workspace`。执行器默认关闭，保存配置不会触发代码修改。

### 一键自动修复

缺陷列表行操作与详情抽屉均提供 **一键修复**。触发后后端按以下顺序执行：

1. 从缺陷所属项目读取本地工作副本路径；
2. 创建修复任务并指派给 `cursor-executor`；
3. 若该目录是 Git 仓库且满足建分支条件，尽力创建 `fix/bug-{缺陷ID}-{时间戳}` 工作分支；**不是 Git 仓库则跳过全部 Git 操作，直接改本地代码**；
4. 在该目录调用 Cursor 执行修复，直接修改本地工作区文件；
5. 收集变更文件、测试结论与耗时，回写修复任务和缺陷修复状态。

**Git 是可选增强，不是前置条件**：本地工作副本是不是 Git 仓库、有没有未提交改动、基准分支存不存在、任何 Git 命令失败，都只记日志、绝不阻断修复。改本地代码不依赖 Git。

启用条件（后端环境变量，重启后生效）。默认走 **bridge 模式**，复用本机 Cursor IDE 登录态，无需 CLI 单独登录或 API key：

```bash
CURSOR_ENABLED=true
CURSOR_BRIDGE_SCRIPT=D:/jieruan/buglow/tools/cursor-cli-bridge/scripts/cursor_agent.py  # 默认已填
CURSOR_PYTHON=C:/Users/zm/AppData/Local/Programs/Python/Python311/python.exe            # 默认已填
CURSOR_MODEL=auto           # Free 可用；付费账号可改 composer-2.5
CURSOR_TIMEOUT=600          # 单任务超时秒数
```

bridge 模式首次使用前需在本机准备：① 安装 Cursor CLI（`%LOCALAPPDATA%\cursor-agent\cursor-agent.cmd` 存在）；② `python -m pip install cryptography`；③ Cursor IDE 处于登录态——bridge 会从 IDE 加密存储现取现解 token 注入 `CURSOR_AUTH_TOKEN`，明文不落盘。可用 `python <bridge脚本> --check` 验证凭证（显示 `Logged in as ...` 即就绪）。

若不用 bridge，可把它留空回退直连模式：`CURSOR_BRIDGE_SCRIPT=`、`CURSOR_COMMAND=agent`（要求 CLI 本身已登录；原报错 `Cannot run program "agent"` 即因本机 PATH 无此命令且未登录）。

安全边界：不会自动 `git pull`、不会自动提交、不会自动推送。发给 Cursor 的提示词已明确禁止**任何 Git 操作**（`commit / push / pull / fetch` 及改写历史），改动只写入本地工作区并保持未提交状态。后端代码本身也不含任何 push/commit/pull/fetch 调用，远端仓库地址仅作配置保存、不参与联网。也就是说：**一键修复只动你本地工作副本的文件，GitHub 上不会有任何变化；验证通过后由你手动 commit 并 push。** 执行结果中的变更文件来自 Cursor 输出或 Git 工作区（可用时），需人工复核后再决定提交或推送。

**如何确认修复正在执行**：点击一键修复后有三个观察点——

1. **本地工作副本目录（最直接、实时）**：进入项目配置的本地目录，Cursor 改的文件在此实时变化；若目录是 Git 仓库，分支会切到 `fix/bug-{缺陷ID}-{时间戳}`，可用 `git status` 查看改动；若是普通目录则直接看文件变化；
2. **前端页面**：缺陷列表顶部出现蓝色提示条「一键修复执行中 · 已用时 N 秒」，秒数实时递增，完成后自动消失并弹出结果；
3. **后端 IDE 控制台**：阶段日志依次打印「收到一键修复请求 → 已切换工作分支 → 开始调用 Cursor CLI → 一键修复执行完毕（含耗时、测试结论、变更文件）」。

**点了没日志怎么排查**：只要请求到达后端，第一行必定打印「收到一键修复请求」；如果连这行都没有，说明后端没重启加载新代码，或前端请求没发出（检查浏览器 F12 网络面板）。如果有这行但随后中止，下一行 `WARN` 会写明原因，常见三种：

- 「AI 执行器未启用（CURSOR_ENABLED=false）」→ 后端启动前设置环境变量 `CURSOR_ENABLED=true` 并重启；
- 「项目未配置本地工作副本」→ 在项目配置 → 代码仓库页签填写本地工作副本路径；
- 「本地工作副本目录不存在」→ 路径写错，用测试连接按钮校验。

注意：IDEA 控制台里 MyBatis 的 `SELECT ...` 是 SQL 打印（`StdOutImpl`），不是一键修复的业务日志；业务日志带 `[cn.bugflow.task...]` 前缀，按上面的关键词搜索即可。

**Cursor 临时错误**：若日志出现 `Connection lost` 后 `resource_exhausted`，这是 Cursor 服务端临时限流或连接中断，不是额度真的用完（可用 `python <bridge脚本> --check` 确认账号仍登录）。此时链路会判定失败，但不会改动代码、也不会提交推送；失败后若工作副本无改动会自动切回进入前的分支，有改动则保留工作分支供人工处理。稍后重试即可。结果里的错误原因已能识别这类错误并显示可读提示。

**"改成功了却显示失败"**：Cursor 标准输出是 `{"subtype":"success","is_error":false,"result":"..."}`，其中 `result` 是完整修复说明。链路现已识别该成功标志：只要 Cursor 执行成功（代码已修改），任务即进入 **REVIEWING 待复核**，不再因"没跑测试/没找到 testPassed 字段"误判失败。测试结论由你人工验证后复核决定。修复说明取自 `result` 字段，`test_summary` 列已扩容为 `TEXT`，正常反馈不再截断。

### Orca 统筹执行（A 接法：BUGFLOW 主导业务，Orca 统筹 Agent 执行）

BUGFLOW 保留禅道同步、缺陷/需求清单、任务状态机与人工复核闭环；所有缺陷修复统一路由到 Orca，由 Orca 创建隔离 `git worktree`、按缺陷特征选定执行 Agent，随后在 Orca 工作树内以该 Agent 的无头 CLI 执行修复。两者通过 `orca` CLI 对接（Orca 是桌面 ADE，CLI 只与运行中的 Orca 运行时通信，不是 Java 内嵌库）。

> Orca 本身不提供决策模型，`--agent` 必须显式指定。因此引入 **Codex 无头决策者**（`codex exec --sandbox read-only --skip-git-repo-check -`，只读沙箱、不修改文件，经标准输入接收缺陷信息并返回 JSON 决策）：`CodexDecisionMaker` 把 `orca agent installed --json` 与控制台 `agentPool` 的交集作为可执行候选池，Codex 在池内按缺陷标题/复现步骤/模块名判断由哪个 Agent 修复，`OrcaAgentRouter.parseDecision` 校验结果后交给 Orca 创建工作树；决策者不可用或输出无效时自动降级到基于关键词的确定性规则路由。候选池默认 `cursor,codex`；`AgentQuotaGuard` 会从输出中识别额度/积分/限流耗尽，把该 Agent 冷却（默认 30 分钟，`ORCA_AGENT_COOLDOWN_MINUTES` 可调）并按候选池顺序自动切换到下一个 Agent 在同一工作树内重试，冷却状态仅存内存、重启后端即恢复。

启用步骤：

1. 执行幂等增量脚本 `sql/patch_orca_provider.sql`（新增 `ai_provider.orca` 行与 `fix_task.ai_provider` 列）、`sql/patch_orca_agent_routing.sql`（开启 `agent=auto`、`agentPool=["cursor","codex"]`、`coordinatorAgent=codex`，并把所有项目模块默认 AI 切到 `orca`）、`sql/patch_orca_chat_id.sql`（把 `fix_task.chat_id` 扩容到 `varchar(512)`，容纳 Orca 多段会话句柄以支持自动续轮与对话追问）。
2. 本机安装并启动 Orca 桌面端（orca.dev），确认 `orca status --json` 中 `runtime.reachable` 为 true；未把 CLI 注册到 PATH 时后端会自动探测安装目录自带的 `resources/bin/orca.exe`。同时把目标 Git 仓库添加到 Orca（或准备通过 `ORCA_REPO` 指定仓库选择器）。
3. 到「系统管理 → AI Provider」启用 `orca`，点「检测本机环境」确认连通；再到「系统配置 → 项目配置 → AI 与说明书」把该项目默认 AI 设为 `orca`（也可留空继续用 Cursor，按项目热切换）。
4. 后端环境变量（可选，本机路径字段优先于共享配置）：

```bash
ORCA_ENABLED=true                    # 启用 orca Provider（也可在界面开启）
ORCA_COMMAND=orca                    # Orca CLI 命令或完整路径，Windows 下 .cmd 会自动走 cmd /c
ORCA_AGENT=auto                      # auto = 按缺陷特征从候选池动态选型；填具体 ID 则固定 Agent
ORCA_AGENT_POOL=cursor,codex         # 实际可用的执行 Agent 候选池（逗号分隔，顺序即优先级；额度不足时自动切换）
ORCA_COORDINATOR_AGENT=codex         # 选型决策者：codex = codex exec 无头只读模式；none = 仅用规则路由
ORCA_COORDINATOR_COMMAND=            # 决策者 CLI 路径，留空自动按平台选择 codex.cmd / codex
ORCA_CURSOR_COMMAND=                 # cursor 无头执行 CLI，留空自动选择 cursor-agent.cmd / cursor-agent
ORCA_CODEX_COMMAND=                  # codex 无头执行 CLI，留空自动选择 codex.cmd / codex
ORCA_AGENT_COOLDOWN_MINUTES=30       # 额度耗尽后的 Agent 冷却分钟数
ORCA_REPO=                           # Orca 已登记仓库选择器，如 path:F:/BUGFLOW 或 id:<repoId>；留空则从当前 worktree 解析
ORCA_WORKTREE_PREFIX=bugflow-fix     # 自动创建的 worktree 名称前缀
ORCA_SETUP=skip                      # worktree setup 策略，默认 skip 避免额外钩子改动
ORCA_TIMEOUT=600                     # 单任务等待 Agent 完成超时（秒）
```

执行链路：`createChat` 阶段先由 `CodexDecisionMaker` 调用 Codex 无头决策者选定 Agent（失败则 `OrcaAgentRouter` 规则兜底），再调用 `orca worktree create --agent <agent> --surface terminal --setup skip --json` 创建独立工作树并把实际路径回写 `fix_task.workspace`。随后 `OrcaAgentRunner` 在该工作树目录内以所选 Agent 的无头 CLI 执行修复：`cursor` 走 `cursor-agent --trust --yolo -p --output-format stream-json --stream-partial-output`，`codex` 走 `codex exec -s workspace-write -c approval_policy=never --json -`，提示词一律经标准输入传入，避开 Windows 命令行转义与富文本截断。`CursorStream` / JSONL 事件解析把过程转成「AI 已启动、读取、修改、执行命令」可读步骤，最终 `result` 正文与真实变更文件写回对话记录，不再是终端 TUI 启动画面（实测 Orca 1.4.326 下 Cursor TUI 不回传回复、Codex TUI 被权限门挡住，故不再依赖 `terminal send/read` 回读；仅不支持无头执行的候选 Agent 才回退终端模式）。若输出命中额度/积分/限流耗尽，`AgentQuotaGuard` 冷却该 Agent 并按 `agentPool` 顺序自动切换下一个 Agent 在同一工作树内重试，全部冷却时明确报错并跳过无效自动续轮。追问与自动续轮复用同一工作树与会话句柄（`fix_task.chatId` 形如 `orca:<worktree>|<terminal>|<agent>`，兼容旧两段格式），文件快照、变更统计与「取消修改」都跟随 Orca worktree 目录。分支隔离由 Orca 负责，BUGFLOW 不再自行切换本地工作目录分支；安全边界不变：不自动提交、不自动推送，复核通过后由人工提交。

> `fix_task.ai_provider` 锁定每轮执行器，历史任务无此列时按 Cursor 处理（chatId 带 `orca:` 前缀的自动识别为 Orca）；Cursor 链路保留，可在「系统管理 → AI Provider」停用 `orca` 或把项目默认 AI 切回 `cursor` 随时回退。

### 账号隔离与 Orca 的关系（是否必须）

**Orca 本身不要求 BUGFLOW 做账号隔离**；是否需要取决于部署方式，且要区分「业务账本归属」与「执行宿主归属」两层：

| 部署方式 | 账号隔离是否必须 | 原因 |
| --- | --- | --- |
| 每人本机跑后端 + 本机 Orca，共享数据库（当前默认） | **必须保留** | Orca 是桌面 ADE，CLI 只连本机运行中的实例；`chat_id`（`orca:<worktree>|<terminal>|<agent>`）与 `fix_task.workspace` 只在创建它的那台电脑有效。跨账号访问会读到或触发他人工作树。 |
| 一台服务器集中部署后端 + 单一 Orca 实例，多人共享工作台 | **不需要按账号隔离任务** | 改为按项目权限共享任务；所有人排队进入同一 Orca 实例，由 `git worktree` 与 `WorkspaceQueue` 隔离每次修复。代价是 Cursor/Codex 订阅额度与登录态集中消耗。 |

当前代码按「本机执行归属」实现：`fix_task.user_id` 记录任务归属，`TaskService.requireOwned` 校验任务详情、留言、复核、返工、取消修改和 AI 对话（`ChatService.history/send`），`TaskProgressService.active(userId)` 只返回本人执行中的任务；`WorkspaceService` 用本机 `BUGFLOW_LOCAL_PATH` / Orca `ORCA_REPO` 指向本机执行环境。若改为共享工作台模式，需要把上述 `requireOwned` 换成项目成员权限校验，并把执行端固定到集中部署的 Orca 机器，而不是简单删掉隔离。

### 把 Orca 部署到服务器（集中式共享工作台）

**可行，但不是 Linux 容器式部署。** 按当前已验证的 Orca 1.4.326 链路，Orca 是 Windows 桌面 ADE，`orca status --json` 通过 `runtime.reachable` / `app.running` 判断运行中的本机实例；`OrcaCliExecutor`、`OrcaAgentRunner`、`CodexDecisionMaker` 都用 `ProcessBuilder` 直接拉起 `orca`、Cursor/Codex 无头 CLI，没有远程执行协议。因此服务器侧有三条硬约束：

1. **Windows Server + 常驻交互式桌面会话**：安装并启动 Orca 桌面端，保持登录会话常驻；不能用 Linux、Server Core 或把 Orca 装成 Windows 服务，RDP 断开也不要注销会话，否则 `app.running` 变 false，全员修复中断。
2. **BUGFLOW 后端与 Orca 同机、单实例**：后端在别的机器上必须另加远程执行网关；且 `TaskProgressService`（实时进度）、`AgentQuotaGuard`（额度冷却）、`WorkspaceQueue`（目录排队）都是进程内内存态，后端多实例会割裂进度、排队与冷却状态。
3. **登录态与额度集中**：Cursor/Codex 登录态与订阅额度集中在服务器账号上，全员共用一份额度；Git 仓库与 worktree 落在服务器磁盘，需为服务器账号配置 Git 凭据，`ORCA_REPO` 指向服务器仓库选择器，不再按人设置 `BUGFLOW_LOCAL_PATH`。

**代码改动清单**（当前代码仍是「本机执行归属」模式，不会自动变成共享工作台）：

| 位置 | 现状 | 集中部署时改为 |
| --- | --- | --- |
| `TaskService.requireOwned / list / byBug` | 按 `fix_task.user_id` 过滤与校验 | 按项目成员权限校验（复用项目访问检查，关联缺陷所属项目/模块） |
| `ChatService.history/send`、`TaskReviewService`、`AutoFixService.rework`、`TaskController` | 调用 `requireOwned` | 调用新的项目成员权限校验 |
| `TaskProgressService.active(userId)` | 按 `userId` 过滤内存进度 | 按项目或全局返回，共享工作台可见他人执行进度 |
| `CodexDispatchService` | 按 `currentUserId` 过滤工作区与任务 | 使用服务器固定仓库与项目范围 |
| `WorkspaceService` | 本机 `BUGFLOW_LOCAL_PATH` 覆盖 | 返回服务器固定路径，移除按人覆盖 |
| `application.yml` / 环境变量 | 默认本机工作副本 | 固定服务器仓库路径，显式设置 `ORCA_COMMAND`、`ORCA_REPO`、`ORCA_CURSOR_COMMAND`、`ORCA_CODEX_COMMAND` |

**部署顺序**：新库先按 `sql/schema.sql` 加有序补丁建表（主脚本仍缺 `ai_provider`、`fix_task.user_id`、`fix_task.ai_provider`，且 `chat_id` 只有 `varchar(64)`，须补 `patch_ai_console.sql`、`patch_local_workspace_isolation.sql`、`patch_orca_provider.sql`、`patch_orca_chat_id.sql` 及批次/派单/对话补丁，详见 `docs/功能完整性对比-DevFlow-2026-12-30.md`「新环境部署完整性问题」；不要对现用库盲目全量执行）；然后在服务器登录 Orca 与 Cursor/Codex、把 Git 仓库加入 Orca，确认 `orca status --json` 的 `runtime.reachable=true`；最后同机单实例启动后端，前端指向服务器地址并分配项目成员权限。命令行示例：

```bash
ORCA_ENABLED=true
ORCA_COMMAND="C:\Users\Administrator\AppData\Local\Programs\Orca\resources\bin\orca.exe"
ORCA_REPO="path:D:\bugflow-repo"
BUGFLOW_LOCAL_PATH="D:\bugflow-repo"
ORCA_AGENT=auto
ORCA_AGENT_POOL=cursor,codex
ORCA_COORDINATOR_AGENT=codex
ORCA_CURSOR_COMMAND=          # 服务器上 cursor-agent 完整路径
ORCA_CODEX_COMMAND=           # 服务器上 codex 完整路径
```

**收益与代价**：成员免装 Orca 与本地工作副本，进度/对话可共享，仓库与依赖一致；但全员串行经过 `WorkspaceQueue` 的同一路径排队，订阅额度集中消耗易互相抢占，Orca 会话退出即全员中断（单点故障），权限边界从「账号」转为「项目成员 + 人工复核」，因此上表的权限改造是必须项而非可选项。若服务器只能是 Linux，则不能直接复用这套 Orca 链路，需要增加 Windows 执行节点，或绕开 Orca 直接调用无头 CLI（`cursor-agent` / `codex exec`）。

### Orca 统筹分批派单（手动按钮 / 定时任务）

Codex 决策者只负责**分批决策与执行 Agent 选型**，不参与单条修复、也不复核代码；每条缺陷由 Orca 建隔离工作树，并在该工作树内以选定 Agent 的无头 CLI 完成修改。两种触发方式：

1. **手动按钮**：缺陷列表工具栏点击 **Orca 分配任务**，可填**标题关键词**（下拉直接选择标题【】内的业务模块，也可自由输入，支持多个与 `!` 排除）、按标题业务模块分批及分组层级、项目模块范围、统一验收标准、是否分配后立即执行；默认仅生成分批计划，确认后在进度抽屉点「执行待办分配」启动。
2. **定时任务**：「系统管理 → 定时任务」中新建任务，处理器选 `codexDispatchJob`，配置 CRON 后自动派单；处理器参数可留空，或填 JSON（如 `{"acceptance":"修复后补充单元测试","titleKeywords":"学协会管理,成果库","titleLevel":2}`），也可直接填纯文本验收标准。

执行链路：

1. 筛选已配置本地工作副本、且无进行中修复任务的待修复缺陷，再按**标题关键词**与项目模块取交集；
2. 从标题 `【一级模块--二级模块--三级模块】` 解析业务模块路径作为分批维度（可选完整路径或前 1/2/3 级），Codex（只读）决定分批顺序、每批缺陷与分配理由；后端校验分组归属、限制每批上限并补齐遗漏，保证不跨组混批、不漏单；
3. 派单计划由单线程队列**串行**驱动每条缺陷进入 Orca 统筹链路（Codex 决策者选定执行 Agent、Orca 建隔离工作树并派发提示词），同一时刻只修一个缺陷，避免并发写冲突；
4. 进度按批次与缺陷实时落库，进度抽屉显示每批的标题业务模块、分配理由、执行结果、变更文件，并可打开每条的 AI 对话窗口。

Codex 全程使用 `codex exec -s read-only --skip-git-repo-check`，只输出分配计划，绝不写文件、不改代码；调用异常时自动按选定维度默认分批，不阻断流程。

后端配置项（重启后生效）：

```bash
CODEX_ENABLED=true                 # 默认开启
CODEX_COMMAND=C:/Program Files/nodejs/node_global/node_modules/@openai/codex/node_modules/@openai/codex-win32-x64/vendor/x86_64-pc-windows-msvc/bin/codex.exe
CODEX_TIMEOUT=600                  # 派单规划超时秒数
CODEX_SANDBOX=read-only            # 只读沙箱，勿改成写权限
CODEX_MAX_PER_BATCH=5              # 单模块单批最多缺陷数，超出自动拆批
```

旧库需执行 `sql/patch_codex_dispatch.sql`（幂等，建 `codex_dispatch_plan` 与 `codex_dispatch_item` 两表）及 `sql/patch_codex_dispatch_title.sql`（幂等，加 `title_keywords / title_level / title_group` 三列）。

### AI 修复对话窗口（看改动、续条件）

一键修复后可在任务列表「AI 对话」、任务详情或执行中进度条打开对话窗口。窗口里按时间线能看到：

- 排队、Orca 选型、创建 worktree、调用 Agent、清理 worktree 等**完整执行步骤**（`STEP` 消息，执行中每 2 秒同步）；
- 每轮 AI **改了哪些文件**（`changedFiles`）；
- 每轮**如何修改、为什么这么改**（AI 返回的 `result` 修复说明）；
- 失败轮次的错误原因与耗时。

任务列表上方只保留「执行中 / 最新进度」摘要，不再堆叠步骤日志；改造前已结束的任务，其步骤会从 `fix_task_extra` 自动补入对话历史。

对话是**真正的多轮会话**：一键修复时后端先通过 `cursor-agent create-chat` 建一个会话（`chat_id` 存进 `fix_task`），首轮和后续轮次都用 `--resume <chatId>` 续接同一会话，Cursor 保留上下文。在输入框继续写补充要求（例如「再补一个并发测试」「校验放到 service 层」），AI 会在同一上下文里接着改本地代码，不会从头开始。

对话内容同样遵守安全边界：**只改本地工作区，禁止任何 Git 操作，不自动提交推送**。每轮消息落库到 `fix_chat_message`，刷新页面仍能看历史。

前提：`cursor-cli-bridge` 脚本已支持 `--create-chat` 与 `--resume`（本项目使用的版本已补齐）；直连模式要求 CLI 本身已登录。老项目若升级，需执行 `sql/patch_fix_chat.sql`（幂等）。

### 验证结果不对：重新修改

人工复核发现上一轮结果不对时，在缺陷详情的「关联修复任务」中点击 **重新修改**，或在任务列表点击 **重新修改**。系统处理规则：

1. 旧任务置为 `PENDING`，旧任务和旧修复结果完整保留，不覆盖历史；
2. 新建一条返工任务，自动带上「返工任务：上一轮任务 #N」和「返工原因：复核意见」；
3. 新任务沿用当前项目配置的本地工作副本，Cursor 提示词会明确要求基于当前本地目录已有改动继续修正，保留已正确的部分；
4. 新任务执行完成后再次进入 `REVIEWING` 待人工复核；
5. 全程不自动 commit、不自动 push，验证通过后仍由你手动提交和上传。

如果同一个缺陷已有其他进行中的任务，系统会阻止重复返工，避免两个 Cursor 同时改同一份本地代码。

旧库需执行全部增量脚本（均幂等）：

```bash
mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p bugflow < sql/patch_project_repo.sql
mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p bugflow < sql/patch_fix_result_text.sql
mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p bugflow < sql/patch_fix_chat.sql
mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p bugflow < sql/patch_batch_fix.sql
mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p bugflow < sql/patch_codex_dispatch.sql
mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p bugflow < sql/patch_codex_dispatch_title.sql
```

---

## 八、上传 GitHub

仓库：`https://github.com/wangdesmond798-cloud/buglow.git`（私有），本地已 `git init` 并完成首次提交，远程 `origin` 已关联，主分支 `main`。

**推送命令**（在 `F:/BUGFLOW` 下执行）：

```bash
cd F:/BUGFLOW
git push -u origin main
```

GitHub 现已不允许账号密码推送，需使用 **Personal Access Token（PAT）** 作为密码：

1. GitHub → 头像 → Settings → Developer settings → Personal access tokens → Tokens (classic) → Generate new token，勾选 `repo` 权限，生成后复制。
2. 推送时用户名填 `wangdesmond798-cloud`，密码粘贴该 token。
3. 若想免去每次输入，开启 Git Credential Manager 缓存，或用 `git config --global credential.helper manager`。

**已忽略**（见 `.gitignore`）：`target/`、`node_modules/`、`dist/`、`uploads/`（禅道截图，运行时数据）、`db/data/`、`*.log`、`.env.local`、IDE 配置等。

**安全提示**：`BF-RDPM/bf-server/src/main/resources/application.yml` 中数据库密码默认值为本地开发库密码（`${DB_PASSWORD:wyx010811}`）。仓库为私有，若日后转公开或部署到共享环境，请改为空默认值并统一用环境变量 `DB_PASSWORD` 注入；禅道账号密码本就只存环境变量/项目配置（项目配置里密码为 AES-GCM 加密存储）。
