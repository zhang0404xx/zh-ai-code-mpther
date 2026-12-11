# 项目讲解：从一次请求到 AI 生成代码的完整链路

> 本文件用一条业务主线串起项目**现有**功能，适合讲解、复盘与新人上手。
> 类的字段、配置项、依赖版本等细节以 [file-class-reference.md](file-class-reference.md) 为准，踩坑原因见 [pitfalls.md](pitfalls.md)。
> **维护约定**：与 [changelog.md](changelog.md) / [file-class-reference.md](file-class-reference.md) / [pitfalls.md](pitfalls.md) 同步维护，**有新增才更新，没有新增不更新**（也不改「最后更新」日期）。
> - 需要更新：新增 / 变更接口端点、新业务链路或主线环节打通（如 5.2 中的项）、鉴权规则变化、新增支撑能力、第七节问题被修复或新发现
> - 不更新：仅类内部细节、依赖版本、配置项微调、纯排错记录——这些只改其他三份文档
>
> 最后更新：2026-12-11（Vue 批量写入与 80 条记忆；实测 4 轮完成 15 文件，构建 / 部署仍未实现）

## 一、一句话说明

`zh-ai-code-mpther` 是一个 **AI 零代码应用生成平台** 的后端：用户注册登录后，用自然语言描述需求，由大模型生成 HTML / 多文件网站代码；Vue 工程走**工具模式**（模型优先调 `writeCodeFiles` 每批 3～5 文件，尾批不足 3 用 `writeCodeFile`，仅支持流式入口，同步入口显式拒绝），产物**暂未支持构建与部署**。
目前已完成「用户体系 + 权限 + 统一请求处理 + 应用管理 + 封面图片上传 + AI 代码生成 + 对话历史」，**AI 能力已接入应用 SSE 接口**（见第五节）；部署 HTTP 入口、部署服务与静态访问已接通。历史既用于恢复展示与管理员监管，也会在 AI 实例缓存未命中时回灌为模型上下文。

| 维度 | 现状 |
|---|---|
| 技术栈 | JDK 21、Spring Boot 4.1.2、MyBatis-Flex 1.11.8、MySQL、LangChain4j 1.23.0（DeepSeek）、Knife4j |
| 访问入口 | `http://localhost:8123/api`，接口文档 `http://localhost:8123/api/doc.html` |
| 数据库 | `zh_ai_code_mother`，三张表 `user` / `app` / `chat_history`（`sql/create_table.sql`，列名驼峰） |
| 配置 | `application.yml`（`spring.profiles.active: local`）+ `application-local.yml`（DeepSeek 与 Redis 本地配置，不入库） |

## 二、分层结构

```
浏览器 / Knife4j
   │  HTTP（携带 JSESSIONID Cookie）
   ▼
┌──────────────────────────── 横切层 ────────────────────────────┐
│ CorsFilter（最高优先级）→ DispatcherServlet → 参数绑定/校验     │
│ ControllerLogAspect @Order(1) → AuthCheckAspect @Order(2)       │
│ GlobalExceptionHandler（异常 → Result）                          │
└─────────────────────────────────────────────────────────────────┘
   ▼
controller/   接收参数、调用 Service、包装 Result
   ▼
service/      业务校验、密码加密、Session 登录态、实体 → VO 脱敏
   ▼
mapper/       MyBatis-Flex BaseMapper（自动逻辑删除 isDelete）
   ▼
MySQL zh_ai_code_mother

ai/           AiCodeGeneratorService（LangChain4j 代理）→ DeepSeek API
```

| 层 | 关键类 | 一句话职责 |
|---|---|---|
| 横切 | `CorsConfig` | 所有响应（含 404 / 异常）都带 CORS 头 |
| 横切 | `ControllerLogAspect` | 记录 URI、参数（密码脱敏）、返回值、耗时 |
| 横切 | `AuthCheck` + `AuthCheckAspect` | 注解式登录 / 角色校验 |
| 横切 | `GlobalExceptionHandler` + `ErrorCode` + `BizException` + `ThrowUtils` | 异常统一转为 `Result` |
| 公共 | `Result` / `PageQuery` / `PageResult` / `DeleteRequest` | 统一响应、分页、删除入参 |
| 业务 | `UserController` → `UserServiceImpl` → `UserMapper` | 注册、登录、登录态、注销、用户查询 |
| 业务 | `AppController` → `AppServiceImpl` → `AppMapper` | 应用创建、封面更新、归属校验、精选 / 我的 / 管理员分页、`AppVo` 附带创建者 |
| 文件 | `FileController` → `FileUploadService` | 校验并保存图片，提供公开 URL，调用方赋给应用 `cover` |
| 历史 | `ChatHistoryController` → `ChatHistoryServiceImpl` → `ChatHistoryMapper` | 受控游标加载与监管分页；生成时自动记录消息，删除应用时关联清理 |
| AI | `AiCodeGeneratorServiceFactory` → `AiCodeGeneratorService` → `HtmlCodeResult` / `MultiFileCodeResult` | 调 DeepSeek 生成代码，结果解析为 POJO；工厂已接入 `chatMemoryProvider`，按 `appId` 隔离对话记忆，并 `.tools(...)` 挂载文件写入工具；缓存 key 为复合 key，标准代理与推理模型代理并存 |
| AI | `AiCodeGeneratorService` → `ai/tools/CodeFileWriteTool` | 模型以 function calling 直接写文件：`appId` 由 `@ToolMemoryId` 从记忆 id 注入（不进 schema、不可伪造），仅允许写 `tmp/code_output/{bizType}_{appId}/`，单文件返回相对路径，批量逐项返回成功 / 失败结果，部分失败不回滚；Vue 提示词声明 `writeCodeFiles` / `writeCodeFile`，要求清单化与全部成功即停止 |
| AI | `AiCodeGeneratorFacade` → `CodeFileSaver` / 工具校验 | 门面按 `CodeGenTypeEnum.OutputMode` 分派落盘：`PARSER` 解析回复文本后保存，`TOOL` 只校验目录是否真有产物；落盘失败报为流错误，不再静默成 200 |
| 工具 | `MyBatisFlexGenerator` | 按表生成 entity / mapper / service / controller 骨架 |

