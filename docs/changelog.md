# 变更记录

> 记录本项目的所有变更（遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/) 风格，日期格式 `YYYY-MM-DD`）。
> **维护约定**：任何依赖、配置、类结构、接口的增删改，都在本文件对应日期下新增条目，并同步更新 [file-class-reference.md](file-class-reference.md)；若涉及问题排查，另记入 [pitfalls.md](pitfalls.md)；若有功能 / 链路新增，同步更新 [project-guide.md](project-guide.md)（无新增则不改）。
>
> 最后更新：2026-12-01

## [未发布]

### 新增（Added，2026-12-01）

#### ChatHistory 对话历史模块

- 新增 `ChatHistoryMessageTypeEnum`：`user` / `ai` / `ai_error`，兼容旧消息类型，失败或取消单独标记为 AI 错误消息。
- 新增 `ChatHistoryAppQueryRequest`、`ChatHistoryQueryRequest`、`ChatHistoryVo`、`ChatHistoryPageVo`；应用历史每次固定 10 条，按 `createTime + id` 复合游标向前加载，多查一条判断 `hasMore`，批内升序返回，`nextCursor` 作为下次 `beforeId`。
- `GET /api/chatHistory/app/list/page/vo?appId=...&beforeId=...` 仅创建者或管理员可见；`GET /api/chatHistory/admin/list/page/vo` 按创建时间 / ID 降序分页所有应用，支持应用、用户、内容、类型及 ISO 时间范围筛选，沿用 `PageQuery` 上限 100。
- 新增 `sql/chat_history_upgrade.sql`，供已有数据库备份后手动执行一次；消息改为 `MEDIUMTEXT`，避免完整代码回复超过 TEXT 的 64KB 限制，两个排序索引补齐逻辑删除列与 ID。新库直接使用更新后的 `create_table.sql`；本次未执行数据库变更。

### 变更（Changed，2026-12-01）

- 移除 ChatHistory 生成器的六个未鉴权裸 CRUD 路由，查询统一返回 `Result` + VO；不向客户端开放伪造消息、修改或单独删除历史的接口。
- `AppServiceImpl#chatToGenCode` 在订阅时先提交用户消息，完整回复后保存一条 AI 消息；同步调用异常、流异常、空回复、回复保存失败及订阅取消记录 `ai_error`，保留已有片段。第三方原始异常只进日志，历史保存异常类型和通用提示；已保存用户消息不因 AI 失败回滚。阻塞 JDBC 回调使用 `boundedElastic`。
- 新增事务方法 `AppService#deleteApp`，用户 / 管理员两个删除入口均改为调用该方法；应用及历史在同一事务中关联逻辑删除，没有历史也可删除。消息写入和应用删除锁定同一应用行，删除后拒绝异步回复新建历史；不在模型调用期间持有事务。
- 查询历史本身不调用模型。前端先查询，只有创建者查询成功且 `list` 为空才自动发送 `initPrompt`；查询被拒绝或失败时不能当作空历史，管理员查看他人应用也不能发起生成。持久化历史未作为 ChatMemory 传给模型；门面的文件保存异常日志契约与 SSE 传输协议未改动。

### 验证（Verified，2026-12-01）

- JDK 21 编译并运行 `ChatHistoryServiceImplTest`（12 例）、`AppServiceImplChatHistoryTest`（14 例）、`ChatHistoryControllerTest`（8 例），与上传 / 部署 / 门面既有 51 例回归合计 **85 例全部通过**，`BUILD SUCCESS`。
- MockMvc 加真实 `AuthCheckAspect` 验证登录 / 管理员权限、创建者隔离、Query 绑定、VO 返回、旧 CRUD 路由不再映射和两个应用删除入口；服务测试覆盖时间相同的 ID 游标、跨应用游标、最新 10 条、空历史、消息完整拼接、失败 / 取消及关联删除顺序。
- 修复 MyBatis-Flex `and` / `or` 的 LambdaGetter 与 Consumer 重载歧义：嵌套条件改用无返回值代码块 Lambda；执行干净构建排除 IDE 增量编译的错误字节码。
- 数据库和生成门面模拟，未连接真实 MySQL、执行升级脚本、调用模型或启动后台服务；数据库事务回滚和并发行锁未做真实数据库实测。

### 新增（Added，2026-11-30）

#### 图片上传与应用封面更新

- 新增 `FileController`：`POST /api/file/upload` 接收 multipart 字段 `file`，要求登录，返回 `Result<String>`，`data` 为完整图片 URL；`GET /api/file/images/{filename}` 公开读取图片，返回正确的图片媒体类型与 `X-Content-Type-Options: nosniff`，缺失 / 非法文件名返回 404。
- 新增 `FileUploadService`：只允许真实 PNG / JPEG，最大 5MB；读取实际内容并解码验证，先检查宽高 ≤ 8192、总像素 ≤ 2000 万。存储到 `./tmp/uploads`，UUID 文件名不使用客户端路径，`CREATE_NEW` 避免覆盖，图片读取拒绝符号链接。
- 配置 `spring.servlet.multipart.max-file-size: 5MB` / `max-request-size: 6MB`；`zh.upload.directory` 控制保存目录，`zh.upload.base-url` 留空时根据请求生成包含端口与 context-path 的 URL，反向代理环境可配置公网前缀（含 `/api`）。复用 Spring MVC 与 JDK ImageIO，不新增依赖。

### 变更（Changed，2026-11-30）

- `AppUpdateRequest` 新增 `String cover` 与 `LocalDateTime updateTime`；`AppController#updateApp` 显式写入这两个字段。`updateTime` 接收 ISO 8601 时间，未传时使用服务端当前时间；`editTime` 仍为当前时间。
- 用户更新支持单独传 `id + cover`，不必同时改名称；至少提供名称 / 封面 / 更新时间中的一个字段。名称传入时不能空白，封面长度 ≤ 512；`cover: null` 不修改，`cover: ""` 清除。保留登录与应用归属校验，上传 URL 不会自动绑定到任何应用，调用方需再提交更新。
- `GlobalExceptionHandler` 为缺少 multipart 文件和容器超限请求返回统一 `40000` 错误，沿用当前 HTTP 400 映射；没有调整其他错误码逻辑。
- 同步文件 / 类说明、业务讲解与 P-31 封面上传链路契约。

### 验证（Verified，2026-11-30）

- JDK 21 执行 `mvnw -B test "-Dtest=FileUploadAndAppUpdateTest,AppServiceImplDeployTest,AiCodeGeneratorFacadeSaveTest,AiCodeGeneratorFacadeStreamTest"`，51 例全部通过（新增上传 / 更新 20 例，既有部署 / 门面回归 31 例），主代码及测试编译通过。
- MockMvc 验证上传 → GET 返回 URL → 将该 URL 赋值给 `cover` 更新；覆盖 PNG / JPEG、伪造 MIME / 文件名、重复上传、空文件、缺文件、伪图片、GIF、损坏内容、超限大小 / 尺寸、未登录、非法访问路径、公网前缀、时间绑定、仅封面更新、旧改名请求兼容、清除封面、应用归属及更新失败。
- 测试使用 JUnit 临时目录，登录查询与数据库模拟；未加载 AOP、启动后台服务、占用 8123 或调用模型。容器超限通过异常处理器测试覆盖，未做真实 multipart 容器及数据库实测。

### 新增（Added，2026-11-29）

#### 应用部署 HTTP 入口

- `AppController#deployApp` 新增 `POST /api/app/deploy`，JSON 请求体为 `AppDeployRequest`（`appId`）；显式校验 ID 非空且为正数，标注 `@AuthCheck` 并获取当前登录用户。
- 复用已有 `AppService#deployApp` 完成创建者校验、静态资源复制、部署信息更新；返回 `Result<String>`，`data` 为 `http://localhost:8123/api/static/deploy/{deployKey}/`。须携带登录 Session Cookie，管理员也不能部署他人应用。
- 完善已有 `AppDeployRequest` 的 Lombok `@Data` 和字段注释，支持 JSON 绑定及 `getAppId()`；未改动服务层复制逻辑、部署目录或静态访问路由。
- 扩展现有 `AppServiceImplDeployTest`：增加 3 个 HTTP 异常测试，并将首次部署用例改为由 POST 触发真实复制，再 GET 返回地址验证部署副本；模拟登录查询和数据库，不加载 AOP。