## 三、通用请求链路（所有接口都会经过）

以「普通用户访问 `GET /api/user/get/vo/{id}`」为例：

```mermaid
sequenceDiagram
    participant C as 客户端
    participant F as CorsFilter
    participant D as DispatcherServlet
    participant L as ControllerLogAspect
    participant A as AuthCheckAspect
    participant Ctl as UserController
    participant S as UserServiceImpl
    participant DB as MySQL
    participant H as GlobalExceptionHandler

    C->>F: GET /api/user/get/vo/1 (Cookie: JSESSIONID)
    F->>D: 追加 CORS 头后放行
    D->>L: 参数绑定完成，调用 Controller 代理
    L->>A: 记录开始时间
    A->>S: getLoginUser(request)
    S->>DB: Session 取 id → selectById
    A->>A: 角色等级 >= mustRole ?
    A->>Ctl: proceed()
    Ctl->>S: getById / getUserVo
    S->>DB: select ... where isDelete = 0
    Ctl-->>L: Result.ok(UserVo)
    L-->>C: info 日志 + JSON 响应
    Note over A,H: 任一步抛 BizException → 切面 warn 日志 → GlobalExceptionHandler → Result.fail
```

| 步骤 | 位置 | 做什么 | 失败时 |
|---|---|---|---|
| 1 | `CorsFilter` | 按 `zh.cors.*` 写 CORS 响应头；预检 `OPTIONS` 直接返回 | — |
| 2 | `DispatcherServlet` | 路由到 Controller，绑定并校验参数（`@Valid`） | 校验失败 → `40000`，此时**未进入切面**，无切面日志 |
| 3 | `ControllerLogAspect` | 最外层环绕，记录 `[GET /api/...] 类#方法 \| 参数 \| 返回 \| 耗时` | 记录 `warn` 后原样抛出 |
| 4 | `AuthCheckAspect` | 仅对标注 `@AuthCheck` 的方法 / 类生效：取登录用户 → 比较角色等级 | 未登录 `40100`；权限不足 `40300` |
| 5 | Controller | 参数兜底校验（`ThrowUtils.throwIf`），调用 Service，返回 `Result.ok(...)` | 抛 `BizException` |
| 6 | Service | 业务规则、加密、Session、VO 转换 | 抛 `BizException` |
| 7 | Mapper | MyBatis-Flex 生成 SQL，自动追加 `isDelete = 0` | 底层异常 → 兜底 `50000` |
| 8 | 响应 | Jackson 3 序列化为 `{code, message, data, success}` | — |
| 异常 | `GlobalExceptionHandler` | 按异常类型取 `ErrorCode`，生成 `Result.fail(...)` | 兜底分支只返回通用文案，堆栈进日志 |

**响应约定**：成功 HTTP 200 + `code: 0`；失败当前**一律 HTTP 400**，具体原因看 `code`（`ErrorCode` 为 5 位码，`HttpStatus.resolve` 反查不到，见 pitfalls P-16）。

## 四、业务主线：注册 → 登录 → 鉴权访问 → 注销

### 4.1 用户注册 `POST /api/user/register`

请求体 `UserRegisterRequest`：`{"userAccount","userPassword","checkPassword"}`，无需登录。

| 序号 | 位置 | 处理 | 失败返回 |
|---|---|---|---|
| 1 | `UserController#register` | 请求体为 null 拦截 | `40000 用户信息不能为空` |
| 2 | `UserServiceImpl#register` | 三个参数非空 | `40000 参数为空` |
| 3 | 同上 | 两次密码一致 | `40000 两次密码不一致` |
| 4 | 同上 | 密码 8~16 位、账号 4~16 位 | `40000` |
| 5 | 同上 | `QueryWrapper.eq(User::getUserAccount, ...)` 查重（用 Lambda 取列名，避免 P-22） | `11001 用户名已存在` |
| 6 | `encryptPassword` | `MD5(密码 + 固定盐 "zhang")` | — |
| 7 | 同上 | 默认 `userName = userAccount`、`userRole = "user"`，`save`；主键由雪花算法生成 | `50000 注册失败` |
| 8 | 返回 | `Result<Long>`，`data` 为新用户 id | — |

### 4.2 用户登录 `POST /api/user/login`

请求体同注册（只用 `userAccount` / `userPassword`）。

| 序号 | 处理 | 失败返回 |
|---|---|---|
| 1 | 参数非空、长度校验 | `40000` |
| 2 | 密码按注册时同样规则加密 | — |
| 3 | 按「账号 + 密文」查一条用户（已逻辑删除的用户查不到） | `11002 用户不存在`（账号不存在与密码错误都走这里） |
| 4 | `request.getSession().setAttribute("user_login", user)`，Tomcat 下发 `JSESSIONID` Cookie | — |
| 5 | `loginUserVo(user)` 脱敏后返回 `Result<LonginUserVo>`（不含密码、`isDelete`） | — |

**登录态的本质**：服务端 Session 中保存 `User` 实体，客户端只持有 `JSESSIONID`。后续请求带上 Cookie 即视为已登录。

### 4.3 获取当前登录用户 `GET /api/user/get/login`

`UserServiceImpl#getLoginUser` 是**全项目共用的登录态入口**（`AuthCheckAspect` 也调它）：

1. 从 Session 取 `user_login`，为空或无 id → `40100 用户未登录`
2. 按 id **重新查库**（不直接信任 Session 中的旧数据）→ 查不到同样 `40100`
3. 返回最新 `User` 实体；Controller 再经 `loginUserVo` 脱敏

因此管理员修改某用户角色后，该用户**无需重新登录**，下一次请求即按新角色鉴权。

### 4.4 鉴权访问：`@AuthCheck` 与角色等级

| 注解写法 | 含义 | 当前使用位置 |
|---|---|---|
| 无注解 | 匿名可访问 | `register` / `login` / `get/login` / `logout`、Demo、Health、公开图片和静态网站 |
| `@AuthCheck` | 登录即可（默认 `mustRole = USER`） | 用户脱敏查询、`/app` 用户接口、`POST /file/upload`；`/chatHistory/app/list/page/vo` 还需校验应用创建者或管理员 |
| `@AuthCheck(mustRole = ADMIN)` | 仅管理员 | 用户 CRUD、`/app/admin/*` 4 个接口、`/chatHistory/admin/list/page/vo` |

判定规则（`UserRoleEnum`）：`USER=10`、`ADMIN=100`，**用户等级 ≥ 要求等级即放行**；数据库里出现未知角色值一律拒绝。

| 访问者 | `get/vo/{id}` | `list`（ADMIN） |
|---|---|---|
| 未登录 | `40100` | `40100` |
| 普通用户 | 200 | `40300` |
| 管理员 | 200 | 200 |

脱敏查询的数据流：`userService.page(Page.of(pageNum, pageSize))` → `getUserVoList` 只复制 `UserVo` 字段 → `PageResult.of(list, total, query)` → `Result.ok`。

### 4.5 用户注销 `POST /api/user/logout`

1. Session 中没有 `user_login` → `10003 用户未登录`（注意：这里用的是 `OPERATION_NOT_ALLOWED`，不是 `40100`）
2. `removeAttribute("user_login")`，返回 `Result<Boolean>` `true`
3. 之后再访问 `@AuthCheck` 接口 → `40100`

### 4.6 端到端演示脚本（PowerShell）

先在 IDEA 启动应用，然后依次执行（`$s` 保存 Session Cookie）：

```powershell
$base = 'http://localhost:8123/api'
$body = @{ userAccount = 'demo0001'; userPassword = '12345678'; checkPassword = '12345678' } | ConvertTo-Json
$json = @{ ContentType = 'application/json'; Body = $body }

# 1. 注册（重复执行会得到 11001）
Invoke-RestMethod -Method Post "$base/user/register" @json
# 2. 登录，-SessionVariable 保存 JSESSIONID
Invoke-RestMethod -Method Post "$base/user/login" @json -SessionVariable s
# 3. 当前登录用户
Invoke-RestMethod "$base/user/get/login" -WebSession $s
# 4. 登录即可访问：脱敏分页
Invoke-RestMethod "$base/user/list/page/vo?pageNum=1&pageSize=5" -WebSession $s
# 5. 管理员接口：普通用户会收到 HTTP 400 + 40300（PowerShell 表现为抛异常）
Invoke-RestMethod "$base/user/list" -WebSession $s
# 6. 注销，之后再执行第 4 步得到 40100
Invoke-RestMethod -Method Post "$base/user/logout" -WebSession $s
```

把某用户设为管理员：数据库执行 `update user set userRole = 'admin' where userAccount = 'demo0001';`，无需重新登录。

### 4.7 应用管理 `/api/app/*`

登录后用户围绕「自己的应用」操作，管理员用 `admin/` 前缀接口管理任意应用：

| 动作 | 用户接口（`@AuthCheck`） | 管理员接口（ADMIN） |
|---|---|---|
| 创建 | `POST /app/add`，`{"initPrompt"}` 必填 | — |
| 部署 | `POST /app/deploy`，`{"appId":"应用ID"}`，仅本人，返回部署 URL | —（管理员也只能部署自己的应用） |
| 修改 | `PUT /app/update`，`appName` / `cover` / `updateTime`，仅本人，支持仅修改封面 | `PUT /app/admin/update`，`appName` / `cover` / `priority` |
| 删除 | `DELETE /app/delete/{id}`，仅本人 | `DELETE /app/admin/delete/{id}`，任意应用 |
| 详情 | `GET /app/get/vo/{id}` | `GET /app/admin/get/vo/{id}` |
| 分页 | `GET /app/my/list/page/vo`（自己的）、`GET /app/good/list/page/vo`（精选），只按 `appName` 查，每页 ≤ 20 | `GET /app/admin/list/page/vo`，除时间外任意字段，每页 ≤ 100（`PageQuery` 上限） |

1. **创建**：`AppServiceImpl#createApp` 校验 `initPrompt` 非空 → `appName` 取 prompt 前 12 字、`codeGenType = multi_file`、`priority = 0`、
   `userId = 当前用户` → `save`，返回雪花 id
2. **归属校验**：用户修改 / 删除先查应用（不存在 `10001`），再比较 `app.userId` 与登录用户 id（不一致 `40300 只能操作自己的应用`）；
   管理员接口不做归属校验
3. **精选**：`priority = AppConstant.GOOD_APP_PRIORITY`（99）即为精选，由管理员通过 `admin/update` 设置
4. **查询**：`AppServiceImpl#getQueryWrapper` 统一构造条件（方法引用取列名，空值不参与，`createTime` 倒序）；用户接口在 Controller
   里只拷贝 `appName`，再由后端固定 `userId` 或 `priority`，前端传其他条件无效