#### 应用部署服务

- `AppServiceImpl#deployApp` 按现有九条业务注释实现：校验 ID / 登录、查询应用、仅创建者可部署、复用或生成六位字母数字 `deployKey`、解析生成类型、检查代码目录及 `index.html`、复制文件、更新数据库、返回 URL。
- 新标识同时检查部署目录和数据库是否已占用，最多尝试 10 次；已有标识必须为六位字母数字。源目录为 `tmp/code_output/{codeGenType}_{appId}/`，目标为 `tmp/code_deploy/{deployKey}/`，递归复制内容并覆盖同名文件，不额外嵌套源目录。
- 数据库仅更新 `id` / `deployKey` / `deployedTime`；复制失败保留异常原因，更新失败不返回成功地址。文件系统与数据库不构成原子事务；重复复制不清理旧目录中多余文件，随机标识查重不等于多实例并发唯一性保证。
- `StaticResourceController` 新增 `GET /api/static/deploy/{deployKey}/**` 读取部署副本，复用预览的重定向、路径校验和媒体类型处理；原有 `/api/static/{bizType}_{appId}/` 预览地址保持不变。
- `CODE_DEPLOY_HOST` 改为完整访问前缀 `http://localhost:8123/api/static/deploy`（目录、路由与 URL 一致性见 P-30）；本次未新增 `AppController` 的 HTTP 部署入口。
- 新增 `AppServiceImplDeployTest`：12 例，模拟数据库、真实复制隔离测试文件，并用 MockMvc 验证部署地址与原有预览；不启动服务、不调用模型，测试目录自动清理。

#### 生成网站静态资源预览接口

- `controller/StaticResourceController.java`：新增 `GET /api/static/{deployKey}/**`，把 `tmp/code_output/{deployKey}/` 下的文件按原路径返回（`deployKey` 即生成目录名，如 `multi_file_123`）；无需登录。
- 访问 `/static/{deployKey}` 时 301 重定向到带 `/` 的地址，`/` 结尾时返回 `index.html`，页面中 `style.css` / `script.js` 等相对路径才能正确解析。
- 路径 `normalize` 后必须仍在 `tmp/code_output/{deployKey}/` 下，否则返回 404；文件不存在同样 404。`Content-Type` 由 `MediaTypeFactory` 按扩展名推断，文本类（html / css / js / json）追加 `charset=UTF-8`。
- `ControllerLogAspect#toLogString`：`ResponseEntity` 的 body 为 `Resource` 时只记录状态与资源描述，不做 JSON 序列化（Jackson 会调用 `getInputStream` / `getContentAsByteArray`，导致流泄漏并把整文件写进日志）。

### 验证（Verified，2026-11-29）

- HTTP 部署入口：JDK 21 执行 `mvnw -B test "-Dtest=AppServiceImplDeployTest"`，15 例全部通过。覆盖字符串 / 数字 `appId` 绑定、空请求体 / 空对象 / 非正数 / 类型错误、未登录、他人应用、不存在应用、未生成代码；成功 POST 返回 URL，GET 部署 HTML / CSS / 子目录 JS 验证通过。未启动后台服务、连接真实数据库或调用模型；standalone MockMvc 未验证权限切面。
- JDK 21 编译通过；部署测试 `AppServiceImplDeployTest` 12 例全部通过，覆盖首次 / 重复部署、权限与参数、标识碰撞重试、缺少首页、复制及数据库更新失败。
- 原有同步 / 流式门面 Mock 回归测试 16 例通过；MockMvc 验证部署 HTML / CSS / 子目录 JS 为 200、无尾 `/` 为 301、缺失文件及越界路径为 404，原预览仍可读取生成目录。
- 数据库调用为模拟验证，未做真实数据库部署验证；未启动后台服务或占用 8123 端口。

| 检查项 | 结果 |
|---|---|
| `mvnw spring-boot:run`（JDK 21，`local` profile） | `Started ZhAiCodeMptherApplication in 2.697 seconds` |
| `GET /api/static/multi_file_484204624287387648` | 301，`Location` 为同地址加 `/` |
| `GET .../multi_file_484204624287387648/`、`/style.css`、`/script.js` | 均 200，分别为 `text/html` / `text/css` / `text/javascript`，均带 `charset=UTF-8` |
| `GET .../nope.css` | 404 |
| `GET .../..%2F..%2Fpom.xml` | 400（Tomcat 默认拒绝编码斜杠，未进入控制器；控制器自身另有越界校验） |
| 验证后服务关闭 | Java 进程与 Maven 父进程已停止，8123 端口已释放 |

### 新增（Added，2026-11-28）

#### 应用代码生成 SSE 入口与参数校验

- `AppController#chatToGenCode`：`GET /api/app/chat/gen/code`，必填 Query 参数 `appId` / `prompt`；显式校验应用 ID 为正数、提示词非空白。
- 标注 `@AuthCheck`，获取当前登录用户后调用现有 `AppService#chatToGenCode`；应用存在、归属及生成类型由服务层校验，直接返回 `Flux<String>`，不包 `Result`。未实现 ChatMemory 或对话历史。
- 修正占位调用 `Result.ok(appService.genChatCode())`；现有服务方法名为 `chatToGenCode`，SSE 正常输出使用 `text/event-stream`。
- 实测发现 SSE 请求出错后 JSON 错误体无法协商（`HttpMediaTypeNotAcceptableException`）；`GlobalExceptionHandler#build` 显式设置 `application/json`，仅用于流开始前的错误响应，不改变 HTTP 状态映射（见 P-29）。

### 变更（Changed，2026-11-28）

#### SSE 片段封装为 JSON

- `AppController#chatToGenCode` 返回类型 `Flux<String>` → `Flux<ServerSentEvent<String>>`：每个模型片段以 Hutool `JSONUtil` 封装为 `data:{"d":"片段"}`，避免 SSE 按行拆分 / 裁剪导致片段内空格与换行丢失。
- 流正常结束后追加一条 `event:done`（`data` 为空），前端收到后关闭 `EventSource`，避免自动重连再次触发生成。
- 服务层与门面仍为 `Flux<String>`，落盘逻辑不变；流开始前的异常仍按全局处理器返回 JSON `Result`。

### 修复（Fixed，2026-11-28）

#### 生成结果无 HTML 代码时覆盖已有文件

- `HtmlCodeHandler` / `MultiFileCodeHandler` 重写 `validateInput`：`htmlCode` 为空白时抛 `BizException(BUSINESS_ERROR, "HTML 代码为空，跳过保存")`，不写任何文件。
- 修复前：同一应用再次生成时，若模型回复不含代码块（如反问「请问改哪里」），多文件模式三个文件全部被写成空文件，已有代码丢失（见 [pitfalls.md](pitfalls.md) P-28）。
- 流式路径中该异常由门面 `doOnComplete` 捕获记 `error` 日志，片段照常透传，旧文件保留；同步路径直接抛给调用方。
- 多文件模式 css / js 缺失仍写空文件，保证与新 HTML 一致；单文件模式无 html 代码块时整段文本作为 HTML 的兜底未改动。
- `AiCodeGeneratorFacadeStreamTest` 新增 2 例：多文件第二次回复无代码块、单文件第二次回复为空白，断言旧文件内容不变。

### 验证（Verified，2026-11-28）