5. **响应与删除**：`AppVo` 附带 `user`（创建者 `UserVo`），列表批量查创建者。用户 / 管理员删除均调用事务方法 `deleteApp`，锁定应用行后关联逻辑删除应用和全部历史；无历史也可删除，删除后拒绝异步回复重新写入历史。生成时不持有长事务。

### 4.8 上传图片 → 更新应用封面

1. 登录后请求 `POST /api/file/upload`，使用 `multipart/form-data`，文件字段名为 `file`；仅接收真实 PNG / JPEG，最大 5MB。服务检查图片内容、尺寸，使用随机文件名保存到 `./tmp/uploads`。
2. 返回 `Result<String>`，取 `data` 作为完整图片 URL，例如 `http://localhost:8123/api/file/images/0123456789abcdef0123456789abcdef.png`；`GET` 这个地址无需登录，可直接用于 `<img src>`。默认域名、端口和 `/api` 来自请求；反向代理部署通过 `zh.upload.base-url` 指定公网访问前缀。
3. 把 URL 复制到 `cover`，请求 `PUT /api/app/update`（继续携带登录 Session Cookie）：

```json
{
  "id": "应用ID",
  "cover": "上传接口返回的data",
  "updateTime": "2026-11-30T12:00:00"
}
```

- `appName` 可选；只改封面不需要同时传名称。`updateTime` 为可选 ISO 8601 时间，未传时使用当前时间，`editTime` 始终是服务端当前时间。至少提供一个更新字段，封面地址最多 512 字符。
- 仍需应用归属校验，只能更新自己的应用；`cover: null` 保留原封面，`cover: ""` 清除封面。上传成功不会自动修改应用，必须完成第二次更新请求。
- 上传与应用更新是独立操作，旧封面文件及更新失败后的上传文件不自动清理；本地存储需持久化与备份，多实例需共享存储。此入口为公开封面，不适用于隐私文件。
- 验证：20 个隔离测试真实保存临时图片，MockMvc 贯通上传 → GET URL → 赋给 `cover` 更新，覆盖异常图片、时间绑定与归属等；与既有回归测试共 51 例通过。未启动服务或连接真实数据库，也未加载 AOP。

### 4.9 应用对话历史：先恢复，再决定是否初始化

1. 进入应用页面，携带 Session 请求 `GET /api/chatHistory/app/list/page/vo?appId=应用ID`。仅应用创建者或管理员可读取；普通用户看他人应用时返回 `40300`，不能把拒绝当作空历史触发生成。
2. 首次查询取最新 10 条，批内按 `createTime` / `id` 升序展示。消息类型 `user` 为用户、`ai` 为成功回复、`ai_error` 为失败或中断，AI 消息的 `userId` 关联本轮发起者。查询不会调用模型。
3. 返回 `hasMore` / `nextCursor`：还有历史时，把 `nextCursor` 原样传为 `beforeId`，请求更多历史，将返回批次插到消息列表前部。服务端查询 `(createTime < 游标时间) OR (同一时间 AND id < 游标ID)`，并整体限定 `appId`，不会因同一秒多条消息漏查。
4. **只有创建者查询成功且 `data.list` 为空**时，前端才发送应用 `initPrompt`。有历史直接展示；请求失败 / 被拒绝均不自动生成；管理员查看他人应用只能读取，不能生成。前端应关闭已完成或失败的 `EventSource`，防止自动重连重发本轮消息。
5. 管理员监管：`GET /api/chatHistory/admin/list/page/vo?pageNum=1&pageSize=10`，可选 `appId` / `userId` / `messageType` / `message` / `startTime` / `endTime`，时间为 ISO 8601；固定按创建时间及 ID 降序，每页最多 100 条，返回 `Result<PageResult<ChatHistoryVo>>`。
6. 已有库备份后手动执行 `sql/chat_history_upgrade.sql` 一次，扩展消息列为 `MEDIUMTEXT` 并补齐排序索引；新库直接用 `create_table.sql`。逻辑删除沿用项目风格，不等于物理清理磁盘空间。

响应示意（ID 沿用全局字符串格式）：

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "list": [{"id": "123", "appId": "100", "userId": "1", "message": "消息内容", "messageType": "user", "createTime": "2026-12-01T12:00:00"}],
    "hasMore": true,
    "nextCursor": "123"
  }
}
```

## 五、AI 代码生成链路

### 5.1 当前已打通部分

```
application.yml (profiles.active=local)
   └─ application-local.yml: langchain4j.open-ai.chat-model.*  (base-url=DeepSeek, model=deepseek-flash)
        ▼  langchain4j-open-ai-spring-boot4-starter 自动装配
   ChatModel Bean (OpenAiChatModel)
        ▼  AiCodeGeneratorServiceFactory#aiCodeGeneratorService()
   AiServices.builder(AiCodeGeneratorService.class).chatModel(chatModel).chatMemoryProvider(...).build()
        ▼  生成接口代理，注册为 Spring Bean
   aiCodeGeneratorService.generateHtmlCode("1001", "做一个个人博客")
        ▼  代理读取 @SystemMessage(fromResource = "prompt/codegen-html-system-prompt.txt")
   请求 = system(提示词文件全文) + user(prompt + 按返回类型生成的 JSON 格式说明) → DeepSeek /chat/completions
        ▼  模型返回 JSON 文本，代理按返回类型解析
   返回 HtmlCodeResult / MultiFileCodeResult（各代码字段 + description）
```

流式方法走另一条路径（同一代理，按返回类型选模型）：

```
aiCodeGeneratorService.generateHtmlCodeStream(memoryId, prompt) / generateMultiFileCodeStream(memoryId, prompt)
        ▼  StreamingChatModel（streaming-chat-model.*），请求体 "stream": true，不带 response_format
   Flux<String>：模型原始文本片段（Markdown 代码块），不做结构化解析
```

门面把「生成 + 落盘」组合成一步：

```
aiCodeGeneratorFacade.generateAndSaveCode(userMessage, CodeGenTypeEnum, appId)   ← switch 对枚举穷尽，无 default
   ├─ HTML       → generateHtmlCode      → CodeFileSaverExecutor（HtmlCodeHandler）      → index.html
   ├─ MULTI_FILE → generateMultiFileCode → CodeFileSaverExecutor（MultiFileCodeHandler） → index.html / style.css / script.js
   └─ VUE_PROJECT → BizException(BAD_REQUEST「仅支持流式生成」)      ← 类型为空 / appId 为空在方法首行即报 40000
        ▼
   返回保存目录 File（tmp/code_output/{bizType}_{appId}/）
```

门面的流式入口边推送边拼接，流结束后按类型的 `OutputMode` 落盘：

```
aiCodeGeneratorFacade.generateAndSaveCodeStream(userMessage, CodeGenTypeEnum, appId)
   ├─ HTML       → generateHtmlCodeStream        ┐ OutputMode.PARSER
   ├─ MULTI_FILE → generateMultiFileCodeStream   ┘
   └─ VUE_PROJECT → getReasoningAiCodeGeneratorService(appId).generateVueProjectCodeStream(memoryId, appDir, prompt)
                    │  appDir = tmp/code_output/vue_project_{appId} 绝对路径，注入提示词的 {{appDir}}
                    ▼ OutputMode.TOOL：先列最小完整清单，writeCodeFiles 每批 3～5 文件
                      （尾批 / 失败项不足 3 用 writeCodeFile），全部成功即停止，不跑解析器
        ▼  doOnNext：片段原样推给下游，同时拼进 StringBuilder
        ▼  concatWith(Mono.fromRunnable)：PARSER 按代码块解析后 CodeFileSaverExecutor 落盘；
           TOOL 只统计产物目录文件数，0 个即抛 BizException
   返回 Flux<String>；落盘失败会作为下游 onError 传给用户，不再只记日志
```

| 方法 | 系统提示词文件 | 返回类型（字段） | 用途 |
|---|---|---|---|
| `generateHtmlCode(@MemoryId String, @UserMessage String)` | `prompt/codegen-html-system-prompt.txt` | `HtmlCodeResult`（`htmlCode` / `description`） | 单文件 HTML |
| `generateMultiFileCode(@MemoryId String, @UserMessage String)` | `prompt/codegen-multi-file-system-prompt.txt` | `MultiFileCodeResult`（`htmlCode` / `cssCode` / `jsCode` / `description`） | HTML + CSS + JS 多文件 |
| `generateHtmlCodeStream(@MemoryId String, @UserMessage String)` | `prompt/codegen-html-system-prompt.txt` | `Flux<String>`（原始文本片段） | 单文件 HTML，流式 |
| `generateMultiFileCodeStream(@MemoryId String, @UserMessage String)` | `prompt/codegen-multi-file-system-prompt.txt` | `Flux<String>`（原始文本片段） | 多文件，流式 |
| `generateVueProjectCodeStream(@MemoryId String, @V("appDir") String, @UserMessage String)` | `prompt/codegen-vue-project-system-prompt.txt` | `Flux<String>`（过程说明文本） | Vue 工程，流式 + 工具模式，走推理模型专用代理 |

五个方法的 `memoryId` 由门面传 `String.valueOf(appId)`；`prompt` 必须显式标 `@UserMessage`，否则只在代理调用时报错（P-35）。Vue 方法多一个 `@V("appDir")`：模型无法自行得知 `appId`，不注入就只能猜路径。

| 关键点 | 说明 |
|---|---|
| 提示词加载 | 必须用 `fromResource`；写成 `value` 会把路径字符串当提示词发送（P-24） |
| 结构化输出 | 返回 POJO 即生效：LangChain4j 在 user 消息末尾追加 `You must answer strictly in the following JSON format`，字段说明取自 `@Description`；`chat-model` 配置 `response-format: json_object`，DeepSeek 接口层保证返回合法 JSON |
| `ChatModel` 前提 | 未配置 `api-key` 时不创建 `ChatModel`，工厂注入失败，应用无法启动 |
| 应用目录 | 同步 / 流式入口均要求非空 `appId`，经门面 → 保存执行器 → 保存模板透传；同应用同类型复用目录并覆盖同名文件，网页文件名仍为 `index.html` / `style.css` / `script.js` |
| 对话记忆 | 工厂用 `chatMemoryProvider` 按 `memoryId`（= `appId`）建 `MessageWindowChatMemory`，窗口 `zh.chat-memory.max-messages`（显式配置与默认值均为 80，保留需求与工具进度，仍不限制 token / 字节）；Redis 可用时落 `chat:memory:{appId}`，否则降级进程内；按 appId 取实例时 Caffeine 未命中会先从 MySQL `chat_history` 回灌最近 N 条（跳过刚入库的当前用户消息、跳过 `ai_error`） |
| 调试 | `log-requests/log-responses=true`，日志中可直接看到 system / user 消息与模型返回 |
| 当前调用入口 | `GET /api/app/chat/gen/code` → `AppService#chatToGenCode` → 流式门面。测试入口：`ai/AiCodeGeneratorServiceTest`（同步 + 流式各 2 例，只生成）、`core/AiCodeGeneratorFacadeTest`（同步 + 流式各 2 例，生成 + 落盘，测试生成独立 appId），均真实调用 DeepSeek；`core/AiCodeGeneratorFacadeSaveTest` / `core/AiCodeGeneratorFacadeStreamTest`（Mock AI 服务，分别 7 / 12 例）验证同步 / 流式落盘、目录名含 appId、重复保存复用目录与覆盖文件、无代码块时保留旧文件、空 appId 不调用模型，以及 Vue 工具模式零写入报流错误、已有产物透传并跳过解析器、同步入口拒绝，不依赖模型与 api-key |
| 运行测试 | `$env:JAVA_HOME='D:\Java\jdk21'; .\mvnw.cmd -B test "-Dtest=AiCodeGeneratorFacadeTest"`（真实调用）或 `"-Dtest=AiCodeGeneratorFacadeSaveTest,AiCodeGeneratorFacadeStreamTest"`（Mock，19 例）；IDEA 2025.1 运行器不兼容 JUnit 6 |