- `mvnw -B test "-Dtest=AiCodeGeneratorFacadeSaveTest,AiCodeGeneratorFacadeStreamTest"`（JDK 21）：`Tests run: 16, Failures: 0, Errors: 0`，BUILD SUCCESS；Mock AI 服务，未启动服务或调用真实模型。
- SSE 入口经 JDK 21 编译并启动验证；请求携带 `Accept: text/event-stream`，未登录返回 HTTP 400 + `40100`，缺 `appId` / 缺 `prompt` / `appId=abc` 返回 HTTP 400 + `40000`，均为 `application/json`。未登录先被权限切面拦截；未验证已登录的非正数 ID、空白提示词及真实生成流。
- 测试服务及 Maven / cmd 父进程全部关闭，确认 8123 已释放；未调用真实模型。
- SSE 片段 JSON 封装：`mvnw -B -q -DskipTests compile`（JDK 21）通过；因 DeepSeek 账户余额不足（`insufficient_balance_error`），未启动服务验证真实生成流。

### 新增（Added，2026-11-27）

- 实现 `AppServiceImpl#chatToGenCode`：校验应用 ID、提示词和登录状态，查应用并校验创建者，按应用配置选择生成类型，返回门面的 `Flux<String>`；未新增 HTTP / SSE 端点。

### 验证（Verified，2026-11-27）

- `mvnw -B test "-Dtest=AiCodeGeneratorFacadeStreamTest"`：7 个流式门面回归用例通过，未启动服务或调用真实模型。

### 变更（Changed，2026-11-26）

#### 代码落盘目录按应用 ID 命名

- `CodeFileSaverTemplate.saveCode(T, Long appId)` → `buildUniqueDir(appId)`，目录使用 `tmp/code_output/{bizType}_{appId}/`；移除不再使用的 `IdUtil` 导入。
- `CodeFileSaverExecutor.executeSaver(Object, CodeGenTypeEnum, Long appId)` 与门面的同步 / 流式入口及私有方法全部增加并透传 `appId`；门面与目录构建处对空应用 ID 抛 `BizException(BAD_REQUEST, "应用 ID 为空")`，无效参数不调用模型。
- 同一应用同一类型重复生成复用目录并覆盖同名文件；网页文件名保持不变，原有目录不自动迁移或清理（见 [pitfalls.md](pitfalls.md) P-27）。
- 三个门面测试类更新调用参数；Mock 测试每例生成独立测试 ID，新增同步 / 流式重复保存及空 ID 用例，目录断言改为精确匹配 `{bizType}_{appId}`。
- 同步更新类方法清单、落盘链路说明及踩坑记录；未新增 HTTP 接口，后续业务调用方需传入真实 `app.id`。

### 验证（Verified，2026-11-26）

| 检查项 | 结果 |
|---|---|
| `mvnw -B test "-Dtest=AiCodeGeneratorFacadeSaveTest,AiCodeGeneratorFacadeStreamTest"`（JDK 21） | 主代码及测试编译通过；`Tests run: 14, Failures: 0, Errors: 0`，BUILD SUCCESS（21.744 s） |
| 验证范围 | Mock AI 服务，不调用 DeepSeek、不访问数据库、不启动服务；测试目录由已有 `@AfterEach` 清理 |

### 修复（Fixed，2026-11-25）

#### Long 类型 id 前端精度丢失

- `config/JsonConfig.java`：新增全局 JSON 配置，注册 `JsonMapperBuilderCustomizer`，通过 `SimpleModule` 为 `Long` / `long` 绑定
  Jackson 3 `ToStringSerializer`，所有 `Long` 字段响应时序列化为字符串
- 修复现象：查看接口能看到应用，回传 id 调 `PUT /api/app/update` 却返回 `10001 应用不存在`；根因为雪花 ID 超出 JS 安全整数范围，
  前端解析后被四舍五入（见 [pitfalls.md](pitfalls.md) P-26）
- 反序列化未改动：前端回传字符串或数字 id 均可绑定到 `Long`；分页 `total` 等 `Long` 字段同样变为字符串

### 验证（Verified，2026-11-25）

| 检查项 | 结果 |
|---|---|
| `mvnw -B -q compile`（JDK 21） | 编译通过，`JsonMapperBuilderCustomizer` / `tools.jackson` 包路径正确 |
| `mvnw spring-boot:run` 后 `GET /api/chatHistory/page?pageNumber=1&pageSize=2` | `{"pageNumber":"1","pageSize":"2","records":[],"totalPage":"0","totalRow":"0"}`，`Long` 字段均为字符串 |
| 验证后服务关闭 | Maven 父进程与 Java 进程已停止，8123 端口已释放 |

### 新增（Added，2026-11-19）

#### 应用模块（App）业务接口

- `AppController`：删除生成器产出的裸 CRUD（`save` / `remove/{id}` / `update` / `list` / `getInfo/{id}` / `page`，无鉴权、不套 `Result`、
  不绑定当前用户），按 User 模块风格重写为 10 个接口，均返回 `Result`：
  - 用户（`@AuthCheck`）：`POST /app/add`、`PUT /app/update`、`DELETE /app/delete/{id}`、`GET /app/get/vo/{id}`、
    `GET /app/my/list/page/vo`、`GET /app/good/list/page/vo`
  - 管理员（`@AuthCheck(mustRole = ADMIN)`）：`DELETE /app/admin/delete/{id}`、`PUT /app/admin/update`、
    `GET /app/admin/list/page/vo`、`GET /app/admin/get/vo/{id}`
  - 用户修改 / 删除先校验应用存在（`10001`）且 `userId` 为当前用户（`40300 只能操作自己的应用`）
  - 用户两个分页接口 `pageSize > 20` 返回 `40000`；只开放 `appName` 条件，`userId` / `priority` 由后端固定（自己的 / 精选 `99`）
  - 更新时写入 `editTime = now()`；`updateById` 忽略 `null` 字段，管理员更新只改传入的 `appName` / `cover` / `priority`
- `model/dto/`：新增 `AppAddRequest`（`initPrompt`）、`AppUpdateRequest`（`id` / `appName`）、`AppAdminUpdateRequest`
  （`id` / `appName` / `cover` / `priority`）、`AppQueryRequest`（`extends PageQuery`，除时间外的全部字段）
- `model/vo/AppVo.java`：新增应用视图，含 `UserVo user`（脱敏创建者信息），不返回 `editTime` / `isDelete`
- `AppService` / `AppServiceImpl`：新增 `createApp`（`initPrompt` 必填；`appName` 取 prompt 前 12 字，`codeGenType` 暂固定
  `multi_file`，`priority` 默认 `0`）、`getAppVo`、`getAppVoList`（`listByIds` 一次查出创建者，避免 N+1）、`getQueryWrapper`
  （`eq` / `like` 全部用方法引用 + `isEffective` 条件，空值不参与；默认 `createTime` 倒序）
- `AppConstant`：新增 `USER_APP_MAX_PAGE_SIZE = 20`、`DEFAULT_APP_NAME_LENGTH = 12`
- 管理员分页不受 20 条限制，但仍受 `PageQuery.MAX_PAGE_SIZE = 100` 全局上限约束

### 验证（Verified，2026-11-19）

| 检查项 | 结果 |
|---|---|
| `mvnw -q -DskipTests compile`（JDK 21） | 编译通过 |
| `mvnw spring-boot:run` 后用两个测试账号（`apptest01` 普通用户、`apptest02` 直连库改为 admin）跑 22 步接口脚本 | 全部符合预期：未登录创建 `40100`；空 `initPrompt` `40000`；创建 / 改名 / 详情 / 分页成功，详情带 `user`；他人改名、删除 `40300`；`pageSize=21` `40000`；普通用户调管理员分页 `40300`；管理员改 `priority=99` 后精选列表命中；管理员按 `codeGenType` + `initPrompt` 模糊查询命中；管理员删除、本人删除成功，删除后详情 `10001` |
| 验证后服务关闭 | Maven 父进程与 Java 进程已停止，8123 端口已释放 |

### 变更（Changed，2026-11-17）

#### 代码解析 / 落盘改为执行器方案

- 新增 `core/parser/` 包，按「策略 + 模板方法 + 执行器」拆分原 `CodeParser` / `CodeFileSaver` 中的重复逻辑：
  - `CodeParser<T>`（接口）：`parseCode(String)`，代码块正则与 `extractCode` / `extractDescription` 以常量与 `default` 方法共享
  - `HtmlCodeParser` / `MultiFileCodeParser`：分别解析为 `HtmlCodeResult` / `MultiFileCodeResult`，规则与原实现一致
  - `CodeParserExecutor.executeParser(String, CodeGenTypeEnum)`：按类型选择解析器
  - `CodeFileSaverTemplate<T>`（抽象类）：`final saveCode(T)` 固定「校验非空 → 建 `{bizType}_{雪花ID}` 目录 → 写文件」，子类实现
    `getCodeType()` / `saveFiles(...)`
  - `HtmlCodeFileSaverTemplate` / `MultiFileCodeFileSaverTemplate`：分别写 `index.html` 与 `index.html` / `style.css` / `script.js`
  - `CodeFileSaverExecutor.executeSaver(Object, CodeGenTypeEnum)`：按类型选择保存器
- 删除 `core/CodeParser.java`、`core/CodeFileSaver.java`
- 同类型的解析器与保存器合并为一个处理器，便于按类型阅读：`HtmlCodeParser` + `HtmlCodeFileSaverTemplate` → `HtmlCodeHandler`，
  `MultiFileCodeParser` + `MultiFileCodeFileSaverTemplate` → `MultiFileCodeHandler`（`extends CodeFileSaverTemplate<T> implements CodeParser<T>`）；
  两个执行器改为持有处理器，对外方法不变
- 保存相关类单独成包：`CodeFileSaverTemplate` / `CodeFileSaverExecutor` 由 `core/parser/` 移到新建的 `core/saver/`，类内容不变；
  `core/parser/` 只留解析器接口、`CodeParserExecutor` 与两个处理器；处理器、门面类改为从 `core.saver` 导入
- 处理器单独成包：`HtmlCodeHandler` / `MultiFileCodeHandler` 由 `core/parser/` 移到新建的 `core/handler/`，类内容不变；
  `core/parser/` 只留 `CodeParser` + `CodeParserExecutor`，`core/saver/` 只留 `CodeFileSaverTemplate` + `CodeFileSaverExecutor`
- 两个执行器的私有字段改为抽象类型：`CodeParserExecutor` 持有 `CodeParser<HtmlCodeResult>` / `CodeParser<MultiFileCodeResult>`，
  `CodeFileSaverExecutor` 持有 `CodeFileSaverTemplate<HtmlCodeResult>` / `CodeFileSaverTemplate<MultiFileCodeResult>`；`execute*` 方法只调用接口 / 模板方法，
  具体处理器类只出现在字段初始化的 `new` 中
- `AiCodeGeneratorFacade`：同步入口改调 `CodeFileSaverExecutor`；流式两个私有方法合并为 `processCodeStream(Flux<String>, CodeGenTypeEnum)`，
  类型不支持时仍在调用时同步抛 `BizException`，模型调用仍延迟到订阅时；解析 / 保存异常只记 `error` 日志，不影响流
- `src/test/.../core/AiCodeGeneratorFacadeSaveTest.java`：新增门面同步入口单元测试（`MockitoExtension` 模拟 `AiCodeGeneratorService`，
  不调用模型），共 5 例：HTML 写出 `index.html` 且目录前缀为 `html_`、多文件写出三个文件且内容一致、多文件缺失代码块写空文件、
  AI 返回 `null` 抛 `BizException` 且不建目录、类型为 `null` 抛 `BizException` 且不调用 AI 服务；测试新建的输出目录在 `@AfterEach` 中删除

### 验证（Verified，2026-11-17）