### 5.1.1 Redis 支撑能力：通用客户端与对话记忆存储（记忆存储已接入 AI 链路）

`application-local.yml` 的 `spring.data.redis.*` → `RedisConfig` → `JedisPooled` Bean，供后续业务通过构造器注入使用。默认连接 `localhost:6379`、数据库 `0`、无密码，连接与读写超时均为 `2000` 毫秒；可用 `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` / `REDIS_DATABASE` / `REDIS_TIMEOUT` 覆盖。

客户端复用 LangChain4j Redis 依赖传递引入的 Jedis，按命令调用获取连接，容器关闭时释放连接池。`RedisConfigTest` 的 4 例配置测试使用模拟客户端，不验证真实 Redis 连接。

同一启用条件（存在 `spring.data.redis.host`）下，`RedisChatMemoryStoreConfig` 还注册 LangChain4j `RedisChatMemoryStore`：key 为 `zh.chat-memory.key-prefix` + `memoryId`，`ttl` 默认 3600 秒（0 不过期）、`store-type` 默认 `STRING`；密码非空白才带 `user = default` 做 AUTH，空密码不传该两项；存储自建 Jedis 连接，`database` / `timeout` 对它无效（P-34）。`RedisChatMemoryStoreConfigTest` 的 5 例同样模拟构造。

`RedisChatMemoryStore` 已由 5.1 的 `AiCodeGeneratorServiceFactory` 接入：`chatMemoryProvider(memoryId -> MessageWindowChatMemory.builder().id(memoryId).maxMessages(maxMessages).chatMemoryStore(store).build())`，`memoryId` 由门面传 `String.valueOf(appId)`，因此同一应用的多轮生成会带上窗口内最近的消息；取不到 Redis Bean（未配 `spring.data.redis.host`）时降级为 `InMemoryChatMemoryStore`，行为与接入前一致。实测：一次真实调用后 Redis 出现 `chat:memory:1001`，`ttl` 为 3599（对应 `ttl: 3600`）；`llen` 报 `WRONGTYPE`，说明 `STRING` 模式下值是整体序列化的 String，只能用 `GET` / `STRLEN` 读（P-35）。

持久化历史与模型上下文已打通：门面经 `getAiCodeGeneratorService(appId)` 取实例，Caffeine 未命中时工厂调用 `ChatHistoryService#loadChatHistoryToMemory`，先 `clear()` 该 appId 的记忆，再把 MySQL 中最近 `max-messages` 条历史按「老 → 新」写回，以 MySQL 为准修正 Redis 里过期或脏的记忆；命中时不查库。存储在工厂内只解析一次、全局共用，记忆 id 统一为 `String.valueOf(appId)`（P-37）。

`RedisConfig` 的 `JedisPooled` 仍无使用方（记忆存储自建连接，不复用它），没有创建向量存储；保留它是为后续缓存 / 锁类业务预留 `database` / `timeout` 能力。

### 5.2 AI 接入业务主线的进度

HTTP SSE、对话历史存储 / 查询、部署与静态访问已接通；对话记忆已按 `appId` 接入 Redis ChatMemory（窗口 `max-messages` 条），`chat_history` 仍只负责全量展示 / 监管：

| 目标环节 | 依赖的现有资产 | 现状 |
|---|---|---|
| 登录用户创建应用 | `app.initPrompt` / `codeGenType` / `userId`、`AppController` | ✅ 已打通：`POST /app/add` 绑定当前用户，应用管理接口见 4.7；可传 `codeGenType` 为 `html` / `multi_file` / `vue_project`，不传或空白默认 `multi_file`，非法值返回 `40000` |
| 按应用调用 AI 生成代码 | `AppService#chatToGenCode` → `AiCodeGeneratorFacade` | 校验入参和登录状态，查应用并确认归属，按 `app.codeGenType` 分发流式生成并透传 `appId` 落盘；服务层已不再有类型白名单，支持性由枚举与门面穷尽 switch 在编译期保证；HTTP 入口为 `GET /api/app/chat/gen/code` |
| 保存对话历史 | `AppServiceImpl` → `ChatHistoryService` → `chat_history` | 订阅时先提交用户消息；完整回复存 `ai`，同步 / 流异常、空回复或取消存 `ai_error`；历史查询见 4.9 |
| 流式输出 | `generate*CodeStream`（`Flux<String>`）、`StreamingChatModel` | 门面负责流式生成 / 解析 / 落盘；SSE Controller 包装 `Flux<ServerSentEvent<String>>`，片段为 `{"d":"..."}`，正常完成发 `done` |
| 代码落盘与部署 | `app.deployKey` / `deployedTime`、`CodeFileSaverExecutor`、`AppService#deployApp`、`AppConstant.CODE_DEPLOY_ROOT_DIR` | 可经 `GET /api/static/{bizType}_{appId}/` 预览（需应用存在且未删除，否则 404）；部署服务复制代码并更新部署信息，入口为 `POST /api/app/deploy`，副本经 `GET /api/static/deploy/{deployKey}/` 访问；**`OutputMode.TOOL`（Vue 工程）部署被守卫拒绝（`10003`）**，未跑 npm build 直接静态复制只会得到白页 |