| 检查项 | 结果 |
|---|---|
| `mvnw -q test "-Dtest=AiCodeGeneratorFacadeStreamTest"`（JDK 21，Mock） | 编译通过，5 例无失败；未启动服务 |
| 合并为 `*CodeHandler` 后 `mvnw -B test "-Dtest=AiCodeGeneratorFacadeStreamTest"` | `Tests run: 5, Failures: 0, Errors: 0`（6.93 s），BUILD SUCCESS；未启动服务 |
| 拆出 `core/saver/` 后 `mvnw -B test "-Dtest=AiCodeGeneratorFacadeStreamTest"` | `Tests run: 5, Failures: 0, Errors: 0`（5.02 s），BUILD SUCCESS；未启动服务 |
| 拆出 `core/handler/` 后 `mvnw -B test "-Dtest=AiCodeGeneratorFacadeStreamTest"` | `Tests run: 5, Failures: 0, Errors: 0`（5.71 s），BUILD SUCCESS；未启动服务 |
| 执行器字段改为接口 / 模板类型后 `mvnw -B test "-Dtest=AiCodeGeneratorFacadeStreamTest"` | `Tests run: 5, Failures: 0, Errors: 0`（4.99 s），BUILD SUCCESS；未启动服务 |
| `mvnw -B test "-Dtest=AiCodeGeneratorFacadeSaveTest,AiCodeGeneratorFacadeStreamTest"`（同步 + 流式，Mock） | `Tests run: 10, Failures: 0, Errors: 0`（Save 5 例 5.57 s / Stream 5 例 0.12 s），BUILD SUCCESS；不调用 DeepSeek；未启动服务 |
| `mvnw -B test "-Dtest=AiCodeGeneratorFacadeTest#generateAndSaveCode+testGenerateAndSaveCode"`（同步，真实调用 DeepSeek；同步生成暂无 HTTP 接口，以 `@SpringBootTest` 代替启动服务） | `Tests run: 2, Failures: 0, Errors: 0`（25.46 s），上下文启动 3.52 s；生成 `multi_file_2122678221318844416/`（`index.html` 587 B / `style.css` 1052 B / `script.js` 658 B）与 `html_2122678286108258304/`（`index.html` 1720 B），文件首行均为代码、无 ```` ``` ```` 残留；测试 JVM 已退出，8123 未被占用 |

### 新增（Added，2026-11-16）

#### AI 代码生成服务工厂

- `ai/AiCodeGeneratorServiceFactory.java`：改为 `@Configuration`，注入自动装配的 `ChatModel`，`@Bean aiCodeGeneratorService()`
  通过 `AiServices.builder(AiCodeGeneratorService.class).chatModel(chatModel).build()` 创建 AI Service 代理

#### AI 结构化输出

- `ai/model/HtmlCodeResult.java`：新增单文件生成结果（Lombok `@Data`），字段 `htmlCode` / `description`
- `ai/model/MultiFileCodeResult.java`：新增多文件生成结果，字段 `htmlCode` / `cssCode` / `jsCode` / `description`
- 两个类及其字段均标注 LangChain4j `@Description`，描述文本会进入模型收到的 JSON 格式说明

#### 生成代码落盘

- `core/CodeFileSaver.java`：新增代码文件保存器（静态工具类），根目录取 `AppConstant.CODE_OUTPUT_ROOT_DIR`（`user.dir/tmp/code_output`，
  `tmp` 已被 `.gitignore` 忽略）
  - `saveHtmlCodeResult(HtmlCodeResult)`：写 `index.html`，返回所在目录 `File`
  - `saveMultiFileCodeResult(MultiFileCodeResult)`：写 `index.html` / `style.css` / `script.js`（与多文件系统提示词约定的文件名一致）
  - 每次保存新建唯一目录 `{bizType}_{雪花ID}`，`bizType` 取 `CodeGenTypeEnum` 的 `value`（`html` / `multi_file`）
  - Hutool `FileUtil.writeString` 按 UTF-8 写入，字段为 `null` 时写空文件
  - 由 `AiCodeGeneratorFacade` 调用（见下）

#### 代码生成门面

- `core/AiCodeGeneratorFacade.java`：新增门面类（`@Service`），组合「AI 生成」与「落盘」两个子系统，对外只暴露一个入口
  - `generateAndSaveCode(String userMessage, CodeGenTypeEnum)`：按类型分发，`HTML` → `generateHtmlCode` + `saveHtmlCodeResult`，
    `MULTI_FILE` → `generateMultiFileCode` + `saveMultiFileCodeResult`，返回保存目录 `File`
  - 类型为 `null` 抛 `BizException(BAD_REQUEST, "生成类型为空")`；`VUE_PROJECT` 暂不支持，抛 `BAD_REQUEST`
  - 保存后 `info` 日志输出目录绝对路径
- `src/test/.../core/AiCodeGeneratorFacadeTest.java`：新增端到端测试（真实调用 DeepSeek），`generateAndSaveCode` 用多文件模式生成并断言
  `index.html` 已落盘；`testGenerateAndSaveCode` 用 HTML 模式生成，断言返回目录非 null

#### AI 流式输出

- `pom.xml`：新增 `dev.langchain4j:langchain4j-reactor`（`${langchain4j.version}`），使 AI Service 方法可返回 `Flux<String>`
- `AiCodeGeneratorService`：新增 `Flux<String> generateHtmlCodeStream(String)` / `Flux<String> generateMultiFileCodeStream(String)`，
  分别复用 HTML / 多文件系统提示词；流式不做结构化解析，返回模型原始文本片段（Markdown 代码块）
- `AiCodeGeneratorServiceFactory`：`AiServices.builder` 增加 `.streamingChatModel(streamingChatModel)`；同一代理中返回 POJO 的方法
  走 `ChatModel`，返回 `Flux` 的方法走 `StreamingChatModel`
- `streaming-chat-model` 不配置 `response-format`：流式结果为原始文本，且 LangChain4j 不追加 JSON 格式说明，开启 `json_object` 只会得到
  JSON 片段（见 [pitfalls.md](pitfalls.md) P-25 第 4 点）
- `AiCodeGeneratorServiceTest`：新增 `generateHtmlCodeStream` / `generateMultiFileCodeStream`，`collectList().block()` 收集片段，
  断言拼接结果非空
- 流式结果由门面解析落盘（见下「流式生成落盘」）；暂无 SSE 接口

#### 流式生成落盘

- `core/CodeParser.java`：新增代码解析器（静态工具类），按 Markdown 代码块语言标记提取代码
  - `parseHtmlCode(String)` → `HtmlCodeResult`：取首个 ```` ```html ```` 块；无该块时整段文本作为 `htmlCode`
  - `parseMultiFileCode(String)` → `MultiFileCodeResult`：分别取 ```` ```html ```` / ```` ```css ```` / ```` ```js ````（兼容
    `javascript`）块，缺失字段为 `null`
  - `description` 取剥离全部代码块后剩余的说明文字
- `AiCodeGeneratorFacade`：新增 `Flux<String> generateAndSaveCodeStream(String userMessage, CodeGenTypeEnum)`，类型分发与异常同
  `generateAndSaveCode`；片段原样透传给下游，`doOnNext` 拼接，`doOnComplete` 时经 `CodeParser` 封装为 `HtmlCodeResult` /
  `MultiFileCodeResult` 并调用 `CodeFileSaver` 保存；`Flux.defer` 保证每次订阅使用独立拼接缓冲；解析 / 保存异常以 `onError` 传给订阅方
- `AiCodeGeneratorFacadeTest`：新增 `generateAndSaveHtmlCodeStream` / `generateAndSaveMultiFileCodeStream`，`collectList().block()`
  等待流结束，断言拼接结果非空
- `src/test/.../core/AiCodeGeneratorFacadeStreamTest.java`：新增门面流式单元测试（`MockitoExtension` 模拟 `AiCodeGeneratorService`，
  不调用模型），共 5 例：HTML / 多文件片段原样透传且落盘内容与代码块一致（代码块标记跨片段拆分）、流异常时错误透传且不落盘、
  不订阅不调用 AI 服务、类型为 `null` 抛 `BizException`；测试新建的输出目录在 `@AfterEach` 中删除
- 文档：`project-guide.md` 5.1 的「当前调用入口」「运行测试」补充该测试类；[pitfalls.md](pitfalls.md) P-25 补充 `CodeParser` 对代码块
  标记的依赖，以及 Mock 测试无法发现提示词变化、改提示词后需跑真实流式用例

#### 项目讲解文档

- `docs/project-guide.md`：新增项目讲解，按「通用请求链路 → 注册 / 登录 / 鉴权 / 注销主线 → AI 代码生成链路」串联现有功能，
  附 PowerShell 端到端演示脚本、未打通环节（应用 / 对话历史 / AI 接口）与现存问题清单
- `docs/file-class-reference.md`：目录结构登记 `project-guide.md`；3.10 注销未登录返回码由 `40100` 更正为 `10003`
  （与 `UserServiceImpl#userLogout` 的 `OPERATION_NOT_ALLOWED` 一致）
- 文档维护约定：`project-guide.md` 纳入 docs 同步范围（共四份），有功能 / 链路新增才更新，无新增不改

### 变更（Changed，2026-11-16）

- `AiCodeGeneratorService`：`generateHtmlCode` 返回类型 `String` → `HtmlCodeResult`，`generateMultiFileCode` 返回类型
  `String` → `MultiFileCodeResult`；LangChain4j 据返回类型在 user 消息末尾追加 `You must answer strictly in the following JSON
  format: {...}`，再把模型输出的 JSON 解析为 POJO（当前未配置 `response-format`，靠提示词约束，风险见
  [pitfalls.md](pitfalls.md) P-25）
- `AiCodeGeneratorServiceTest`：两个用例改为接收 POJO，断言结果非 null
- `application-local.yml`：`chat-model` 新增 `response-format: json_object`，请求体携带 `response_format: {type: json_object}`，
  由 DeepSeek 接口层保证输出合法 JSON；同时写了 `strict-json-schema: true`，该项仅在 `json_schema` 模式下起作用，当前无效果

### 修复（Fixed，2026-11-16）

- `ai/AiCodeGeneratorService.java`：两处 `@SystemMessage(value = "prompt/...txt")` 改为 `fromResource`，修复系统提示词被当成
  路径字符串原文发送的问题（见 [pitfalls.md](pitfalls.md) P-24）

### 验证（Verified，2026-11-16）