创建 Vue 应用时传 `{"initPrompt":"个人博客","codeGenType":"vue_project"}`；既有应用不会自动改变类型。工具轮次上限保持 30，vite 示例含 `node:url` import。首次实测 15 文件却耗尽 30 轮并中断；提高记忆窗口至 80、增加批量工具及清单 / 停止条件后，一次新真实请求（应用 `488958776024584192`）61.856 秒完成 15 文件，4 批为 4 + 4 + 3 + 4，计 4 轮，全部成功、无重复覆盖 / 失败重试，SSE 正常发送 `done`（P-42）。相关离线回归 47 例通过，验证服务及父进程已关闭，18124 已释放；日志与 SSE 分别保留于 `tmp/verify-batch-18124.log`、`tmp/verify-batch-sse.txt`。

批量工具逐项复用安全路径校验，部分失败不回滚成功项，同批规范化重复路径不再次覆盖。提示词要求只处理剩余 / 失败项、所有必需文件成功立即结束、连续两次失败无法纠正则报告未完成；这不是后端持久化完整性校验（P-44）。本次证明源码生成在更少轮次正常完成，未执行 npm 安装、构建或页面运行，不保证所有需求同样 4 轮，也不能据轮数推算费用（P-43）。

当前 HTTP 链路：**登录 → 创建应用 → 查询历史（创建者且为空才自动初始化）→ `GET /api/app/chat/gen/code?appId=应用ID&prompt=提示词` → 保存用户消息 → SSE 文本流 → 完成保存 AI 消息 / 异常记录错误 → 预览 → `POST /api/app/deploy` → 浏览器打开部署 URL**。生成提示词需 URL 编码，生成与部署请求须携带登录 Session Cookie；预览与部署网站访问无需登录（预览仍需应用未删除）。

- 预览接口：先按目录名尾部 `appId` 查库（`getById`，逻辑删除自动过滤），应用不存在或已删除直接 404；通过后 `/static/{deployKey}` 无尾 `/` 时 301 补齐，`/` 结尾返回 `index.html`，同目录 `style.css` / `script.js` 按相对路径加载；越出生成目录或文件不存在同样 404。一次页面加载因此包含 3 次主键查询（P-38）。
- 部署 HTTP 入口：`POST /api/app/deploy`，`Content-Type: application/json`，body `{"appId":"应用ID"}`（也支持数字）。`@AuthCheck` 校验登录，Controller 校验 ID 为正数并获取当前用户，调用部署服务，返回 `Result<String>`，`data` 为部署 URL。未登录 `40100`、非本人 `40300`、应用不存在 `10001`、尚未生成代码 `10003`；当前均为 HTTP 400 + JSON 错误体。
- 部署服务链路：`deployApp(appId, loginUser)` → 校验 ID / 登录 → 查应用并确认创建者 → 复用或生成六位字母数字 `deployKey`（检查目录与数据库占用，最多 10 次）→ 按 `codeGenType` 定位 `tmp/code_output/{codeGenType}_{appId}/` → 检查目录及 `index.html` → 递归复制到 `tmp/code_deploy/{deployKey}/` → 仅更新 `deployKey` / `deployedTime` → 返回 `http://localhost:8123/api/static/deploy/{deployKey}/`。
- 部署与预览分离：生成目录再次变化不会直接影响已复制的部署副本；再次部署复用 URL 并覆盖同名文件，不清理多余旧文件。静态部署访问无需登录，共享预览的 301 / 404 / 类型推断逻辑；部署操作只允许创建者，管理员也不能部署他人应用。
- 部署验证：15 个测试模拟登录查询与数据库、真实复制隔离文件；MockMvc 验证 POST 成功及参数 / 登录 / 归属等错误响应，再 GET 返回 URL 验证 HTML / CSS / JS。未启动服务或调用模型，未加载 AOP。文件复制与数据库更新不是原子事务，标识查重不保证多实例并发唯一性。
- Controller 校验 `appId` 为正数、`prompt` 非空白，标注 `@AuthCheck`；Service 校验应用存在、当前用户归属和生成类型。未登录在进入方法体前被切面拦截。
- 正常响应为 `text/event-stream`，不包 `Result`；流开始前的异常由全局处理器显式返回 `application/json`（P-29）。流开始后的异常由 `AppController#onErrorResume` 转成 `event:error`（`data` 为 `{"message":"原因"}`，`BizException` 透出原因、其他异常统一「生成中断，请稍后重试」），与 `event:done` 互斥；`GlobalExceptionHandler` 对已提交或 `text/event-stream` 的响应直接返回 `null`，不再尝试写 JSON。当前 HTTP 错误状态均为 400，通过业务 `code` 区分。
- 历史持久化在 `AppServiceImpl` 包装流，不修改门面的文件解析 / 保存契约。每次订阅独立缓冲；先提交用户消息，再调用模型；结束时保存完整回复，异常 / 取消保留部分文本和错误说明，失败不回滚用户消息。JDBC 回调使用 `boundedElastic`；原始第三方异常只进日志，历史存异常类型与通用提示。
- 历史数据库不可用、进程崩溃或应用已删除时无法保证补写失败记录；会记录保存失败日志并保留原始流错误。SSE 流内错误以 `event:error` 发送（与 `done` 互斥），前端应在收到 `error` 或连接异常关闭后重新查询历史（P-46）。**门面落盘已不再只记日志**：改用 `concatWith(Mono.fromRunnable(...))` 后，落盘失败会作为流错误下传（P-40），“AI 回复成功”与“文件落盘成功”不再是两个独立状态；但纯对话回复（无代码块）与已有产物的追问轮仍正常结束，不算失败。
- 验证：历史新增 34 例与既有 51 例回归合计 85 例通过，MockMvc 加真实权限切面，数据库 / 模型模拟；未执行升级脚本、真实 MySQL 事务 / 并发行锁实测或真实模型 HTTP 成功流。ChatMemory 与前端的初始化判断不在本次后端实现范围内。