| 检查项 | 结果 |
|---|---|
| `mvnw spring-boot:run`（JDK 21） | `Started ZhAiCodeMptherApplication in 2.582 seconds`，`aiCodeGeneratorService` Bean 创建无报错 |
| 验证后服务关闭 | 8123 端口已释放，Maven 父进程已停止 |
| `mvnw -B test -Dtest=AiCodeGeneratorServiceTest`（结构化输出） | `Tests run: 2, Failures: 0`，耗时 28.34 s |
| 请求日志 | 两个用例的 user 消息均追加 JSON 格式说明，字段与 `@Description` 文本一致 |
| 响应日志 | 单文件用例返回裸 JSON；多文件用例返回 ```` ```json ```` 包裹的 JSON，均解析成功 |
| `mvnw -B -q compile`（新增 `CodeFileSaver` 后） | 编译通过，退出码 0；未做落盘运行测试 |
| 加 `response-format: json_object` 后再跑同一测试 | `Tests run: 2, Failures: 0`（34.05 s）；请求体含 `"response_format" : {"type" : "json_object"}`，两次响应 `content` 均以 `{` 开头、无代码块包裹 |
| `mvnw -B test -Dtest=AiCodeGeneratorFacadeTest`（门面端到端） | `Tests run: 1, Failures: 0`（9.91 s）；生成 `tmp/code_output/multi_file_2122295850417446912/`，含 `index.html`（664 B）/ `style.css`（781 B）/ `script.js`（550 B）；8123 未被占用 |
| 补充 HTML 用例后再跑 `AiCodeGeneratorFacadeTest` | `Tests run: 2, Failures: 0`（22.30 s）；生成 `multi_file_2122298963454984192/`（`index.html` 604 B / `style.css` 948 B / `script.js` 689 B）与 `html_2122299003808382976/`（`index.html` 1748 B）；8123 未被占用 |
| `mvnw -B test "-Dtest=AiCodeGeneratorServiceTest#generateHtmlCodeStream+generateMultiFileCodeStream"`（流式） | `Tests run: 2, Failures: 0`（26.65 s）；`langchain4j-reactor:1.23.0-beta33` 下载成功；两次请求体均含 `"stream" : true`、无 `response_format`；8123 未被占用 |
| `mvnw -B test "-Dtest=AiCodeGeneratorFacadeTest#generateAndSaveHtmlCodeStream+generateAndSaveMultiFileCodeStream"`（流式落盘） | `Tests run: 2, Failures: 0`（16.49 s）；日志「HTML 代码（流式）已保存」「多文件代码（流式）已保存」；生成 `html_2122351779901038592/`（`index.html` 1587 B）与 `multi_file_2122351799647821824/`（`index.html` 597 B / `style.css` 946 B / `script.js` 766 B），文件首行均为代码、无 ```` ``` ```` 残留；8123 未被占用 |
| `mvnw -B test "-Dtest=AiCodeGeneratorFacadeStreamTest"`（流式单元测试，Mock） | `Tests run: 5, Failures: 0, Errors: 0`（8.07 s）；不调用 DeepSeek；8123 未被占用 |

### 新增（Added，2026-11-15）

#### LangChain4j 依赖

- `pom.xml`：新增属性 `langchain4j.version=1.23.0-beta33`，两个 starter 共用
- `pom.xml`：新增 `dev.langchain4j:langchain4j-open-ai-spring-boot4-starter`（OpenAI 兼容协议模型自动配置，传递
  `langchain4j-open-ai:1.23.0` / `langchain4j-core:1.23.0` / `langchain4j-http-client-spring-boot4-restclient`）
- `pom.xml`：新增 `dev.langchain4j:langchain4j-spring-boot4-starter`（`@AiService` 声明式自动配置，传递 `langchain4j:1.23.0`）
- 选用 `-spring-boot4-starter` 后缀而非教程常见的 `-spring-boot-starter`，原因见 [pitfalls.md](pitfalls.md) P-09 第 4 点
- 未配置 `langchain4j.open-ai.*.api-key` 时不创建 `ChatModel` Bean，应用照常启动

#### LangChain4j DeepSeek 配置

- `application-local.yml`（已被 `.gitignore` 忽略）：新增 `langchain4j.open-ai.chat-model.*` 与
  `langchain4j.open-ai.streaming-chat-model.*`，`base-url=https://api.deepseek.com`、`model-name=deepseek-flash`、
  `max-tokens=8192`、`log-requests/log-responses=true`
- `api-key` 写为 `${DEEPSEEK_API_KEY:your-deepseek-api-key}`：优先读环境变量，未设置时为占位值（应用可启动，调用模型会鉴权失败）
- `model-name` 由 `deepseek-chat` 改为 `deepseek-flash`（DeepSeek-V4.1-Flash）：`deepseek-chat` / `deepseek-reasoner` 已于
  2026-07-24 停用；`deepseek-flash` 默认开启思考模式（`reasoning_effort=high`），思维链经 `reasoning_content` 返回

### 验证（Verified，2026-11-15）

| 检查项 | 结果 |
|---|---|
| `mvnw -B -DskipTests compile` | BUILD SUCCESS |
| `mvnw -B -o dependency:tree -Dincludes=dev.langchain4j` | 只出现两个 `spring-boot4` starter，核心库均为 `1.23.0` |
| `mvnw -B -o spring-boot:run` | `Started ZhAiCodeMptherApplication in 2.445 seconds`，无自动配置报错 |
| `GET /api/health/check` | 200，`data:"ok"` |
| 验证后服务关闭 | 8123 端口已释放，Maven 父 JVM 已停止 |
| 加入 DeepSeek 配置后 `spring-boot:run --debug` | `Started ZhAiCodeMptherApplication in 2.341 seconds`；`OpenAiAutoConfiguration#openAiChatModel` / `#openAiStreamingChatModel` matched |

### 新增（Added，2026-11-13）

#### 获取当前登录用户

- `UserService`：新增 `User getLoginUser(HttpServletRequest request)`
- `UserServiceImpl#getLoginUser`：从 Session 读取 `UserConstant.USER_LOGIN_STATE`，为空或无 id 时抛
  `BizException(UNAUTHORIZED, "用户未登录")`；再按 id 查库返回最新数据，查不到同样视为未登录
- `UserController`：新增 `GET /api/user/get/login`，返回 `Result<LonginUserVo>`（经 `loginUserVo` 脱敏）

#### 用户注销

- `UserService`：新增 `boolean userLogout(HttpServletRequest request)`
- `UserServiceImpl#userLogout`：Session 中无 `USER_LOGIN_STATE` 时抛 `BizException(UNAUTHORIZED, "用户未登录")`，否则
  `removeAttribute` 清除登录态并返回 `true`
- `UserController`：新增 `POST /api/user/logout`，返回 `Result<Boolean>`

#### AOP 依赖

- `pom.xml`：新增 `org.springframework.boot:spring-boot-starter-aspectj`（版本由 parent 管理，4.1.2），传递
  `spring-aop:7.0.10` + `aspectjweaver:1.9.25.1`；Boot 4 中原 `spring-boot-starter-aop` 已更名，见 [pitfalls.md](pitfalls.md) P-09

#### Controller 日志切面

- `src/main/java/com/zh/zhaicodempther/aop/ControllerLogAspect.java`：新增 `@Aspect` 环绕通知，切入点
  `execution(* com.zh.zhaicodempther.controller..*(..))`
  - 正常调用 `info`：`[HTTP 方法 URI] 类#方法 | 参数 | 返回 | 耗时`；异常 `warn`：记录异常类型与信息后原样抛出
  - 参数按名称组装，跳过 `ServletRequest/Response`、`HttpSession`、`BindingResult`、流；`MultipartFile` 只记文件名与大小
  - key 含 `password` 的字段脱敏为 `******`；单段超过 2000 字符截断
  - 序列化用容器内 Jackson 3 `ObjectMapper`（Hutool 无法序列化 record，见 [pitfalls.md](pitfalls.md) P-23）
  - `@Order(1)`，位于权限切面外层，鉴权失败也会记录

#### 注解式权限控制

- `annotation/AuthCheck.java`：新增权限注解，`mustRole` 为 `UserRoleEnum`（默认 `USER`，即登录即可），可标注在方法或类上，方法优先
- `aop/AuthCheckAspect.java`：新增权限切面（`@Order(2)`），切入点 `@annotation(AuthCheck) || @within(AuthCheck)`；
  通过 `UserService#getLoginUser` 取当前用户（未登录 `40100`），角色等级不足或未知角色 `40300`
- `UserRoleEnum`：新增 `level` 字段（`USER=10`、`ADMIN=100`）与 `hasPermission(required)`，高等级自动拥有低等级权限；新增角色只需加枚举常量
- `UserController`：生成的 CRUD 接口 `save` / `remove` / `update` / `list` / `getInfo` / `page` 加
  `@AuthCheck(mustRole = UserRoleEnum.ADMIN)`，仅管理员可访问（原先任何人可读写全部用户数据）

#### 脱敏用户查询（user / admin 均可访问）

- `UserService` / `UserServiceImpl`：新增 `getUserVo(User)`、`getUserVoList(List<User>)`，只复制 `UserVo` 字段（不含
  `userPassword` / `isDelete` / `editTime` / `updateTime`）
- `UserController`：新增 `GET /api/user/get/vo/{id}`（`Result<UserVo>`，用户不存在 → `10001`）与
  `GET /api/user/list/page/vo`（`PageQuery` 接参，返回 `Result<PageResult<UserVo>>`），均标注 `@AuthCheck`

### 验证（Verified，2026-11-13）

| 检查项                        | 结果            |
|----------------------------|---------------|
| `mvnw -B -o -DskipTests compile` | BUILD SUCCESS（获取登录用户、注销各编译一次） |
| `mvnw compile dependency:tree`（过滤 aspectj） | BUILD SUCCESS，`spring-boot-starter-aspectj:4.1.2` → `spring-aop` + `aspectjweaver` |
| `GET /api/demo/page?pageNum=1&pageSize=2` | 200，切面日志含参数 `query`、完整 `Result` 返回值与耗时 |
| `POST /api/user/login`（不存在的账号） | 400，切面 `warn` 日志含 `BizException`，`userPassword` 显示为 `******` |
| 验证后服务关闭 | 8123 端口已释放 |
| 未登录 `GET /api/user/list` | 400 + `40100 用户未登录` |
| 普通用户 `authtest01` 登录后 `GET /api/user/list`、`/user/getInfo/1` | 400 + `40300 没有操作权限`，日志切面记录拒绝 |
| 普通用户 `GET /api/user/get/login`（无注解） | 200，正常返回 |
| 管理员放行路径（`authtest01` 的 `userRole` 改为 `admin`） | `GET /api/user/list`、`/user/getInfo/{id}` 均 200 返回数据；注销后再访问 `list` → `40100` |
| 未登录 `GET /api/user/get/vo/{id}` | 400 + `40100` |
| 普通用户 `authtest02` / 管理员 `authtest01` 访问 `get/vo/{id}`、`list/page/vo?pageNum=1&pageSize=2` | 均 200，`total:4`，响应不含 `userPassword` / `isDelete` |
| `GET /api/user/get/vo/1`（不存在） | 400 + `10001 用户不存在` |

### 新增（Added，2026-11-12）

#### 代码生成器

- `src/main/java/com/zh/zhaicodempther/generator/MyBatisFlexGenerator.java`：新增 MyBatis-Flex 代码生成器，采用官方模板写法（
  `HikariDataSource` + `GlobalConfig` + `Generator`），独立 `main`，不注册 Bean、不参与应用启动
  - 数据源用 Hutool `YamlUtil` 读取 classpath 的 `application.yml`（`spring.datasource.url/username/password`），不硬编码账号口令
  - `setGenerateTable("user", "app", "chat_history")` 只生成三张表；去掉该行则生成全库
  - 生成 entity / mapper / service / serviceImpl / controller，`basePackage` 为 `com.zh.zhaicodempther.genresult`
    ，其下使用官方默认子包（`entity` / `mapper` / `service` / `service.impl` / `controller`）
  - Lombok + JDK 21；`setLogicDeleteColumn("isDelete")` 使 `isDelete` 列生成 `@Column(isLogicDelete = true)`
  - 官方默认 `overwriteEnable=false`，同名文件（含现有 `UserController`）自动跳过
  - 类说明见 [file-class-reference.md](file-class-reference.md) 3.16，逻辑删除列名大小写坑见 [pitfalls.md](pitfalls.md)
    P-19

### 修复（Fixed，2026-11-12）

#### 持久层依赖与启动失败

- `pom.xml`：新增 `org.springframework.boot:spring-boot-starter-jdbc`（Boot 4 的 `DataSourceAutoConfiguration` 在
  `spring-boot-jdbc` 模块，缺该 starter 时没有 `DataSource` / `spring-jdbc` / `spring-tx`）
- `pom.xml`：`mybatis-flex-spring-boot3-starter:1.11.0` 换为 `mybatis-flex-spring-boot4-starter:1.11.8`（Boot 4 专用自动配置，传递
  `mybatis-spring:4.0.0`）；`mybatis-flex-codegen` 同步升到 1.11.8
- 修复启动报错 `NoSuchBeanDefinitionException: No qualifying bean of type ... AppMapper`
  ，根因与验证见 [pitfalls.md](pitfalls.md) P-21

#### 错误码

- `ErrorCode`：新增用户域错误码 `USER_NAME_DUPLICATE(11001)` / `USER_NAME_NOT_FOUND(11002)` / `PASSWORD_ERROR(11003)`
  ；修正其插入位置（原写在常量列表结束符 `;` 之后导致编译失败）及与 10001~10003 重复的问题

#### 接口路径冲突

- `UsersController`：`@RequestMapping("/user")` → `"/users"`，与生成的 CRUD 控制器 `UserController`（`/user`）区分，消除
  `Ambiguous mapping ... /user/page` 启动失败（详见 [file-class-reference.md](file-class-reference.md) 3.10 / 3.10.1）

#### 用户注册查重 SQL 列名错误

- `UserServiceImpl#register`：`queryWrapper.eq("user_account", ...)` → `queryWrapper.eq(User::getUserAccount, ...)`，修复
  `Unknown column 'user_account' in 'where clause'`（表列名为驼峰 `userAccount`，见 [pitfalls.md](pitfalls.md) P-22）

### 验证（Verified，2026-11-12）

| 检查项                                        | 结果                                                                                  |
|--------------------------------------------|-------------------------------------------------------------------------------------|
| `mvnw -DskipTests compile`                 | BUILD SUCCESS（官方模板版重写后再次编译通过）                                                       |
| `Generator#getTables()` 不落盘检查（同参数配置）       | 识别 3 张表；驼峰列名属性名保持；三表 `isDelete` 均标记为逻辑删除                                            |
| `mvnw -B -o clean compile`                 | BUILD SUCCESS（MyBatis-Flex starter 切换后）                                             |
| `mvnw dependency:tree`                     | `mybatis-spring:4.0.0`、`spring-boot-starter-jdbc:4.1.2`、`spring-jdbc:7.0.10`        |
| `mvnw spring-boot:run`                     | 打印 `MyBatisFlex v1.11.8` banner，`appMapper` / `appServiceImpl` 正常创建，无 Bean 缺失、无路径冲突 |
| `GET /api/users/page?pageNum=1&pageSize=5` | 200，`total:30`，返回 id 1~5                                                            |
| `GET /api/user/list`                       | 200，`[]`（Mapper → MySQL 链路打通）                                                       |
| `GET /api/v3/api-docs`                     | 路径中包含 `/users/page`                                                                 |

### 计划中
- 视需要将 `zh.api-doc.*` 改为 `@ConfigurationProperties` 形式并生成配置元数据（获得 IDE 补全）
- 决定错误码与 HTTP 状态的映射方式：当前 5 位业务码使所有错误都返回 HTTP 400，可选方案见 pitfalls P-16

---

## [0.0.1-SNAPSHOT] - 2026-11-08

### 新增（Added）

#### 在线接口文档
- `pom.xml`：引入 `org.springdoc:springdoc-openapi-starter-webmvc-ui:3.2.0`（Spring Boot 4 适配版本）
- `pom.xml`：引入 `com.github.xiaoymin:knife4j-openapi3-ui:4.5.0`（纯静态前端资源）
- `src/main/java/com/zh/zhaicodempther/config/Knife4jConfig.java`：新增 `OpenAPI` 与 `GroupedOpenApi` 两个 Bean
- `application.yml`：新增 `springdoc.*` 配置（`api-docs.path`、`swagger-ui.path`、排序策略、`default-flat-param-object`）
- 文档地址：`http://localhost:8123/api/doc.html`

#### 统一异常处理
- `src/main/java/com/zh/zhaicodempther/exception/ErrorCode.java`：错误码枚举（现为 5 位码：`40000` / `50000` / `10001` 等；`0` 为成功，1xxxx 为业务码）
- `src/main/java/com/zh/zhaicodempther/exception/BizException.java`：业务异常，携带 `ErrorCode`
- `src/main/java/com/zh/zhaicodempther/exception/GlobalExceptionHandler.java`：`@RestControllerAdvice` 全局处理器，覆盖 9 类异常
- `src/main/java/com/zh/zhaicodempther/common/Result.java`：统一响应体（`code` / `message` / `data`）

#### 通用组件
- `src/main/java/com/zh/zhaicodempther/common/PageQuery.java`：新增分页请求封装，含 `pageNum` / `pageSize` / `orderBy`，读取阶段自动纠正越界值（页码默认 1、页大小默认 10、上限 100），提供 `offset()` / `limit()` 便捷方法，字段带 `@Schema` 注解会在 Knife4j 中展示说明
- `src/main/java/com/zh/zhaicodempther/common/PageResult.java`：新增分页结果封装（`total` / `pageNum` / `pageSize` / `list`），提供 `of(...)` / `empty(...)` 工厂方法与 `totalPages()` 总页数计算，集合做了 null 与不可变副本处理
- `src/main/java/com/zh/zhaicodempther/common/DeleteRequest.java`：新增删除请求封装（record），字段 `ids` / `reason`；`ids` 自动去重、不可变，Bean Validation 校验非空 / 非 null / 必须为正整数 / 单次最多 100 条；提供 `of(Long...)`、`isBatch()`、`firstId()`

#### 文档
- `docs/pitfalls.md`：踩坑记录
- `docs/changelog.md`：变更记录（本文件）
- `docs/file-class-reference.md`：文件与类说明

#### 健康检查
- `src/main/java/com/zh/zhaicodempther/controller/HealthController.java`：新增 `GET /api/health/check`，返回纯文本 `ok`
- 说明：该 Controller 由使用者手动添加，文档已同步登记；处理方法当前为 `private`，待改为 `public`（见 pitfalls P-13）

#### 用户分页示例接口
- `src/main/java/com/zh/zhaicodempther/controller/UserController.java`：新增 `GET /api/user/page`，用 30 条内存假数据跑通 `PageQuery` + `PageResult` + `Result` 完整链路，支持 `keyword` 模糊过滤，`@ParameterObject` 使分页字段在 Knife4j 中展开为 `pageNum` / `pageSize` / `orderBy`
- `src/main/java/com/zh/zhaicodempther/model/UserVO.java`：新增用户视图对象（`id` / `name` / `email` / `status` / `createdAt`）

#### 示例接口（Demo）
- `src/main/java/com/zh/zhaicodempther/controller/DemoController.java`：新增三段可复制示例
  - 分页：`GET /api/demo/page`，演示 `PageQuery` + `PageResult` + `Result` 三段式
  - 删除：`DELETE /api/demo/delete`，用 `DeleteRequest` + `@Valid` 演示批量删除与参数校验失败分支
  - 异常：`GET /api/demo/exception/biz|wrap|unexpected`，分别演示«直接抛 BizException»、«catch 后转 BizException 并保留 cause»、«不 catch 交给兜底 handler»

#### 全局跨域
- `src/main/java/com/zh/zhaicodempther/config/CorsConfig.java`：新增全局跨域配置，基于 `CorsFilter` + `FilterRegistrationBean`（`Ordered.HIGHEST_PRECEDENCE`），参数由 `zh.cors.*` 注入，默认任意来源放行
- 选择 `CorsFilter` 而非 `WebMvcConfigurer#addCorsMappings` 的原因：404 / 全局异常响应也能带 CORS 头（见 pitfalls P-18）

### 变更（Changed）

#### 依赖
- `pom.xml`：移除 `com.github.xiaoymin:knife4j-openapi3-jakarta-servlet:4.4.0`（与 Spring Boot 4 不兼容，见 pitfalls P-01）
- `pom.xml`：`cn.hutool:hutool-all:5.8.25` 保持原有版本，仅规范注释与空行格式

#### 配置
- `application.yml`：新增 `zh.api-doc.*`（`title` / `description` / `version` / `contact-name`）
- `application.yml`：新增 `zh.cors.*`（`allowed-origin-patterns` / `allowed-methods` / `allowed-headers` / `exposed-headers` / `allow-credentials` / `max-age`），均带默认值，不配置也可启动
- `Knife4jConfig`：标题、描述、版本、联系人改为通过 `@Value` 从 `zh.api-doc.*` 注入，均带默认值，不配置也能启动

#### 构建环境（本机，非仓库内容）
- `C:\Users\Administrator\.m2\settings.xml`：配置 `aliyun-public` 镜像 + `localRepository=D:\java\Maven\repository`，统一 wrapper / 安装版 Maven / IDEA 三方读取来源（见 pitfalls P-04）
- `.idea/workspace.xml`：`MavenGeneralSettings.userSettingsFile` 由 `D:\java\maven\apache-maven-3.9.12\conf\settings.xml` 改为 `C:\Users\Administrator\.m2\settings.xml`，并显式写入 `localRepository`
- 清理 `~/.m2/wrapper/dists` 下 9 个冗余 Maven 发行版（3.8.1 / 3.9.9 / 3.9.11 / 3.9.12×2 / 3.9.14×2 / 3.9.16×2），回收 146.8 MB
- `C:\Users\Administrator\.m2\repository` 重命名为 `repo.bak` 归档（1.18 GB，保留回滚能力）

### 验证（Verified）
| 检查项 | 结果 |
|---|---|
| `mvnw -DskipTests compile` | BUILD SUCCESS，2.8 s |
| `GET /api/v3/api-docs` | 200，`info.title` 随 `zh.api-doc.title` 变化 |
| `GET /api/doc.html` | 200（Knife4j 界面） |
| `GET /api/webjars/js/*.js` | 200（静态资源在 context-path 下正常） |
| `GET /api/not-exist` | 404 + `{"code":404,"message":"请求的资源不存在","data":null,"success":false}` |
| `GET /api/health/check` | 200，返回 `ok`（`private` 处理方法可用） |
| `GET /api/v3/api-docs` | 已包含 `/health/check`，tag 为 `health-controller` |
| `GET /api/demo/page?pageNum=2&pageSize=5` | 200，`total:12, pageNum:2, pageSize:5`，返回 id 6~10 |
| `DELETE /api/demo/delete {"ids":[1,2,3]}` | 200，`data:3` |
| `DELETE /api/demo/delete {"ids":[1,1,2]}` | 200，`data:2`（自动去重） |
| `DELETE /api/demo/delete {"ids":[]}` | 400 + `ids: 待删除的 ID 列表不能为空` |
| `DELETE /api/demo/delete {"ids":[1,-2]}` | 400 + `ids[1]: ID 必须为正整数` |
| `GET /api/demo/exception/biz?id=999` | 400 + `{"code":10001,"message":"用户不存在，id=999"}` |
| `GET /api/demo/exception/wrap` | 400 + `{"code":50300}`，日志 warn 且带 cause |
| `GET /api/demo/exception/unexpected?index=99` | 400 + `{"code":50000}`，堆栈只进日志 |
| `/api/v3/api-docs` | 含 `/demo/*` 五个路径，`/demo/page` 参数展开为 `pageNum, pageSize, orderBy` |
| `OPTIONS /api/user/page`（带 Origin） | 200，回显 `Allow-Origin`，`Allow-Methods` 为 7 个方法，`Max-Age: 3600` |
| `GET /api/user/page`（带 Origin） | 200，带 `Access-Control-Allow-Origin`，无 `Allow-Credentials`（默认关闭） |
| `GET /api/user/page`（无 Origin） | 不带任何 CORS 头（同源请求不受影响） |
| `GET /api/not-exist`（带 Origin） | 404 + **仍带** `Access-Control-Allow-Origin`（CorsFilter 生效） |
| `DELETE /api/demo/delete`（带 Origin） | 200，`data:2`，跨域 DELETE 正常 |

### 已知限制（Known Limitations）
- 未使用 Knife4j 后端增强：`knife4j.*` 配置不生效（见 pitfalls P-02）
- `zh.api-doc.*` 无 IDE 自动补全（未引入 `spring-boot-configuration-processor`）