## 六、支撑能力速查

| 能力 | 入口 | 讲解要点 |
|---|---|---|
| 统一响应 | `Result` | `code` / `message` / `data` + 派生字段 `success` |
| 分页 | `PageQuery` → `PageResult` | 页码默认 1、页大小默认 10 且上限 100；示例 `GET /api/demo/page` |
| 批量删除入参 | `DeleteRequest` | `ids` 去重、非空、正整数、最多 100；示例 `DELETE /api/demo/delete` |
| 异常三种写法 | `DemoController` | 直接抛 `BizException`；`catch` 后包装并保留 cause；未预期异常不 `catch` 交给兜底 |
| 接口文档 | `Knife4jConfig` + springdoc | `doc.html`，元信息来自 `zh.api-doc.*` |
| 跨域 | `CorsConfig` | `CorsFilter` 最高优先级，404 也带 CORS 头（P-18） |
| 逻辑删除 | 实体 `@Column(isLogicDelete = true)` | 查询自动带 `isDelete = 0`，删除改为更新标记 |
| 代码生成 | `MyBatisFlexGenerator#main` | 输出到 `genresult` 包，不覆盖业务代码 |
| 健康检查 | `GET /api/health/check` | 返回纯文本 `ok` |
| 封面上传 | `POST /api/file/upload` → `PUT /api/app/update` | 上传 `data` 赋给 `cover`；图片 URL 公开可读，更新仅限本人 |
| 对话历史 | `/chatHistory/app/list/page/vo`、`/chatHistory/admin/list/page/vo` | 创建者 / 管理员恢复展示；管理员跨应用监管；应用删除关联清理 |
| 对话记忆 | `chat:memory:{appId}`（LangChain4j ChatMemory） | 按 `appId` 隔离，Redis 持久化 + TTL，窗口 `max-messages` 条；与 `chat_history` 表的展示职责不同 |

## 七、讲解时值得指出的现存问题

| 问题 | 位置 | 影响 / 建议 |
|---|---|---|
| 所有错误都返回 HTTP 400 | `GlobalExceptionHandler` | 前端只能靠 `code` 判断；方案见 P-16 |
| 密码为 MD5 + 固定盐 | `UserServiceImpl#encryptPassword` | 强度不足，建议改 BCrypt |
| 登录失败不区分原因 | `userLogin` | 账号不存在与密码错误都返回 `11002`，`PASSWORD_ERROR(11003)` 未使用（对防账号枚举反而有利） |
| 注销未登录码不一致 | `userLogout` | 返回 `10003`，与其他接口的未登录 `40100` 不同 |
| Session 中存完整实体 | `userLogin` | 含密码密文，仅在服务端；若改分布式 Session 需注意序列化与体积 |
| 部署副本无应用存在性校验，删除应用也不清理 `tmp` 目录 | `StaticResourceController` / `AppServiceImpl#deleteApp` | 预览入口已按目录尾部 `appId` 拦截（P-38），部署入口仍只依赖六位随机 `deployKey`；若要彻底收敛，需按 `app.deployKey` 反查或在删除时物理清理目录 |
| 模型上下文窗口有限 | `AiCodeGeneratorServiceFactory` | 已按 `appId` 接入 Redis ChatMemory，但只保留最近 `max-messages` 条；窗口外的完整历史仍只在 `chat_history` 表，模型看不到；代码生成场景单条回复很大，需关注 token 增长与 TTL 过期后的上下文丢失；Vue 工具模式会进一步拉高每轮输出与工具轮次（`max-tokens` 与 `maxToolCallingRoundTrips` 都不是账户级预算，见 P-33 / P-39）；**⚠️ 未解决：工具模式无字节裁剪、无账户级配额 → P-43** |
| ⚠️ **未解决**：Vue 工程只能落盘，不能构建 / 部署 | `AppServiceImpl#deployApp` 第 7 步、`CodeFileWriteTool` | `OutputMode.TOOL` 部署返回 `10003`，属有意拒绝而非实现（未跑 npm build 的静态复制只会白页）；预览入口手访同为白页。需新增构建执行器并先做依赖白名单 / 沙箱 → **P-41** |
| Vue 生成轮次与停止依赖模型遵循提示词 | `AiCodeGeneratorServiceFactory` / `CodeFileWriteTool` | 首次 30 轮超限；80 条记忆 + 批量 / 清单优化后样本 4 轮完成 15 文件并发送 `done`，没有硬性持久化进度或完整性保证，未验证构建 / 页面运行 → **P-42 / P-44** |
| ⚠️ **未解决**：工具产物只校验「零文件」 | `AiCodeGeneratorFacade#verifyToolOutput` | 正常结束时声称写 10 个只落 3 个仍可能通过，需按 `memoryId` 记录清单比对；轮次超限会抛异常并中断 SSE，并非静默成功（实测修正）→ **P-44** |
| `HealthController#check` 为 `private` | `HealthController` | 能用但不规范，且不会被日志切面拦截（P-13） |
| 提示词与结构化输出格式冲突 | `prompt/codegen-*-system-prompt.txt` | 系统提示词要求 Markdown 代码块，结构化输出要求 JSON；`json_object` 模式已兜住格式，仍建议改提示词输出格式（P-25） |
