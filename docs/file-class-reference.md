# 项目文件与类说明

> 本文件说明项目目录结构、各文件职责、类与 Bean 的职责边界，以及配置项与对外端点。
> **维护约定**：新增/删除/重命名文件、新增类或 Bean、调整配置项与端点时，同步更新本文件，并在 [changelog.md](changelog.md) 记录变更；若有功能 / 链路新增，同步更新 [project-guide.md](project-guide.md)（无新增则不改）。
>
> 最后更新：2026-12-11（SSE 流内 `event:error` + 全局异常 SSE 守卫 + 代码块围栏容错；记忆窗口 80，批量写入 3～5 文件）

## 一、技术栈

| 项        | 值                                                                                     |
|----------|---------------------------------------------------------------------------------------|
| JDK      | 21（`D:\Java\jdk21`）                                                                   |
| 框架       | Spring Boot 4.1.2 / Spring Framework 7                                                |
| Web      | `spring-boot-starter-webmvc`（Boot 4 起不再叫 `-web`，且**内置 validation**）                   |
| 构建       | Maven Wrapper（Maven 3.10.0）                                                           |
| 数据库驱动    | `mysql-connector-j`（`runtime`）                                                        |
| 持久层      | MyBatis-Flex 1.11.8（`mybatis-flex-spring-boot4-starter`），代码生成用 `mybatis-flex-codegen` |
| 连接池      | HikariCP（版本由 Boot 管理）                                                                 |
| 工具库      | Hutool 5.8.25                                                                         |
| 本地缓存     | Caffeine 3.2.4（版本由 Boot 管理），直接使用 `Caffeine.newBuilder()` 建缓存；未引入 `spring-boot-starter-cache`，无 `@EnableCaching` 注解驱动 |
| 接口文档     | springdoc-openapi 3.2.0 + Knife4j UI 4.5.0                                            |
| AI 框架    | LangChain4j 1.23.0（Spring Boot 4 starter `1.23.0-beta33`，OpenAI 兼容协议 + `@AiService`）；`ReasoningStreamingChatModelConfig` 另手动注册开启思考的推理流式模型 Bean（默认 `zh.reasoning-chat-model.enabled=false`，已接入 3.19 工厂的 Vue 工具模式专用代理（复合缓存 key））；`ai/tools/CodeFileWriteTool` 以 `.tools(...)` 注册单文件与 3～5 文件批量工具     |
| Redis 集成 | `langchain4j-community-redis:1.23.0-beta33`，`RedisConfig` 注册通用 `JedisPooled` 客户端（暂无使用方），`RedisChatMemoryStoreConfig` 注册 `RedisChatMemoryStore` 对话记忆存储；该存储已由 `AiCodeGeneratorServiceFactory` 的 `chatMemoryProvider` 接入 AI 链路（`memoryId` 取 `appId` 字符串），未配置 Redis 时降级为进程内记忆；仍未创建向量存储 |
| 端口 / 上下文 | `8123` / `/api`                                                                       |

## 二、目录结构

```
zh-ai-code-mpther
├── pom.xml                             # 依赖与构建配置
├── mvnw / mvnw.cmd                     # Maven Wrapper 启动脚本
├── .mvn/wrapper/maven-wrapper.properties # wrapper 版本与 Maven 发行版地址
├── docs/                               # 项目文档（本目录）
│   ├── pitfalls.md                     # 踩坑记录
│   ├── changelog.md                    # 变更记录
│   ├── file-class-reference.md         # 本文件
│   └── project-guide.md                # 项目讲解（功能串成完整链路）
├── sql/
│   ├── create_table.sql                # 建表脚本（user / app / chat_history）
│   └── chat_history_upgrade.sql        # 已有历史表升级（手动执行一次）
├── src/main/java/com/zh/zhaicodempther/
│   ├── ZhAiCodeMptherApplication.java  # 启动类
│   ├── ai/
│   │   ├── AiCodeGeneratorService.java        # AI 代码生成服务接口（LangChain4j AI Service）
│   │   ├── AiCodeGeneratorServiceFactory.java # AI 服务工厂（@Configuration，注册代理 Bean + chatMemoryProvider + tools）
│   │   ├── tools/                            # AI 可调用工具（@Tool）
│   │   │   └── CodeFileWriteTool.java        # 单文件 / 3～5 文件批量写入（@ToolMemoryId 隔离，逐项结果）
│   │   └── model/                             # 结构化输出结果（HtmlCodeResult / MultiFileCodeResult）
│   ├── core/
│   │   ├── AiCodeGeneratorFacade.java  # 代码生成门面（按类型生成 + 落盘，同步 / 流式两个入口）
│   │   ├── handler/                    # 按类型的处理器（同类型的解析 + 保存合在一个类）
│   │   │   └── HtmlCodeHandler.java / MultiFileCodeHandler.java
│   │   ├── parser/                     # 解析器接口 + 解析执行器
│   │   │   ├── CodeParser.java
│   │   │   └── CodeParserExecutor.java         # 按类型选择解析器
│   │   └── saver/                      # 文件保存模板 + 保存执行器
│   │       ├── CodeFileSaverTemplate.java      # 保存模板（校验 → 建唯一目录 → 写文件）
│   │       └── CodeFileSaverExecutor.java      # 按类型选择保存器（tmp/code_output/{bizType}_{雪花ID}）
│   ├── annotation/
│   │   └── AuthCheck.java              # 权限校验注解
│   ├── aop/
│   │   ├── AuthCheckAspect.java        # 权限校验切面（@Order(2)）
│   │   └── ControllerLogAspect.java    # Controller 日志切面（参数/返回/耗时，@Order(1)）
│   ├── common/
│   │   ├── DeleteRequest.java             # 删除请求封装
│   │   ├── PageQuery.java               # 分页请求封装
│   │   ├── PageResult.java              # 分页结果封装
│   │   └── Result.java                 # 统一响应体
│   ├── config/
│   │   ├── CorsConfig.java              # 全局跨域配置
│   │   ├── JsonConfig.java              # 全局 JSON 配置（Long 序列化为字符串）
│   │   ├── Knife4jConfig.java          # 接口文档配置
│   │   ├── RedisConfig.java             # 通用 Redis 客户端配置
│   │   ├── RedisChatMemoryStoreConfig.java # Redis 对话记忆存储配置
│   │   └── ReasoningStreamingChatModelConfig.java # DeepSeek 深度推理流式模型配置（默认不启用）
│   ├── controller/
│   │   ├── AppController.java          # 应用管理、SSE 生成与部署（用户 8 个 + 管理员 4 个）
│   │   ├── ChatHistoryController.java  # 应用游标历史、管理员分页（受控只读接口）
│   │   ├── DemoController.java         # 分页/删除/异常示例接口
│   │   ├── FileController.java         # 图片上传与公开访问（/file/upload、/file/images/{filename}）
│   │   ├── HealthController.java       # 健康检查接口
│   │   ├── StaticResourceController.java # 生成网站静态资源预览（/static/{deployKey}/**，先校验应用存在）
│   │   ├── UserController.java         # 用户 CRUD 接口（生成，路径 /user）
│   │   └── UsersController.java        # 用户分页示例接口（路径 /users）
│   ├── mapper/
│   │   ├── AppMapper.java              # 应用 Mapper
│   │   ├── ChatHistoryMapper.java      # 会话历史 Mapper
│   │   └── UserMapper.java             # 用户 Mapper
│   ├── service/
│   │   ├── AppService.java             # 应用服务接口
│   │   ├── ChatHistoryService.java     # 会话历史服务接口
│   │   ├── FileUploadService.java      # 图片校验及本地存储（@Service）
│   │   ├── UserService.java            # 用户服务接口
│   │   └── impl/                       # 三个 ServiceImpl（继承 ServiceImpl<Mapper, Entity>）
│   ├── model/
│   │   ├── UserVO.java                 # 用户视图对象（示例）
│   │   ├── dto/                        # app/ 请求；chatHistory/ 含 ChatHistoryAppQueryRequest / ChatHistoryQueryRequest
│   │   ├── enums/                      # UserRoleEnum / CodeGenTypeEnum（含 OutputMode 落盘方式）/ ChatHistoryMessageTypeEnum
│   │   ├── vo/                         # 视图对象（含 AppVo / ChatHistoryVo / ChatHistoryPageVo）
│   │   └── entity/                     # 实体（App / ChatHistory / User）
│   ├── exception/
│   │   ├── ErrorCode.java              # 错误码枚举
│   │   ├── BizException.java           # 业务异常
│   │   └── GlobalExceptionHandler.java # 全局异常处理器
│   └── generator/
│       └── MyBatisFlexGenerator.java   # MyBatis-Flex 代码生成器（main 直接运行）
├── src/main/resources/
│   ├── application.yml                 # 应用配置
│   └── prompt/                         # AI 系统提示词（html / multi-file / vue-project 三份，vue 含 appDir 模板变量）
└── src/test/java/com/zh/zhaicodempther/
    ├── ZhAiCodeMptherApplicationTests.java # 上下文加载测试
    ├── core/AiCodeGeneratorFacadeTest.java # 门面端到端测试（同步 / 流式生成 + 落盘，真实调用 DeepSeek）
    ├── core/AiCodeGeneratorFacadeSaveTest.java   # 门面同步单元测试（Mock AI 服务，校验保存执行器落盘 / 空结果 / 空类型）
    ├── core/AiCodeGeneratorFacadeStreamTest.java # 门面流式单元测试（Mock AI 服务，校验透传 / 解析落盘 / 异常 / 工具模式校验，12 例）
    ├── core/parser/CodeParserTest.java   # 代码块围栏容错、截断兜底与诊断串（8 例）
    ├── controller/AppControllerStreamErrorTest.java # SSE 流内 error 事件与 done 互斥（3 例）
    ├── exception/GlobalExceptionHandlerTest.java # SSE 响应下跳过 JSON 错误体（3 例）
    ├── controller/FileUploadAndAppUpdateTest.java # 上传 URL → 图片访问 → 封面更新，20 个隔离用例
    ├── service/impl/AppServiceImplDeployTest.java # HTTP 部署与服务测试（Mock 登录和数据库，真实复制隔离文件）
    ├── service/impl/ChatHistoryServiceImplTest.java # 历史服务、游标及 SQL 条件（12 例）
    ├── service/impl/AppServiceImplChatHistoryTest.java # 流式持久化及关联删除（14 例）
    ├── controller/ChatHistoryControllerTest.java # MockMvc + 真实权限切面（8 例）
    ├── controller/StaticResourceControllerTest.java # 预览应用存在性闸门（5 例，Mock AppService）
    ├── config/RedisConfigTest.java # 通用 Redis 客户端配置（4 例，模拟构造）
    ├── config/RedisChatMemoryStoreConfigTest.java # 对话记忆存储配置（5 例，模拟构造）
    ├── ai/AiCodeGeneratorServiceFactoryTest.java # 实例缓存、历史回灌与推理代理（4 例，Mock 依赖）
    ├── ai/tools/CodeFileWriteToolTest.java # 单文件与批量工具（13 例，真实写盘到测试应用目录后清理）
    └── ai/AiCodeGeneratorServiceTest.java  # AI 生成测试（真实调用 DeepSeek）
```

## 三、类与 Bean 清单

### 3.1 `ZhAiCodeMptherApplication`
- **路径**：`src/main/java/com/zh/zhaicodempther/ZhAiCodeMptherApplication.java`
- **职责**：`@SpringBootApplication` 启动类，无业务逻辑
- **注意**：所有业务包必须位于 `com.zh.zhaicodempther` 之下，否则扫描不到

### 3.2 `Knife4jConfig`（`@Configuration`）
- **路径**：`src/main/java/com/zh/zhaicodempther/config/Knife4jConfig.java`
- **职责**：提供 OpenAPI 文档元信息与分组

| Bean | 类型 | 作用 |
|---|---|---|
| `customOpenAPI()` | `OpenAPI` | 设置文档标题/描述/版本/联系人，值来自 `zh.api-doc.*`，**会替换 springdoc 默认的 OpenAPI Bean** |
| `allApi()` | `GroupedOpenApi` | 定义分组「全部接口」，扫描 `/**`；与 `springdoc.group-configs` 叠加而非覆盖 |

- **注入方式**：构造器 `@Value("${zh.api-doc.xxx:默认值}")`，字段 `final`；未配置时用默认值，保证开箱可启动
- **扩展点**：多分组按模块加 `GroupedOpenApi`；JWT 鉴权按钮在此加 `Components.addSecuritySchemes(...)`

### 3.3 `Result<T>`（record）
- **路径**：`src/main/java/com/zh/zhaicodempther/common/Result.java`
- **职责**：统一响应体，`code` / `message` / `data` 三字段
- **工厂方法**：`ok()`、`ok(T)`、`fail(ErrorCode)`、`fail(ErrorCode, String)`、`fail(int, String)`
- **注意**：`isSuccess()` 会被 Jackson 序列化成 `success` 字段（见 pitfalls P-10）

### 3.4 `PageQuery`
- **路径**：`src/main/java/com/zh/zhaicodempther/common/PageQuery.java`
- **职责**：分页请求参数封装（`pageNum` / `pageSize` / `orderBy`）
- **用法**：
  - 直接作为接口入参：`GET /api/users/page?pageNum=1&pageSize=20`
  - 作为请求体父类（`class UserQuery extends PageQuery`）或字段
- **默认值与约束**：`pageNum` 默认 1（小于 1 时纠正）、`pageSize` 默认 10（范围 1~`MAX_PAGE_SIZE`=100）、`orderBy` 字符级过滤后返回
- **便捷方法**：`offset()`（`(pageNum-1)*pageSize`，供 SQL `limit offset` 用）、`limit()`（等价 `getPageSize()`）
- **注意**：`offset()` / `limit()` 故意不命名为 `getXxx()`，避免被 Jackson 当作属性序列化；`orderBy` 仅做字符过滤，拼接 SQL 前仍需按实体字段做白名单校验

### 3.5 `PageResult<T>`（record）
- **路径**：`src/main/java/com/zh/zhaicodempther/common/PageResult.java`
- **职责**：分页结果封装，与 `PageQuery` 配套，字段 `total` / `pageNum` / `pageSize` / `list`
- **工厂方法**：
  - `of(list, total, PageQuery)`：页码与页大小取自请求参数，保证响应与请求一致（**推荐**）
  - `of(list, total, pageNum, pageSize)`：后端强制改写分页参数时使用
  - `empty(PageQuery)`：空结果，保留请求分页参数便于前端渲染分页条
- **便捷方法**：`totalPages()`（总页数，向上取整；不命名为 `getXxx`，不会被序列化）
- **防御措施**：紧凑构造器中 `null` 统一转为空集合、非 `null` 做 `List.copyOf` 快照，避免调用方后续修改集合影响响应

### 3.6 `ErrorCode`（enum）
- **路径**：`src/main/java/com/zh/zhaicodempther/exception/ErrorCode.java`
- **职责**：错误码唯一来源，字段 `code` / `message`
- **编码规则（当前实现）**：
  - `0`：成功
  - `40000`~`50300`：HTTP 错误段，按「HTTP 状态 × 100 + 序号」编码（`40000` → 400、`50000` → 500）
  - `10000+`：业务错误码，语义上统一映射为 HTTP 400
- **注意**：`GlobalExceptionHandler` 用 `HttpStatus.resolve(code)` 反查状态，5 位码返回 `null` 而全部回落 400（见 pitfalls P-16）

| 码     | 枚举                       | 含义         |
|-------|--------------------------|------------|
| 0     | `SUCCESS`                | 成功         |
| 40000 | `BAD_REQUEST`            | 请求参数错误     |
| 40100 | `UNAUTHORIZED`           | 未认证或登录已过期  |
| 40300 | `FORBIDDEN`              | 没有操作权限     |
| 40400 | `NOT_FOUND`              | 请求的资源不存在   |
| 40500 | `METHOD_NOT_ALLOWED`     | 请求方法不支持    |
| 41500 | `UNSUPPORTED_MEDIA_TYPE` | 不支持的媒体类型   |
| 50000 | `INTERNAL_SERVER_ERROR`  | 系统内部异常     |
| 50300 | `SERVICE_UNAVAILABLE`    | 服务暂不可用     |
| 10000 | `BUSINESS_ERROR`         | 业务处理失败     |
| 10001 | `DATA_NOT_FOUND`         | 数据不存在      |
| 10002 | `DATA_DUPLICATE`         | 数据已存在      |
| 10003 | `OPERATION_NOT_ALLOWED`  | 当前状态不允许该操作 |
| 11001 | `USER_NAME_DUPLICATE`    | 用户名已存在     |
| 11002 | `USER_NAME_NOT_FOUND`    | 用户名不存在     |
| 11003 | `PASSWORD_ERROR`         | 密码错误       |

- **扩展方式**：按业务域新增段位（`10xxx` 通用业务、`11xxx` 用户域；如 20001~29999 表示订单域），并在本表登记
- **注意**：新增常量须写在最后一个常量的 `;` 之前（前一项结尾改为 `,`），且 `code` 不得与已有值重复

### 3.7 `BizException`（`extends RuntimeException`）
- **路径**：`src/main/java/com/zh/zhaicodempther/exception/BizException.java`
- **职责**：业务代码主动抛出的异常，携带 `ErrorCode`
- **构造方式**：`(ErrorCode)`、`(ErrorCode, String)`（自定义文案覆盖默认）、`(ErrorCode, String, Throwable)`
- **约定**：业务分支不要 `return Result.fail(...)`，统一 `throw new BizException(...)`，保证日志与状态码集中处理

### 3.8 `GlobalExceptionHandler`（`@RestControllerAdvice`）
- **路径**：`src/main/java/com/zh/zhaicodempther/exception/GlobalExceptionHandler.java`
- **职责**：把异常统一转换为 `Result`；HTTP 状态由 `HttpStatus.resolve(code)` 推导，因当前为 5 位码，**所有分支实际返回 HTTP 400**（见 pitfalls P-16）

| 异常 | 返回码 | 日志 |
|---|---|---|
| `BizException` | 其 `ErrorCode` | `warn`（不打堆栈） |
| `MethodArgumentNotValidException`（`@RequestBody` + `@Valid`） | 40000 + `字段: 提示` | 无 |
| `BindException`（表单/Query 对象绑定） | 40000 | 无 |
| `ConstraintViolationException`（`@RequestParam`/`@PathVariable` 校验） | 40000 | 无 |
| `MissingServletRequestParameterException` / `MissingServletRequestPartException` / `MethodArgumentTypeMismatchException` / `HttpMessageNotReadableException` | 40000 | `warn` |
| `MaxUploadSizeExceededException` | 40000，图片最大 5MB / 请求最大 6MB | `warn` |
| `HttpRequestMethodNotSupportedException` | 40500 | `warn` |
| `HttpMediaTypeNotSupportedException` | 41500 | `warn` |
| `NoResourceFoundException` | 40400 | `warn` |
| `Exception`（兜底） | 50000，堆栈只进日志 | `error` |

- **响应格式**：`build` 显式设置 `application/json`，避免 SSE 接口流开始前的参数 / 鉴权异常受 `text/event-stream` 协商影响而无法写出 `Result`（P-29）；流已开始后不能切换为 JSON 响应。
- **SSE 守卫**（2026-12-11 新增）：兜底分支签名改为 `handleException(Exception, HttpServletResponse)`，当 `response.isCommitted()` 或 `getContentType()` 为 `text/event-stream` 时记 `error` 日志后 `return null`（未提交时先把状态码置 500），不再让 Jackson 往已锁定的 `text/event-stream` 写 JSON，从而消除 `HttpMessageNotWritableException` 与 `Failure in @ExceptionHandler` 刷屏（P-46）。流内错误由 `AppController#onErrorResume` 发 `event:error` 承载（P-46 / 3.24）。返回 `null` 已核对 Spring 7 安全：`HttpEntityMethodProcessor` 在 `setRequestHandled(true)` 后判断 `null` 直接 return。
- **注意**：表内为业务码；受 P-16 影响，当前所有分支的 HTTP 状态均为 400
- **注意**：兜底分支对外只返回通用文案，不泄露堆栈与内部实现细节

### 3.9 `HealthController`（`@RestController`）
- **路径**：`src/main/java/com/zh/zhaicodempther/controller/HealthController.java`
- **职责**：健康检查，验证服务是否存活
- **接口**：`GET /api/health/check` → 返回纯文本 `ok`
- **文档表现**：在 OpenAPI 中归类为 tag `health-controller`，operationId `check`，响应 `*/*` → `string`
- **待改进**：处理方法是 `private` 的。Spring 通过反射 `setAccessible` 仍能映射并调用（已实测 200），但不符合 MVC 规范，且与 AOP 代理、AOT/原生镜像等场景存在失效风险，建议改为 `public`
- **扩展建议**：返回 `Result.ok("ok")` 以统一响应格式；如需接入监控探针，可再加 `GET /api/health/live`、`/api/health/ready`

### 3.10 `UserController`（生成的 CRUD 控制器，`@RestController`）
- **路径**：`src/main/java/com/zh/zhaicodempther/controller/UserController.java`
- **职责**：MyBatis-Flex 生成器产出的用户 CRUD 接口，直接调用 `UserService`
- **接口**：`POST /api/user/save`、`DELETE /api/user/remove/{id}`、`PUT /api/user/update`、`GET /api/user/list`、
  `GET /api/user/getInfo/{id}`、`GET /api/user/page`（参数为 `Page<User>`）
- **登录相关接口**（返回 `Result`）：`POST /api/user/register`、`POST /api/user/login`（成功后写入 Session
  `USER_LOGIN_STATE`）、`GET /api/user/get/login`（读取 Session 登录态 → 按 id 查库 → 返回脱敏 `LonginUserVo`；未登录返回
  `UNAUTHORIZED(40100)`）、`POST /api/user/logout`（移除 Session 登录态，返回 `Result<Boolean>`；未登录返回
  `OPERATION_NOT_ALLOWED(10003)`）
- **Service 链路**：`UserService#getLoginUser(HttpServletRequest)` 返回 `User` 实体，供其他业务复用；Controller 层再调用
  `loginUserVo` 脱敏
- **权限**：CRUD 接口（`save` / `remove` / `update` / `list` / `getInfo` / `page`）均为 `@AuthCheck(mustRole = ADMIN)`；
  `register` / `login` / `get/login` / `logout` 无注解
- **脱敏查询接口**（`@AuthCheck`，user / admin 均可）：`GET /api/user/get/vo/{id}` → `Result<UserVo>`；
  `GET /api/user/list/page/vo?pageNum=&pageSize=` → `Result<PageResult<UserVo>>`；经 `UserService#getUserVo` /
  `getUserVoList` 转换，不返回密码与逻辑删除字段；分页未使用 `orderBy`
- **注意**：返回实体或 `Page`，未套项目 `Result`；`/user/page` 为 MyBatis-Flex 分页对象语义，与示例接口 `/users/page` 的
  `PageQuery` 语义不同，勿混淆

### 3.10.1 `UsersController`（分页示例控制器，`@RestController`）

- **路径**：`src/main/java/com/zh/zhaicodempther/controller/UsersController.java`
- **职责**：示例接口，演示 `PageQuery` + `PageResult` + `Result` 完整链路，数据来自内存常量 `MOCK_USERS`（30 条）
- **接口**：`GET /api/users/page`，参数 `pageNum` / `pageSize` / `orderBy`（来自 `PageQuery`，用 `@ParameterObject` 展开）+
  `keyword`（可选，用户名模糊匹配）
- **为何是 `/users`**：生成的 `UserController` 已占用 `/user`，两者最初都映射 `/user/page` 导致 `Ambiguous mapping`
  启动失败；示例改到复数路径 `/users` 后冲突消除
- **实现要点**：
  - 分页通过 `subList(from, to)` 切分，`from`/`to` 均以 `total` 封顶，超出末页返回空集合而非报错
  - 页码/页大小纠正由 `PageQuery` 负责，控制器不重复判断
- **Swagger 注解**：`@Tag(name = "用户管理")`、`@Operation(summary/description)`、字段级 `@Schema`
- **替换为真实实现时**：下沉到 Service，把 `subList` 换成 SQL `LIMIT/OFFSET`，`orderBy` 需按实体字段白名单校验

### 3.11 `UserVO`（record）
- **路径**：`src/main/java/com/zh/zhaicodempther/model/UserVO.java`
- **职责**：用户视图对象，字段 `id` / `name` / `email` / `status` / `createdAt`，仅用于响应，不承担请求校验
- **注意**：时间字段为 `LocalDateTime`，默认序列化为 ISO-8601（`2026-01-07T00:00:00`），如需 `yyyy-MM-dd HH:mm:ss` 需在 yml 配置 `spring.jackson.date-format` 或加 `@JsonFormat`

### 3.12 `ZhAiCodeMptherApplicationTests`（`@SpringBootTest`）
- **路径**：`src/test/java/com/zh/zhaicodempther/ZhAiCodeMptherApplicationTests.java`
- **职责**：`contextLoads()` 验证 Spring 上下文可加载（新增 Bean 后应保持该测试通过）

### 3.13 `DeleteRequest`（record）
- **路径**：`src/main/java/com/zh/zhaicodempther/common/DeleteRequest.java`
- **职责**：删除请求统一封装，用 `ids` 列表同时覆盖单条与批量删除
- **字段**：`ids`（`List<Long>`，必填）、`reason`（删除原因，可选，≤200 字）
- **校验（Bean Validation）**：`@NotEmpty` 列表非空、`@NotNull` 元素非 null、`@Positive` 元素为正整数、`@Size(max=100)` 单次上限；失败由 `GlobalExceptionHandler` 转为 400 + `ids[1]: ID 必须为正整数`
- **紧凑构造器**：`ids.stream().distinct().toList()` 去重并转为不可变列表；`ids == null` 保持 null 交给 `@NotEmpty` 判定（**不能用 `List.copyOf`**，遇到 null 元素会在校验前抛 NPE，变成 500）
- **方法**：`of(Long...)`（后端内部构造）、`isBatch()`（去重后 >1 条）、`firstId()`（单条 ID，空列表返回 null）
- **用法**：`POST/DELETE` 接口用 `@RequestBody @Valid DeleteRequest` 接参；批量上限常量 `MAX_BATCH_SIZE = 100`
- **注意**：配 `@DeleteMapping` + body 时存在客户端兼容风险，见 pitfalls P-17

### 3.14 `DemoController`（`@RestController`）
- **路径**：`src/main/java/com/zh/zhaicodempther/controller/DemoController.java`
- **职责**：异常捕获与分页请求的参考实现，三段代码可直接复制到业务模块；数据来自 `MOCK_DATA`（12 条内存数据）
- **接口**：

| 接口 | 用途 | 实测结果 |
|---|---|---|
| `GET /api/demo/page` | 分页三段式（`PageQuery` → `offset()/limit()` → `PageResult.of`） | 200，`total:12` |
| `DELETE /api/demo/delete` | `DeleteRequest` + `@Valid`，演示删除与校验失败 | 200 / 400 |
| `GET /api/demo/exception/biz?id=999` | 直接 `throw new BizException(DATA_NOT_FOUND)` | 400 + `10001` |
| `GET /api/demo/exception/wrap` | `catch` 底层异常后转 `BizException`，保留 cause | 400 + `50300` |
| `GET /api/demo/exception/unexpected?index=99` | 不 `catch`，交给兜底 handler | 400 + `50000`，堆栈只进日志 |

- **异常处理约定**：可预期业务错误直接抛 `BizException`；第三方异常 `catch` 后必须把原异常作为 cause 传入；未预期异常一律不 `catch`
- **Swagger 表现**：`@Tag(name = "Demo 示例")`；`/demo/page` 参数展开为 `pageNum` / `pageSize` / `orderBy`；`/demo/delete` 请求体指向 `#/components/schemas/DeleteRequest`

### 3.15 `CorsConfig`（`@Configuration`）
- **路径**：`src/main/java/com/zh/zhaicodempther/config/CorsConfig.java`
- **职责**：全局跨域，注册一个 `FilterRegistrationBean<CorsFilter>`（`order = Ordered.HIGHEST_PRECEDENCE`，`urlPattern = /**`）
- **为何不用 `WebMvcConfigurer#addCorsMappings`**：CORS 处理在 `DispatcherServlet` 内部，404 / 全局异常等未匹配 handler 的响应拿不到 CORS 头，浏览器会把 404 显示成跨域错误（见 pitfalls P-18）
- **为何用 `setAllowedOriginPatterns`**：`setAllowedOrigins("*")` 与 `allowCredentials(true)` 同时打开会被 Spring 直接拒绝；`originPatterns` 支持 `*` / `https://*.example.com` 且能与凭证共存
- **配置项**：`zh.cors.allowed-origin-patterns`（默认 `*`）、`allowed-methods`（默认 7 个方法）、`allowed-headers`（默认 `*`，回显请求头）、`exposed-headers`（默认空）、`allow-credentials`（默认 false）、`max-age`（默认 3600 秒）
- **注意**：`UrlBasedCorsConfigurationSource` 匹配 servletPath，**不含** `context-path=/api`，所以注册 `/**`；将来引入 Spring Security 时需确保 CORS 在其之前（或 `http.cors()` 复用同一 `CorsConfigurationSource`）

### 3.15.1 `RedisConfig`（`@Configuration`）
- **路径**：`src/main/java/com/zh/zhaicodempther/config/RedisConfig.java`
- **职责**：读取 `spring.data.redis.*`，手动注册 `JedisPooled` Bean；Jedis 由 LangChain4j Redis 依赖传递引入，不依赖 Spring Data Redis 自动配置。
- **启用条件**：存在 `spring.data.redis.host` 配置；local profile 已提供默认值。
- **连接参数**：host、port、password、database、timeout（毫秒，同时用于连接与读写）；无密码时不设置认证，密码原样传入。
- **生命周期**：连接池按命令调用获取连接，容器关闭时通过 `destroyMethod = "close"` 释放；不在启动阶段发送命令或创建向量索引。
- **使用方式**：业务类构造器注入 `JedisPooled`，再调用 `get` / `set` 等命令；本次没有修改任何现有业务调用链。
- **测试**：`src/test/java/com/zh/zhaicodempther/config/RedisConfigTest.java`，4 例覆盖 local 默认配置、参数覆盖、关闭客户端、无 host 不创建 Bean 及非法参数校验，模拟客户端构造，不连接 Redis。

### 3.15.2 `RedisChatMemoryStoreConfig`（`@Configuration`）

- **路径**：`src/main/java/com/zh/zhaicodempther/config/RedisChatMemoryStoreConfig.java`
- **职责**：注册 LangChain4j `RedisChatMemoryStore` Bean（`dev.langchain4j.community.store.memory.chat.redis`），把对话消息按「`key-prefix` + `memoryId`」序列化写入 Redis，用于跨重启保留模型上下文
- **启用条件**：与 3.15.1 一致，存在 `spring.data.redis.host`；未配置时不创建 Bean，应用照常启动
- **参数来源**：host / port / password 复用 `spring.data.redis.*`（仅 `application-local.yml`）；key 前缀、TTL、存储类型读 `zh.chat-memory.*`（`application.yml`）
- **认证规则**：密码非空白时才传 `user = default` + `password`，无密码不传该两项（存储构造器对非 `null` 密码做 `ensureNotBlank`，传空串会在启动阶段报错，见 pitfalls P-34）
- **校验**：host 非空白、port `1~65535`、前缀非空白、`ttl >= 0`（`0` 表示不过期），不满足抛 `IllegalArgumentException`
- **连接归属**：该存储在内部自建 Jedis 连接，**不复用 3.15.1 的 `JedisPooled`，也不共享其连接池**；构造参数仅 host、port、user、password、prefix、ttl、storeType、ssl，因此 `spring.data.redis.database` / `timeout` 对记忆存储无效，始终读写 0 号库（见 pitfalls P-34）
- **使用方式**：已由 3.19 工厂接入——`AiServices.builder(...).chatMemoryProvider(...)` 通过 `ObjectProvider<RedisChatMemoryStore>` 取本 Bean，按 `appId` 字符串作为 `memoryId` 读写记忆；未配置 `spring.data.redis.host` 时取不到该 Bean，工厂降级为 `InMemoryChatMemoryStore`，行为与接入前一致（实测：一次调用后 Redis 出现 `chat:memory:{memoryId}`，TTL 与 `zh.chat-memory.ttl` 一致）
- **测试**：`src/test/java/com/zh/zhaicodempther/config/RedisChatMemoryStoreConfigTest.java`，5 例覆盖默认不认证、有密码走 `default` 用户、空白密码跳过认证、无 host 不创建 Bean、四类非法参数拒绝；`mockConstruction` 捕获构造参数顺序（host、port、user、password、prefix、ttl、storeType、ssl），不连接 Redis

### 3.15.3 `ReasoningStreamingChatModelConfig`（`@Configuration`）

- **路径**：`src/main/java/com/zh/zhaicodempther/config/ReasoningStreamingChatModelConfig.java`
- **职责**：用 `OpenAiStreamingChatModel.builder()` 手动注册**开启深度思考**的流式模型 Bean `reasoningStreamingChatModel`，走 OpenAI 兼容协议直连 DeepSeek，供「先生成思维链再产出结果」的代码生成场景提升质量
- **启用条件**：`@ConditionalOnProperty(prefix = "zh.reasoning-chat-model", name = "enabled", havingValue = "true")`；`application.yml` 默认 `enabled: false`，不配则不创建 Bean、应用照常启动
- **参数来源**：`zh.reasoning-chat-model.*`（`application.yml` 默认块，`application-local.yml` 示例启用）；`base-url` / `api-key` 留空时经 `@Value` 默认值回退到 `langchain4j.open-ai.streaming-chat-model.*`，避免重复配密钥
- **推理相关 Builder 方法**（1.23.0 核对）：`returnThinking(true)` 保留 `reasoning_content`、`sendThinking(true)` 多轮回传思维链、`reasoningEffort(...)` 仅在配置非空时下发（留空用模型默认思考深度）；该 Builder **无 `maxRetries`**（流式不重试），改用 `timeout(Duration)`
- **max-tokens**：默认 `16384`，为思维链预留额度——思维链与最终内容共用 `max-tokens`，额度不足会导致 `content` 空（见 pitfalls P-33），本配置即该条「保留思考需放大 max-tokens」重新评估条件的落地
- **校验**：`Assert` 校验 base-url / api-key / model-name 非空、`max-tokens > 0`、`timeout-seconds > 0`，不合规在 Bean 创建阶段抛 `IllegalArgumentException`
- **Bean 共存**：与 starter 自动装配的 `openAiStreamingChatModel` 并存，`AiCodeGeneratorServiceFactory` 仍按 `@Resource` 字段名 `openAiStreamingChatModel` 注入，接口未标 `@AiService`，不构成按类型注入歧义
- **现状**：**已接入 3.19 工厂的 Vue 工具模式专用代理**（`getReasoningAiCodeGeneratorService(appId)`，缓存 key 前缀 `reasoning:`）；`zh.reasoning-chat-model.enabled=false` 时本 Bean 不存在，工厂记 `warn` 后退回默认流式模型。无新增 HTTP / SSE 端点

### 3.16 `MyBatisFlexGenerator`（代码生成器，官方模板写法）

- **路径**：`src/main/java/com/zh/zhaicodempther/generator/MyBatisFlexGenerator.java`
- **职责**：`HikariDataSource` + `GlobalConfig` + `Generator` 三步生成代码，不注册 Spring Bean、不参与应用启动
- **运行方式**：IDEA 里直接运行 `main`；源码按 `src/main/java` 相对路径输出，工作目录需为项目根
- **数据源**：Hutool `YamlUtil.loadByPath("application.yml")` 读取 classpath 的 `spring.datasource.url/username/password`
  ，不硬编码账号口令；yml 改动后需重新构建（读的是 `target/classes` 副本，见 pitfalls P-20）
- **生成范围**：`setGenerateTable("user", "app", "chat_history")`；去掉该行则生成全库表
- **输出包结构**：`basePackage` 为 `com.zh.zhaicodempther.genresult`，其下使用官方默认子包 `entity` / `mapper` /
  `service` / `service.impl` / `controller`（与业务包隔离，不产生重名）
- **模板风格**：Lombok、JDK 21；`setLogicDeleteColumn("isDelete")` 使 `isDelete` 列生成 `@Column(isLogicDelete = true)`
  （列名大小写敏感，见 pitfalls P-19）
- **覆盖策略**：官方默认 `overwriteEnable=false`，同名文件自动跳过；`genresult` 为独立包，不会影响现有
  `controller/UserController.java`
- **注意**：模板生成的 Controller 直接返回实体，不套项目 `Result`；实体也未加 `@Schema`，新表生成后需按项目约定改造

### 3.17 `ControllerLogAspect`（`@Aspect` + `@Component`）

- **路径**：`src/main/java/com/zh/zhaicodempther/aop/ControllerLogAspect.java`
- **职责**：`@Around` 拦截 `com.zh.zhaicodempther.controller..*` 的所有方法，记录请求地址、参数、返回值与耗时
- **日志格式**：
  - 成功（`info`）：`[GET /api/demo/page] DemoController#page | 参数: {...} | 返回: {...} | 耗时: 1 ms`
  - 异常（`warn`）：`... | 异常: BizException: 用户不存在 | 耗时: 261 ms`，随后原样抛出，由 `GlobalExceptionHandler` 生成响应
- **参数处理**：按参数名组装为 JSON；跳过 `ServletRequest/Response`、`HttpSession`、`BindingResult`、`InputStream/OutputStream`；
  `MultipartFile` 只记录文件名与大小
- **安全与体积**：JSON 中 key 含 `password`（忽略大小写）的值替换为 `******`；单段超过 `MAX_LOG_LENGTH`=2000 字符截断
- **序列化**：构造器注入 Jackson 3 `tools.jackson.databind.ObjectMapper`，与接口响应一致；失败时退化为 `toString`（不用 Hutool，见
  pitfalls P-23）
- **注意**：依赖 `spring-boot-starter-aspectj`；`private` 方法不会被拦截（当前 `HealthController#check` 无日志）；返回大列表的接口会
  增加序列化开销，必要时可调低日志级别或缩小切入点；`ResponseEntity<Resource>`（如 3.26 静态资源）只记录状态与资源描述，不序列化文件内容
- **顺序**：`@Order(1)`，包在 `AuthCheckAspect` 外层，鉴权失败也会输出 `warn` 日志

### 3.18 `AuthCheck`（注解）与 `AuthCheckAspect`（`@Aspect` + `@Component` + `@Order(2)`）

- **路径**：`annotation/AuthCheck.java`、`aop/AuthCheckAspect.java`
- **用法**：`@AuthCheck` 登录即可；`@AuthCheck(mustRole = UserRoleEnum.ADMIN)` 仅管理员；可标注在方法或类上，方法优先
- **校验流程**：`UserService#getLoginUser` 取登录用户（未登录 → `40100`）→ `UserRoleEnum.getEnumByValue(userRole)` →
  `hasPermission(mustRole)`，不满足或角色未知 → `40300`
- **角色等级**：`UserRoleEnum.level`，`USER=10`、`ADMIN=100`，高等级自动拥有低等级权限；新增角色只需加枚举常量并选定等级
  （如 `VIP("会员", "vip", 50)`），切面无需修改
- **注意**：角色以数据库最新值为准（每次鉴权查一次库），改角色后无需重新登录；`private` 方法上的注解不生效；若将来出现
  非线性权限（如互斥角色），需把 `mustRole` 扩展为数组或改为权限点模型

### 3.19 `AiCodeGeneratorService`（接口）与 `AiCodeGeneratorServiceFactory`（`@Configuration`）

- **路径**：`ai/AiCodeGeneratorService.java`、`ai/AiCodeGeneratorServiceFactory.java`
- **接口方法**：系统提示词均经 `@SystemMessage(fromResource = "prompt/xxx.txt")` 从 classpath 读取

| 方法 | 返回类型 | 调用模型 | 说明 |
|---|---|---|---|
| `generateHtmlCode(@MemoryId String, @UserMessage String)` | `HtmlCodeResult` | `ChatModel` | 同步，结构化输出（见 3.20） |
| `generateMultiFileCode(@MemoryId String, @UserMessage String)` | `MultiFileCodeResult` | `ChatModel` | 同步，结构化输出 |
| `generateHtmlCodeStream(@MemoryId String, @UserMessage String)` | `Flux<String>` | `StreamingChatModel` | 流式，返回模型原始文本片段（Markdown 代码块），不解析 |
| `generateMultiFileCodeStream(@MemoryId String, @UserMessage String)` | `Flux<String>` | `StreamingChatModel` | 流式，同上 |
| `generateVueProjectCodeStream(@MemoryId String, @V("appDir") String, @UserMessage String)` | `Flux<String>` | 推理 `StreamingChatModel`（仅工具模式代理） | 流式，**工具模式**：产物优先由 `writeCodeFiles` 批量写盘，尾批 / 失败项不足 3 个用 `writeCodeFile`，回复文本只是过程说明；`appDir` 注入提示词的 `{{appDir}}`，模型无需自行猜路径 |

> 工具模式的产物目录与同步方法的 `{bizType}_{appId}` 命名约定一致，由门面 `appOutputDir(type, appId)` 计算后传入。

- **工厂**：注入 starter 自动装配的 `ChatModel`（`chat-model.*`）与 `StreamingChatModel`（`streaming-chat-model.*`），
  `@Bean aiCodeGeneratorService()` 用 `AiServices.builder(...).chatModel(...).streamingChatModel(...).chatMemoryProvider(...).build()`
  生成接口代理，按方法返回类型选用模型；业务中直接 `@Resource AiCodeGeneratorService` 使用
- **对话记忆**：`chatMemoryProvider(memoryId -> MessageWindowChatMemory.builder().id(memoryId).maxMessages(maxMessages).chatMemoryStore(store).build())`，
  与 `chatMemory` 互斥（多会话必须按 memoryId 各建窗口）；`store` 在 `@PostConstruct initChatMemoryStore()` 中解析一次并存为字段 `chatMemoryStore`，
  取 `RedisChatMemoryStore`（3.15.2），取不到则用 `InMemoryChatMemoryStore`；全部代理与回灌共用这一个实例（见 pitfalls P-37）；
  `maxMessages` 读 `zh.chat-memory.max-messages`（显式配置与工厂默认值均为 80，保留需求与工具进度，但不限制 token / 字节）。注意 `getIfAvailable(Supplier)` 泛型为 `Supplier<RedisChatMemoryStore>`，
  不能传 `InMemoryChatMemoryStore::new`，需先取可空再降级
- **实例缓存**：`getAiCodeGeneratorService(Long appId)` / `getReasoningAiCodeGeneratorService(Long appId)` 用 Caffeine 缓存「按 appId 取用的代理」，`key` 为**复合 key**（默认模型 `appId`、推理模型 `reasoning:appId`）——`AiServices` 只能绑定的单个 `streamingChatModel`，多模型必须多代理实例；
  `maximumSize(1000)`、`expireAfterWrite(30 分钟)`（单实例最长存活）、`expireAfterAccess(10 分钟)`（空闲回收）。
  未命中时由私有 `buildAiCodeGeneratorService` 先建 `MessageWindowChatMemory`（`id = String.valueOf(appId)`，与门面传给 `@MemoryId` 的值一致）
  并调 `ChatHistoryService#loadChatHistoryToMemory(appId, chatMemory, maxMessages)` 从 MySQL 回灌，打 `info`（含回灌条数）后调用 `createAiCodeGeneratorService()`；
  命中时不查库，直接沿用存储中的记忆。工厂 `@Resource` 注入 `ChatHistoryService`（其实现只依赖 `AppMapper`，无循环依赖）；与 `@Bean aiCodeGeneratorService()` 共用同一套 `chatMemoryProvider` 构建逻辑；
  不能改用 `.chatMemory(...)`：接口方法带 `@MemoryId`，LangChain4j 会抛 `IllegalConfigurationException`（见 pitfalls P-35）
  缓存过期或淘汰后重建代理不会丢上下文：`MessageWindowChatMemory` 无内部消息列表，`messages()` 每次从 `ChatMemoryStore` 按 id 读取
- **测试**：`ai/AiCodeGeneratorServiceFactoryTest` 4 例（Mockito + `ReflectionTestUtils` 注入字段，不连模型 / Redis / MySQL）：同一 appId 两次获取只回灌一次且记忆 id 为 `"1001"`、不同 appId 各回灌一次、`null` appId 两个入口均抛异常且不查库、推理代理按 `reasoning:appId` 独立缓存且与标准代理不是同一实例（Bean 缺失时退回默认模型）；字段名必须与工厂实际字段一致（`openAiStreamingChatModel`），否则 `ReflectionTestUtils` 抛 `Could not find field`，且需注入 `codeFileWriteTool`（`.tools(null)` 会构建失败）
- **工具调用**（`ai/tools/CodeFileWriteTool`）：`@Component`，单文件 `@Tool(name = "writeCodeFile")` 与批量 `@Tool(name = "writeCodeFiles")`；由 `createAiCodeGeneratorService()` 通过 `.tools(codeFileWriteTool)` 自动扫描两个方法，默认与推理代理均可调用。下表为单文件参数，批量参数见后文

| 参数 | 来源 | 说明 |
|---|---|---|
| `@ToolMemoryId Object memoryId` | 框架注入，等于 `@MemoryId` 传入的 `String.valueOf(appId)` | **不进工具 schema**，模型看不到也无法伪造；`Long.parseLong` 失败（`default` / 空）直接拒写 |
| `@P String filePath` | 模型填写 | 目标文件路径；绝对路径直接用，相对路径挂到本应用**唯一**输出目录下（仅 1 个候选目录时），省去一轮纠错往返 |
| `@P String content` | 模型填写 | 文件完整内容，UTF-8 整体覆盖写入 |

- **返回值**：成功为**相对项目根目录**的路径（`tmp/code_output/{bizType}_{appId}/xxx`，`\` 转 `/`）；失败为「写入失败：…」原因文本，供模型纠正后重试，不抛异常
- **边界**：路径 `normalize` 后必须 ① 在 `AppConstant.CODE_OUTPUT_ROOT_DIR` 内 ② 首段目录名以 `_{appId}` 结尾，拦截 `..` 穿越与跨应用写入；拒绝消息会附加 `appDirHint(appId)` 列出本应用可用目录名；工具为无状态单例，与 `CodeFileSaverExecutor` 的解析落盘链路并存；提示词已在 `codegen-vue-project-system-prompt.txt` 中声明该工具（仅 Vue 模式，html / multi-file 仍走代码块解析）
- **防幻觉兜底**（2026-12-08，同属 `createAiCodeGeneratorService()`）：`.hallucinatedToolNameStrategy(request -> ToolExecutionResultMessage.from(request, HALLUCINATED_TOOL_HINT))` 把「模型编出未注册工具名」从抛异常中断改为回传纠正指令（框架内置的 `HallucinatedToolNameStrategy` 只有 `THROW_EXCEPTION` 一个值）；`.toolArgumentsErrorHandler(ToolArgumentsErrorHandler.sendExceptionMessageToLlm())` 处理非法 JSON / 缺字段 / 类型不符的参数；`.maxToolCallingRoundTrips(30)` 限制工具轮次（2026-12-11 从 5 提高；重写和重试也占轮次，不保证 30 个文件都能完成）；`.beforeToolExecution` / `.afterToolExecution` 打印工具名、结果、`hasFailed` 与耗时，供核对「声称已写」与真实落盘是否一致。后置校验已在 3.22 门面 `verifyToolOutput` 落地（工具模式流结束时统计产物目录文件数，0 个即报失败）；仍无法识别「声称写了 10 个只落了 3 个」（见 [pitfalls.md](pitfalls.md) P-39）
- **批量契约**：`writeCodeFiles(@ToolMemoryId Object memoryId, @P List<CodeFile> files)`，公开静态 `CodeFile` 含 `filePath` / `content`；schema 只暴露 `files` 数组及这两个字段，不暴露 `memoryId`。每批严格 3～5 项，大小不合法时整批拒绝、不写盘；每项复用单文件安全校验与覆盖写，规范化重复路径不再次覆盖。逐项返回成功路径 / 失败原因及汇总，部分失败不回滚成功项，尾批或失败项不足 3 个改用单文件工具。
- **轮次与结束**：一次模型响应包含工具请求才计一轮，同一响应多个请求仍只计一轮；批量内 3～5 文件不分别计轮。Vue 提示词要求最小完整清单、依赖分批、只处理剩余 / 失败项、全部成功即停止；连续两次失败无法纠正则报告未完成并结束。这些是提示词规则，不是后端持久化清单或硬重试计数；最终无工具的完成说明不占工具轮。
- **测试**：`ai/tools/CodeFileWriteToolTest` 13 例真实写盘（测试 appId `990001`，`@AfterEach` 清理目录）：原单文件 6 例；新增 7 例覆盖 schema、3～5 批量、非法大小 / memoryId、跨应用 / 穿越、规范化重复不覆盖、空项 / 空内容、I/O 失败时其他项仍成功。与工厂、门面流式和应用历史测试合计 47 例离线回归全部通过
- **移除日志**：`removalListener` 通过 Lombok `@Slf4j` 生成的 `log` 打 `info`，内容为 `appId` + `RemovalCause`（`EXPIRED` / `SIZE` / `EXPLICIT`）；
  该类没有继承或引入现成 logger，不标 `@Slf4j` 直接写 `log` 会编译报错
- **流式前提**：返回 `Flux<String>` 需 `langchain4j-reactor` 依赖；SSE Controller → AppService → 门面调用流式方法，流正常结束后解析并落盘
- **注意**：`@SystemMessage` 必须用 `fromResource` 指定文件路径，写成 `value` 会把路径字符串当提示词原文（见 pitfalls P-24）；
  接口未标 `@AiService`，避免与工厂重复注册；未配置 `api-key` 时无 `ChatModel` Bean，工厂会导致启动失败；
  方法一旦引入 `@MemoryId`，其余参数必须显式标注（`prompt` 用 `@UserMessage`），否则编译与启动均正常、只在代理调用时抛 `IllegalConfigurationException`（见 pitfalls P-35）

### 3.20 `HtmlCodeResult` / `MultiFileCodeResult`（结构化输出结果）

- **路径**：`ai/model/HtmlCodeResult.java`、`ai/model/MultiFileCodeResult.java`
- **职责**：作为 `AiCodeGeneratorService` 的返回类型，承载模型按 JSON 返回的代码

| 类 | 字段 | 对应方法 |
|---|---|---|
| `HtmlCodeResult` | `htmlCode`、`description` | `generateHtmlCode` |
| `MultiFileCodeResult` | `htmlCode`、`cssCode`、`jsCode`、`description` | `generateMultiFileCode` |

- **写法**：Lombok `@Data` 普通类；类与字段标注 `dev.langchain4j.model.output.structured.Description`，描述文本会写进
  LangChain4j 追加到 user 消息末尾的 JSON 格式说明（如 `"htmlCode": (HTML代码; type: string)`）
- **机制**：LangChain4j 在 user 消息末尾追加 JSON 格式说明；`chat-model` 配置 `response-format: json_object`，接口层保证返回合法 JSON，
  再由 LangChain4j 解析为 POJO
- **注意**：系统提示词仍要求 Markdown 代码块加解释文字，与 JSON 指令存在语义冲突（见 pitfalls P-25）

### 3.21 代码保存器（`core/saver/CodeFileSaverTemplate` + `*CodeHandler`，模板方法 + 执行器）

- **职责**：把 3.20 的结构化结果写成网页文件，返回保存目录 `File`；均为普通类，不注册 Bean，执行器持有单例保存器

| 类 / 方法 | 作用 |
|---|---|
| `CodeFileSaverTemplate<T>#saveCode(T, Long appId)`（`public final`） | 模板方法：`validateInput`（默认非空，`BAD_REQUEST`）→ `buildUniqueDir(appId)` → `saveFiles` |
| `CodeFileSaverTemplate#buildUniqueDir(Long appId)`（`protected final`） | 创建或复用 `{根目录}/{bizType}_{appId}`，`bizType` 为 `getCodeType().getValue()`；`appId` 为空抛 `BAD_REQUEST` |
| `CodeFileSaverTemplate#writeToFile(dirPath, filename, content)`（`protected final`） | Hutool `FileUtil.writeString`，UTF-8，`null` 内容写空文件 |
| `HtmlCodeHandler#validateInput` / `MultiFileCodeHandler#validateInput` | 在默认非空校验后要求 `htmlCode` 非空白，否则抛 `BUSINESS_ERROR`「HTML 代码为空，跳过保存」，不写文件（见 pitfalls P-28） |
| `HtmlCodeHandler#saveFiles` | `HTML`，写 `index.html` |
| `MultiFileCodeHandler#saveFiles` | `MULTI_FILE`，写 `index.html` / `style.css` / `script.js` |
| `CodeFileSaverExecutor.executeSaver(Object, CodeGenTypeEnum, Long appId)` | 按类型选保存器并透传 `appId`；类型为 `null` / `VUE_PROJECT` 抛 `BAD_REQUEST`；结果类型与枚举不符时抛 `ClassCastException` |

- **处理器**：`HtmlCodeHandler` / `MultiFileCodeHandler`（位于 `core/handler/`）均为 `extends CodeFileSaverTemplate<T> implements CodeParser<T>`，同一类型的解析与保存在同一文件
- **包划分**：`core/parser/` 放解析接口与解析执行器，`core/saver/` 放保存模板与保存执行器，`core/handler/` 放具体实现；
  执行器字段声明为 `CodeParser<T>` / `CodeFileSaverTemplate<T>`，`execute*` 只依赖接口 / 模板；具体处理器只在字段初始化时 `new`，
  故 `parser` / `saver` 仍在 import 层面引用 `handler`
- **扩展**：新类型 = 新增一个 `XxxCodeHandler`（实现 `parseCode` / `getCodeType` / `saveFiles`），并在两个执行器的 `switch` 加分支
- **根目录**：`AppConstant.CODE_OUTPUT_ROOT_DIR` = `System.getProperty("user.dir") + "/tmp/code_output"`，随启动目录变化；`tmp` 已被
  `.gitignore` 忽略
- **注意**：多文件名需与 `codegen-multi-file-system-prompt.txt` 中 `<link>` / `<script>` 引用一致；调用方为 3.22 门面类；同一应用同一类型重复生成会覆盖同名文件，旧目录不会自动清理；`htmlCode` 为空时跳过保存、保留旧文件，css / js 缺失仍写空文件

### 3.22 `AiCodeGeneratorFacade`（代码生成门面）

- **路径**：`core/AiCodeGeneratorFacade.java`
- **职责**：门面模式，组合 `AiCodeGeneratorService`（3.19，生成）、`CodeParserExecutor`（3.23，解析）与 `CodeFileSaverExecutor`（3.21，落盘），调用方传提示词、类型和应用 ID；`appId` 同时转为字符串作为对话记忆 id
- **注册方式**：`@Service`，`@Resource` 注入 `AiCodeGeneratorServiceFactory`，每次调用用 `getAiCodeGeneratorService(appId)` 取（内部 Caffeine 缓存）后再调 `generate*`；不再直接注入 `AiCodeGeneratorService` 代理 Bean

| 方法 | 可见性 | 作用 |
|---|---|---|
| `generateAndSaveCode(String userMessage, CodeGenTypeEnum, Long appId)` | `public` | 统一入口，按类型分发并透传 `appId`，返回保存目录 `File` |
| `generateAndSaveHtmlCode(String, Long appId)` | `private` | `generateHtmlCode` → `CodeFileSaverExecutor.executeSaver(result, HTML, appId)` |
| `generateAndSaveMultiFileCode(String, Long appId)` | `private` | `generateMultiFileCode` → `CodeFileSaverExecutor.executeSaver(result, MULTI_FILE, appId)` |
| `generateAndSaveCodeStream(String userMessage, CodeGenTypeEnum, Long appId)` | `public` | 流式统一入口：按类型选 `generate*CodeStream`（`Supplier`，订阅时才调用），返回 `Flux<String>`（模型原始文本片段） |
| `processCodeStream(Flux<String>, CodeGenTypeEnum, Long appId)` | `private` | 通用流处理：拼接片段，流结束后按 `CodeGenTypeEnum.getMode()` 分派——`PARSER` 走 `CodeParserExecutor` → `CodeFileSaverExecutor`，`TOOL` 只跑 `verifyToolOutput` |

- **异常**：类型为 `null` → `BizException(BAD_REQUEST, "生成类型为空")`；`appId` 为 `null` → `BAD_REQUEST`「应用 ID 为空」；`VUE_PROJECT` 走同步入口 → `BAD_REQUEST`「仅支持流式生成」。参数无效时不调用模型；两个入口的 `switch` 均对枚举**穷尽且无 `default`**，新增类型未处理会编译失败，不再存在「运行期才发不支持」的窗口（`AppServiceImpl` 的类型白名单已因此删除）
- **流式机制**：`Flux.defer` 内新建 `StringBuilder`，`doOnNext` 拼接片段，结束后用 `concatWith(Mono.fromRunnable(...))` 执行落盘——**落盘异常会转为下游 `onError`**（旧写法 `doOnComplete` + `catch` 只记日志，造成「回复完整 + HTTP 200 + 磁盘无产物」的静默半成功，见 [pitfalls.md](pitfalls.md) P-40）；不订阅则不调用模型
- **失败与正常对话的区分**：`PARSER` 回复不含代码块围栏 → 按对话处理、跳过落盘不报错；`TOOL` 仅在应用目录 `countWrittenFiles` 为 0 时抛 `BUSINESS_ERROR`「AI 未通过工具写入任何文件」（已有产物的追问轮照常通过）
- **注意**：同步调用阻塞（实测多文件约 10 s）；流式入口由 `AppService#chatToGenCode` 接入 `GET /api/app/chat/gen/code` SSE 接口；`VUE_PROJECT` 走 `getReasoningAiCodeGeneratorService(appId)` 并将 `appOutputDir(type, appId)` 作为 `{{appDir}}` 注入
- **测试**：`AiCodeGeneratorFacadeTest` 真实调用 DeepSeek；`AiCodeGeneratorFacadeSaveTest` / `AiCodeGeneratorFacadeStreamTest` 用 Mockito 分别模拟同步结构化结果与流式片段，分别 7 / 12 例，不依赖模型与 api-key；验证 `{bizType}_{appId}` 目录名、同应用重复保存覆盖文件、无代码块时保留旧文件及空 `appId` 在调用模型前报错，另有 Vue 零写入报 `onError`、Vue 已有产物透传并跳过解析器、Vue 同步入口拒绝三例；测试 ID 每例生成以隔离已有目录

### 3.23 代码解析器（`core/parser/CodeParser` + `*CodeHandler`，策略 + 执行器）

- **职责**：把流式拼接后的 Markdown 文本解析为 3.20 的结构化结果；不注册 Bean，执行器持有单例解析器

| 类 / 方法 | 作用 |
|---|---|
| `CodeParser<T>`（接口） | `parseCode(String)`；共享 `HTML` / `CSS` / `JS` / 任意代码块正则常量，并按语言成对提供 `*_CODE_PATTERN`（闭合）与 `*_UNCLOSED_PATTERN`（未闭合） |
| `CodeParser#extractCode(content, closedPattern, unclosedPattern)`（`default`） | 先用闭合正则取首个代码块（`trim`），未命中再用「未闭合」正则取剩余全文（截断兜底），两者都不中返回 `null`；`content == null` 返回 `null` |
| `CodeParser#extractDescription(content)`（`default`） | 剥离全部代码块后的剩余文字作为 `description` |
| `CodeParser#describeCodeBlocks(content)`（`default`） | 诊断串 `长度=N，html=完整/未闭合(疑似截断)/缺失，css=…，js=…`，只用于日志定位，不参与解析 |
| `HtmlCodeHandler#parseCode` | 取首个 ```` ```html ```` 块为 `htmlCode`，无该块时整段文本作为 `htmlCode`（空白时 `validateInput` 抛 `BUSINESS_ERROR`） |
| `MultiFileCodeHandler#parseCode` | 分别取 ```` ```html ```` / ```` ```css ```` / ```` ```js ````（或 `javascript`）块，缺失字段为 `null`；`htmlCode` 为空时 `warn` 打印 `describeCodeBlocks`，`validateInput` 抛「本轮回复中没有完整的 html 代码块，已有文件未被覆盖…」 |
| `CodeParserExecutor.executeParser(String, CodeGenTypeEnum)` | 按类型选解析器，返回 `Object`；类型为 `null` / `VUE_PROJECT` 抛 `BAD_REQUEST` |

- **围栏容错**（2026-12-11）：正则由 `closedBlock(language)` / `unclosedBlock(language)` 生成，形如 ```` ```[ \t]*(?:html)\b[^\n]*\r?\n([\s\S]*?)``` ````，因此 ```` ``` html ````（围栏后带空格）、```` ```html title="index.html" ````（附加属性）、`\r\n` 换行均可识别；结束围栏缺失（`max-tokens` 截断）时由 unclosed 版本取剩余全文，避免整轮解析为空
- **注意**：依赖系统提示词要求的代码块语言标记；提示词改为 JSON 输出或改语言标记时需同步调整正则（见 pitfalls P-25 第 1 点）。`unclosedBlock` 只匹配到文本末尾，若模型在同一轮里先输出未闭合 html 再输出 css / js，兜底会把这些片段一并吞进 `htmlCode`，属截断场景的可接受退化（P-46）

### 3.24 `AppController`（`@RestController`）与 `AppService` / `AppServiceImpl`

- **路径**：`controller/AppController.java`、`service/AppService.java`、`service/impl/AppServiceImpl.java`
- **职责**：应用管理、对话生成代码与部署；管理接口返回 `Result`，SSE 接口返回 `Flux<ServerSentEvent<String>>`，HTTP 部署接口返回 `Result<String>`（`data` 为访问 URL）

| 接口 | 权限 | 入参 | 返回 | 规则 |
|---|---|---|---|---|
| `POST /api/app/add` | `@AuthCheck` | `AppAddRequest`（必填 `initPrompt`，选填 `codeGenType`） | `Result<Long>` | `initPrompt` 为空或生成类型非法返回 `40000`；类型为空白默认 `multi_file`，合法值为 `html` / `multi_file` / `vue_project`；`userId` 取当前登录用户 |
| `GET /api/app/chat/gen/code` | `@AuthCheck` | 必填 Query：`appId` / `prompt` | `Flux<ServerSentEvent<String>>`（SSE，片段为 `{"d":"..."}`，结束发 `event:done`） | `appId` 必须为正数、`prompt` 非空白；服务校验应用存在且属于当前用户 |
| `POST /api/app/deploy` | `@AuthCheck` | JSON：`AppDeployRequest`（`appId`） | `Result<String>`（部署 URL） | ID 必须为正数，仅创建者可部署；复用部署服务复制资源并更新部署信息 |
| `PUT /api/app/update` | `@AuthCheck` | `AppUpdateRequest`（`id` / `appName` / `cover` / `updateTime`） | `Result<Boolean>` | 至少提供一个更新字段，支持仅封面更新；不存在 `10001`，非本人 `40300` |
| `DELETE /api/app/delete/{id}` | `@AuthCheck` | 路径 `id` | `Result<Boolean>` | 同上归属校验；事务关联逻辑删除应用和历史 |
| `GET /api/app/get/vo/{id}` | `@AuthCheck` | 路径 `id` | `Result<AppVo>` | 不存在 `10001` |
| `GET /api/app/my/list/page/vo` | `@AuthCheck` | `AppQueryRequest`（仅用 `pageNum` / `pageSize` / `appName`） | `Result<PageResult<AppVo>>` | `pageSize > 20` 返回 `40000`；`userId` 固定为当前用户 |
| `GET /api/app/good/list/page/vo` | `@AuthCheck` | 同上 | 同上 | `pageSize > 20` 返回 `40000`；`priority` 固定为 `AppConstant.GOOD_APP_PRIORITY`（99） |
| `DELETE /api/app/admin/delete/{id}` | ADMIN | 路径 `id` | `Result<Boolean>` | 任意应用；不存在 `10001`；同样关联删除历史 |
| `PUT /api/app/admin/update` | ADMIN | `AppAdminUpdateRequest`（`id` / `appName` / `cover` / `priority`） | `Result<Boolean>` | 三个字段全为 `null` 返回 `40000`；`null` 字段不更新 |
| `GET /api/app/admin/list/page/vo` | ADMIN | `AppQueryRequest`（除时间外全部字段） | `Result<PageResult<AppVo>>` | 无 20 条限制，受 `PageQuery` 上限 100 约束 |
| `GET /api/app/admin/get/vo/{id}` | ADMIN | 路径 `id` | `Result<AppVo>` | 不存在 `10001` |

| Service 方法 | 作用 |
|---|---|
| `createApp(AppAddRequest, User)` | 校验 `initPrompt` 与 `codeGenType`（用 `CodeGenTypeEnum.getEnumByValue`）；`appName` 取 prompt 前 `DEFAULT_APP_NAME_LENGTH`（12）字，保存所选类型，不传 / 空白默认 `multi_file`，`priority` 默认 `0` |
| `getAppVo(App)` | 复制字段并按 `userId` 查创建者，经 `UserService#getUserVo` 脱敏 |
| `getAppVoList(List<App>)` | `listByIds` 一次查出全部创建者再组装，避免 N+1 |
| `getQueryWrapper(AppQueryRequest)` | `id` / `codeGenType` / `deployKey` / `priority` / `userId` 用 `eq`，`appName` / `cover` / `initPrompt` 用 `like`；值为空不参与；默认 `createTime` 倒序 |
| `chatToGenCode(Long appId, String prompt, User loginUser)` | 仅创建者；订阅时先提交用户消息，透传门面片段，完整回复保存 `ai`，异常 / 空回复 / 取消保存 `ai_error`；返回 `Flux<String>` |
| `deleteApp(Long appId)` | `@Transactional` 锁定应用记录，逻辑删除应用及全部历史，任一步失败回滚；两个删除入口统一调用 |
| `deployApp(Long appId, User loginUser)` | 仅创建者可部署；复用或生成六位字母数字标识，把生成目录递归复制到 `tmp/code_deploy/{deployKey}/`，更新 `deployKey` / `deployedTime`，返回部署访问 URL |

- **创建 Vue 应用**：`POST /api/app/add` 的 JSON 示例为 `{"initPrompt":"个人博客","codeGenType":"vue_project"}`；既有应用的类型不变，更新接口仍不开放修改类型。Vue 提示词的 `vite.config.js` 示例已补 `import { fileURLToPath, URL } from 'node:url'`。
- **最新真实验证边界**：应用 `488958776024584192`，一次 SSE 请求 61.856 秒，4 次批量工具调用分别写 4 / 4 / 3 / 4 文件，共 4 轮、15 文件全部成功，无重写 / 失败重试，正常发 `done`；47 例相关离线回归通过。验证服务及父进程已关闭，18124 已释放。前次应用 `488952515824455680` 的 30 轮超限仍作为历史保留；未验证 npm 安装、构建或页面运行，也不保证所有需求都在 4 轮完成。证据见 `tmp/verify-batch-18124.log`、`tmp/verify-batch-sse.txt` 与 pitfalls P-42。
- **部署规则**：源目录为 `tmp/code_output/{codeGenType}_{appId}/`，必须存在 `index.html`；新标识检查数据库及目录占用（最多 10 次），已有标识校验六位字母数字。重复部署覆盖同名文件、不嵌套源目录、不清理多余旧文件；复制或更新失败抛 `INTERNAL_SERVER_ERROR`，文件与数据库非原子操作，查重不保证多实例并发唯一性。
- **部署访问前缀**：`AppConstant.CODE_DEPLOY_HOST = http://localhost:8123/api/static/deploy`；修改部署环境的域名、端口或 context-path 时需同步修改此常量。部署测试 `AppServiceImplDeployTest` 共 15 例，登录查询及数据库模拟、文件真实复制；MockMvc 验证 POST 入口、统一异常响应和 GET 部署资源，不加载 AOP，未启动服务或调用模型。
- **对话生成校验**：无效应用 ID、空白提示词或非法生成类型返回 `BAD_REQUEST`，无登录用户返回 `UNAUTHORIZED`，应用不存在返回 `DATA_NOT_FOUND`，非创建者返回 `FORBIDDEN`。参数绑定先于权限切面，`@AuthCheck` 先于方法体执行；未登录时不会进入方法体校验。
- **SSE 响应**：正常流使用 `text/event-stream`，不包 `Result`；每个片段以 `JSONUtil` 封装为 `data:{"d":"片段"}`（保留空格 / 换行），流结束追加 `event:done`（空 `data`），前端收到后应主动关闭 `EventSource` 防止自动重连；流开始前的异常由全局处理器返回 JSON `Result`（当前 HTTP 400）。已通过历史查询恢复展示；模型上下文另由 Redis ChatMemory 按 `appId` 窗口提供（最多 `zh.chat-memory.max-messages` 条），与 `chat_history` 的全量展示 / 监管职责不同。**流内错误通道**（2026-12-11）：`chatToGenCode` 在 `concatWith(done)` 之后接 `onErrorResume`，异常转为 `event:error`、`data:{"message":"原因"}`——`BizException` 透出其 `message`（如「本轮回复中没有完整的 html 代码块…」），其他异常统一为「生成中断，请稍后重试」；`done` 与 `error` 互斥，出错后不再追加 `done`，前端应把 `error` 与流异常关闭同等对待（P-46）。全局异常处理器同时对 SSE 响应加守卫，不再尝试写 JSON（3.8）。
- **部署请求**：`model/dto/app/AppDeployRequest` 使用 Lombok `@Data`，仅含 `Long appId`（支持字符串或数字绑定）；Controller 校验非空且为正数，取当前登录用户后调用服务。未登录 `40100`、非创建者 `40300`、不存在应用 `10001`、未生成代码 `10003`，当前均以 HTTP 400 + JSON `Result` 返回。
- **DTO / VO**：`AppQueryRequest extends PageQuery`，可直接以 `@ParameterObject` 绑定 Query 参数；`AppVo` 不含 `editTime` / `isDelete`，
  附带 `UserVo user`
- **注意**：条件列名全部使用方法引用（`App::getAppName`），走实体 `@Column` 驼峰映射，避免 P-22；未使用 `PageQuery.orderBy`
- **更新时间**：用户编辑 / 管理员更新都写入 `editTime = now()`；用户接口的 `updateTime` 使用请求中的 ISO 8601 时间（`LocalDateTime`），未传则用当前时间；管理员接口仍依赖数据库 `on update` 维护。
- **封面更新**：上传接口 `data` 直接赋给 `AppUpdateRequest.cover`，长度 ≤ 512；`null` 不修改、空字符串清除封面。仅传 `id + cover` 无需同时传 `appName`；名称若传入不能为空白。没有新增数据库列，实体已有 `cover` / `updateTime`。

### 3.25 `JsonConfig`（`@Configuration`）

- **路径**：`src/main/java/com/zh/zhaicodempther/config/JsonConfig.java`
- **职责**：注册 `JsonMapperBuilderCustomizer`（`org.springframework.boot.jackson.autoconfigure`），向 Boot 自动配置的 Jackson 3
  `JsonMapper` 添加 `SimpleModule`，`Long` / `long` 使用 `tools.jackson.databind.ser.std.ToStringSerializer`
- **目的**：雪花 ID 超出 JS `Number` 安全整数（`2^53-1`），以数字返回会被前端四舍五入，回传后查不到数据（见 pitfalls P-26）
- **影响范围**：所有接口响应中的 `Long` 字段（`id` / `userId` / 分页 `total` 等）均为字符串；`ControllerLogAspect` 注入同一
  `ObjectMapper`，日志中的 `Long` 也显示为字符串；`Integer` 等其他数字类型不变
- **注意**：反序列化不受影响，请求中字符串或数字形式的 id 均可绑定到 `Long`；前端若需对这些字段做数值运算须自行转换

### 3.26 `StaticResourceController`（`@RestController`）

- **路径**：`src/main/java/com/zh/zhaicodempther/controller/StaticResourceController.java`
- **职责**：预览 AI 生成的网站，`GET /api/static/{deployKey}/**` 映射到 `tmp/code_output/{deployKey}/**`（根目录取 `AppConstant.CODE_OUTPUT_ROOT_DIR`）；
  `deployKey` 即落盘目录名 `{bizType}_{appId}`，返回 `ResponseEntity<Resource>`，不包 `Result`；无 `@AuthCheck`，任何人可访问（但仍需应用存在，见下方校验说明）
- **部署访问**：`GET /api/static/deploy/{deployKey}/**` 映射到 `tmp/code_deploy/{deployKey}/**`（根目录取 `CODE_DEPLOY_ROOT_DIR`），标识必须为六位字母数字；与生成预览分开读取，无需登录，返回部署时复制的副本。
- **路径处理**：从 `HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE` 截取 `deployKey` 之后的部分；两种入口复用私有 `serveResource`，共享目录重定向、默认首页、越界校验及类型推断
- **应用存在性校验**（2026-12-05 新增，仅预览入口）：`serveStaticResource` 先调私有 `isAppAvailable(deployKey)`——取目录名最后一个 `_` 之后的数字串作 `appId`，`appService.getById(appId)` 查不到（不存在或已逻辑删除，MyBatis-Flex 自动追加 `isDelete = 0`）则 404；无分隔符 / 尾部为空 / 非数字 / 溢出 `Long` / 非正数 → 直接 404 不查库；拒绝时记一条 `info`。注入用 `@Autowired` 而非 `@Resource`，避开与 `org.springframework.core.io.Resource` 的同名冲突；详见 pitfalls P-38

| 请求 | 响应 |
|---|---|
| `/static/{deployKey}`（无尾 `/`） | 301 重定向到 `/static/{deployKey}/`，保证页面内相对路径按目录解析 |
| `/static/{deployKey}/` | 返回 `index.html` |
| `/static/{deployKey}/style.css` 等 | 返回对应文件；`Content-Type` 由 `MediaTypeFactory` 推断，文本类追加 `charset=UTF-8` |
| `/static/deploy/{deployKey}/`、`/style.css` 等 | 从部署目录读取对应文件；无尾 `/` 同样 301 补齐 |
| `/static/{bizType}_{appId}` 且应用不存在 / 已删除 | 404（不读磁盘），同时记 `info`「预览被拒绝」 |
| 文件不存在 / 规范化后越出 `{deployKey}` 目录 | 404（空 body） |

- **注意**：404 由控制器直接返回，不走 `GlobalExceptionHandler`，无 JSON `Result`；编码斜杠（`%2F`）会被 Tomcat 先拒绝为 400；
  生成预览与部署副本均无访问控制（不需登录）；目录、路由及访问前缀契约见 pitfalls P-30
- **代价与边界**：预览闸门使一次页面加载（html / css / js）产生 3 次主键查询，未加缓存；部署入口 `/static/deploy/**` 未做同等校验（`deployKey` 与 `appId` 不同源）；应用删除仅逻辑删库、不清 `tmp` 目录，磁盘文件仍在
- **测试**：`controller/StaticResourceControllerTest` 5 例，Mock `AppService` + `MockHttpServletRequest`，不读 `tmp` 真实文件（应用存在用例走 301 分支）

### 3.27 `FileController` 与 `FileUploadService`（图片上传）

- **路径**：`controller/FileController.java`、`service/FileUploadService.java`；均为 Spring Bean，通过构造器注入。
- **入口**：`POST /api/file/upload`，`multipart/form-data`，字段 `file`，`@AuthCheck` 并显式调用 `UserService#getLoginUser`；返回 `Result<String>`，`data` 为完整图片 URL。调用方将其赋值给 `cover` 再请求 `PUT /api/app/update`。
- **存储**：`FileUploadService#uploadImage` 限制声明大小与实际读取量 ≤ 5MB；通过 JDK ImageIO 判断真实格式并解码，只支持 PNG / JPEG；解码前限定宽高 ≤ 8192、总像素 ≤ 2000 万。使用 32 位 UUID 文件名加 `.png` / `.jpg`，忽略客户端路径及 MIME，`CREATE_NEW` 写入 `zh.upload.directory`，不覆盖旧图片。
- **访问**：`GET /api/file/images/{filename}` 无需登录，仅接受服务端格式的文件名；`getImage` 排除符号链接，文件不存在 / 非法名称返回 404（空 body）；正常返回 `ResponseEntity<Resource>`、`image/png` / `image/jpeg` 与 `nosniff`。日志切面复用现有 MultipartFile / Resource 特殊处理。
- **URL**：`zh.upload.base-url` 空时使用请求域名、端口与 context-path；配置时视为完整访问前缀（含 `/api`），去除尾 `/` 后追加 `/file/images/{filename}`。返回 URL 长度限制为 512，与数据库 `cover` 一致。
- **边界**：本地目录默认相对于启动工作目录，重启后文件保留但需持久化与备份；多实例需共享存储或改用对象存储。上传与应用更新是两个独立请求，更新失败或封面替换不会自动清理旧图片；没有新增数据库表或 Maven 依赖。
- **测试**：`controller/FileUploadAndAppUpdateTest` 20 例，Mock 登录和数据库，真实保存 JUnit 临时目录；MockMvc 验证上传 → 图片访问 → 封面更新及参数 / 权限 / 时间 / 失败分支，不加载 AOP 或启动服务。

### 3.28 ChatHistory 模块

- **路径**：`controller/ChatHistoryController.java`、`service/ChatHistoryService.java`、`service/impl/ChatHistoryServiceImpl.java`、`mapper/ChatHistoryMapper.java`、`model/entity/ChatHistory.java`；保留 MyBatis-Flex / Lombok / `@Resource` 风格。
- **消息类型**：`model/enums/ChatHistoryMessageTypeEnum`：`USER("user")`、`AI("ai")`、`AI_ERROR("ai_error")`。实体仍使用字符串列，兼容已有数据；AI 消息的 `userId` 为本轮发起者。
- **请求对象**：`model/dto/chatHistory/ChatHistoryAppQueryRequest` 含 `appId` / `beforeId`，应用查询固定每批 10 条；`ChatHistoryQueryRequest extends PageQuery` 含 `id` / `appId` / `userId` / `message` / `messageType` / `startTime` / `endTime`，时间按 ISO 8601 绑定，不采用客户端排序。
- **视图**：`ChatHistoryVo` 只含 `id` / `message` / `messageType` / `appId` / `userId` / `createTime`；`ChatHistoryPageVo`（record）含 `list` / `hasMore` / `nextCursor`，批内按时间及 ID 升序返回。Long ID / 游标沿用全局字符串序列化。

| 接口 | 权限 | 入参 | 返回 |
|---|---|---|---|
| `GET /api/chatHistory/app/list/page/vo` | 登录 + 应用创建者或 ADMIN | 必填 `appId`，可选 `beforeId` | `Result<ChatHistoryPageVo>` |
| `GET /api/chatHistory/admin/list/page/vo` | ADMIN | `ChatHistoryQueryRequest`，默认 10 条，上限 100 | `Result<PageResult<ChatHistoryVo>>` |

| Service 方法 | 职责 |
|---|---|
| `addChatMessage(Long appId, String message, ChatHistoryMessageTypeEnum, Long userId)` | 短事务锁定有效应用行，校验并保存消息；与应用删除互斥；写入失败抛异常 |
| `listAppChatHistory(ChatHistoryAppQueryRequest, User)` | 服务层校验归属 / 管理员，拒绝跨应用游标；按 `(createTime, id)` 查询游标前记录，降序取 11 条后保留 10 条、反转 |
| `getQueryWrapper(ChatHistoryQueryRequest)` | 受控筛选、校验类型及时间范围，固定 `createTime DESC, id DESC` |
| `getChatHistoryVoList(List<ChatHistory>)` | BeanUtil 复制至 VO，空列表返回空集合 |
| `removeByAppId(Long)` | 关联逻辑删除，零条也成功；由持有应用行锁的应用删除事务调用 |
| `loadChatHistoryToMemory(long appId, MessageWindowChatMemory, int maxCount)` | 从 MySQL 回灌记忆：查 `createTime DESC, id DESC` 的最近 `maxCount+1` 条 → 丢弃最新 1 条（当前用户消息已入库）→ 反转为老到新 → `chatMemory.clear()`（同时删 `ChatMemoryStore` 中该 id 存量）→ 按时间正序 `add` → 返回加载条数；参数非法或 `RuntimeException` 均 warn 后返回 0，空消息 / 未知类型 / `AI_ERROR` 跳过；由 `AiCodeGeneratorServiceFactory#buildAiCodeGeneratorService` 在 Caffeine 未命中时调用（3.19） |

- **流式持久化**：`AppServiceImpl` 每次订阅独立缓冲，先提交 `user`，完成时提交完整 `ai`；异常 / 空回复 / 取消用 `ai_error` 保留片段和错误说明，第三方详细异常仅进日志。失败记录自身保存失败时记录日志并保留原异常；数据库不可用、进程崩溃或应用已删除时不保证补写错误记录。
- **边界**：移除旧 `save` / `remove` / `update` / `list` / `getInfo` / `page` 六个路由，不开放手工修改历史。查询不自动生成代码；只允许创建者在成功查询为空后发送初始化提示词。历史展示不等于模型 ChatMemory；门面文件保存异常仍按原契约记日志。
- **SQL**：消息使用 `MEDIUMTEXT`；索引 `idx_appId_createTime(appId, isDelete, createTime, id)` 与 `idx_createTime(isDelete, createTime, id)` 支持两类排序。已有库需备份后手动执行 `sql/chat_history_upgrade.sql` 一次，新库用 `create_table.sql`。
- **验证**：新增 34 例与既有 51 例全部通过；MockMvc 加真实权限切面，数据库 / 模型模拟，未运行真实 MySQL 事务或并发锁验证，未启动服务。

## 四、application.yml 配置项

| 配置项 | 值 | 作用 |
|---|---|---|
| `spring.application.name` | `zh-ai-code-mpther` | 应用名 |
| `spring.jackson.date-format` | `yyyy-MM-dd HH:mm:ss` | 日期序列化格式 |
| `spring.jackson.time-zone` | `Asia/Shanghai` | 日期序列化时区 |
| `spring.servlet.multipart.max-file-size` | `5MB` | 单文件容器上传上限，与业务校验一致 |
| `spring.servlet.multipart.max-request-size` | `6MB` | multipart 请求总大小上限，预留表单开销 |
| `zh.upload.directory` | `./tmp/uploads` | 图片本地保存目录，相对于启动工作目录 |
| `zh.upload.base-url` | 空 | 留空取请求访问前缀；反向代理可指定 `https://example.com/api` |
| `zh.chat-memory.key-prefix` | `chat:memory:` | 对话记忆 key 前缀，实际 key 为前缀 + `memoryId`，不能为空白 |
| `zh.chat-memory.ttl` | `3600` | 记忆过期秒数，`0` 表示不过期；负数在 Bean 创建阶段报错 |
| `zh.chat-memory.max-messages` | `80` | 单个记忆窗口保留的消息条数，与工厂默认值一致；保留需求与工具进度以减少重复写入，不是 token / 字节限制，扩大窗口可能增加输入成本 |
| `zh.chat-memory.store-type` | `STRING` | `RedisChatMemoryStore` 存储结构；`JSON` 需 Redis 加载 RedisJSON 模块（P-34） |
| `server.port` | `8123` | 服务端口 |
| `server.servlet.context-path` | `/api` | **所有路径前缀，文档地址也因此带 `/api`** |
| `springdoc.group-configs[0]` | `group=default`、`paths-to-match=/**`、`packages-to-scan=...controller` | yml 中声明的分组（与 `Knife4jConfig.allApi()` 的「全部接口」分组共存，文档里会看到两个分组） |
| `zh.api-doc.title` | `zh-ai-code-mpther 接口文档` | 文档标题 |
| `zh.api-doc.description` | `基于 Spring Boot + Knife4j 的在线接口文档` | 文档描述 |
| `zh.api-doc.version` | `v1.0.0` | 文档版本 |
| `zh.api-doc.contact-name` | `zh` | 联系人 |
| `zh.cors.allowed-origin-patterns` | `*` | 允许的来源（支持通配；生产环境应收窄） |
| `zh.cors.allowed-methods` | `GET,POST,PUT,DELETE,PATCH,OPTIONS,HEAD` | 允许的方法 |
| `zh.cors.allowed-headers` | `*` | 允许的请求头（`*` = 回显预检声明的头） |
| `zh.cors.exposed-headers` | 空 | 前端可读的自定义响应头 |
| `zh.cors.allow-credentials` | `false` | 是否允许携带 Cookie |
| `zh.cors.max-age` | `3600` | 预检结果缓存（秒） |
| `langchain4j.open-ai.chat-model.base-url` | `https://api.deepseek.com` | 仅 `application-local.yml`；DeepSeek 兼容 OpenAI 协议 |
| `langchain4j.open-ai.chat-model.api-key` | `${DEEPSEEK_API_KEY:your-deepseek-api-key}` | 仅 `application-local.yml`；配置后才创建 `ChatModel` Bean，占位值需替换为真实 key |
| `langchain4j.open-ai.chat-model.model-name` | `deepseek-flash` | 模型名（DeepSeek-V4.1-Flash，默认开启思考模式；旧名 `deepseek-chat` 已停用） |
| `langchain4j.open-ai.chat-model.max-tokens` | `8192` | 单次输出 token 上限 |
| `langchain4j.open-ai.chat-model.log-requests` / `log-responses` | `true` | 打印模型请求 / 响应（本地调试用） |
| `langchain4j.open-ai.chat-model.response-format` | `json_object` | 请求体带 `response_format: {type: json_object}`，接口层保证输出合法 JSON（结构化输出用） |
| `langchain4j.open-ai.chat-model.strict-json-schema` | `true` | 仅 `response-format: json_schema` 时生效，配合 `json_object` 无效果 |
| `langchain4j.open-ai.streaming-chat-model.*` | 同 `chat-model`（不含 `response-format` / `strict-json-schema`），另有 `max-retries: 5` | 流式模型 `StreamingChatModel`，供 `*Stream` 方法使用；不配 `response-format`，流式输出原始文本 |
| `langchain4j.open-ai.streaming-chat-model.custom-parameters.thinking.type` | `disabled` | 关闭流式默认思考模式，避免思维链耗尽 `max-tokens` 致内容为空（pitfalls P-33） |
| `zh.reasoning-chat-model.enabled` | `false` | `ReasoningStreamingChatModelConfig` 启用开关；`true` 才注册推理模型 Bean |
| `zh.reasoning-chat-model.model-name` | `deepseek-reasoner` | 推理模型名，可换 `deepseek-chat` + 思考开关 |
| `zh.reasoning-chat-model.max-tokens` | `16384` | 为思维链预留的输出额度（P-33） |
| `zh.reasoning-chat-model.reasoning-effort` | 空 | 非空才下发 `reasoning_effort`（`low`/`medium`/`high`），留空用模型默认 |
| `zh.reasoning-chat-model.return-thinking` / `send-thinking` | `true` | 是否保留 / 多轮回传 `reasoning_content` |
| `zh.reasoning-chat-model.timeout-seconds` | `120` | 流式请求超时秒数（Builder 无 max-retries） |
| `zh.reasoning-chat-model.base-url` / `api-key` | 留空回退 | 未设时回退到 `langchain4j.open-ai.streaming-chat-model.*` |
| `zh.reasoning-chat-model.temperature` | `1.0` | 采样温度 |
| `zh.reasoning-chat-model.log-requests` / `log-responses` | `true` | 推理模型请求 / 响应日志 |
| `spring.data.redis.host` | `${REDIS_HOST:localhost}` | 仅 `application-local.yml`；通用 Jedis 客户端主机，也是 `RedisConfig` 启用条件 |
| `spring.data.redis.port` | `${REDIS_PORT:6379}` | Redis 端口 |
| `spring.data.redis.password` | `${REDIS_PASSWORD:}` | 默认为空，即无密码；有密码时设置环境变量 |
| `spring.data.redis.database` | `${REDIS_DATABASE:0}` | Redis 逻辑数据库编号 |
| `spring.data.redis.timeout` | `${REDIS_TIMEOUT:2000}` | 正整数，单位毫秒，同时作为 Jedis 连接与读写超时；当前配置类不接受 `2s` 等 Duration 字符串 |

**不存在的配置**：`knife4j.*`（当前为纯 UI 模式，写了也不生效，见 pitfalls P-02）

## 五、对外端点

| 用途            | 地址                                                                                   |
|---------------|--------------------------------------------------------------------------------------|
| Knife4j 界面    | `http://localhost:8123/api/doc.html`                                                 |
| 原生 Swagger UI | `http://localhost:8123/api/swagger-ui/index.html`                                    |
| OpenAPI 元数据   | `http://localhost:8123/api/v3/api-docs`                                              |
| 分组配置          | `http://localhost:8123/api/v3/api-docs/swagger-config`                               |
| 分组元数据（中文分组）   | `http://localhost:8123/api/v3/api-docs/全部接口`                                         |
| 健康检查          | `http://localhost:8123/api/health/check`（返回 `ok`）                                    |
| 用户分页示例        | `http://localhost:8123/api/users/page?pageNum=1&pageSize=5&keyword=用户1`              |
| Demo 分页示例     | `http://localhost:8123/api/demo/page?pageNum=1&pageSize=5`                           |
| Demo 删除示例     | `DELETE http://localhost:8123/api/demo/delete`，body `{"ids":[1,2,3]}`                |
| Demo 异常示例     | `http://localhost:8123/api/demo/exception/biz?id=999`、`/wrap`、`/unexpected?index=99` |
| 当前登录用户        | `GET http://localhost:8123/api/user/get/login`（需先调用 `/api/user/login`，携带 Session Cookie） |
| 用户注销          | `POST http://localhost:8123/api/user/logout`（携带 Session Cookie） |
| 脱敏用户查询        | `GET http://localhost:8123/api/user/get/vo/{id}`、`/api/user/list/page/vo?pageNum=1&pageSize=10`（需登录） |
| 应用（用户）        | `POST /api/app/add`、`PUT /api/app/update`、`DELETE /api/app/delete/{id}`、`GET /api/app/get/vo/{id}`、`/api/app/my/list/page/vo`、`/api/app/good/list/page/vo`（需登录，分页每页最多 20） |
| 应用（管理员）       | `DELETE /api/app/admin/delete/{id}`、`PUT /api/app/admin/update`、`GET /api/app/admin/list/page/vo`、`/api/app/admin/get/vo/{id}`（需 admin） |
| 应用代码生成（SSE） | `GET http://localhost:8123/api/app/chat/gen/code?appId=应用ID&prompt=提示词`（需登录、本人应用；提示词需 URL 编码） |
| 生成网站预览 | `GET http://localhost:8123/api/static/{bizType}_{appId}/`（如 `/api/static/multi_file_123/`，无需登录；应用不存在或已删除返回 404） |
| 应用部署 | `POST http://localhost:8123/api/app/deploy`，body `{"appId":"应用ID"}`（需登录及本人应用，返回 `Result<String>`） |
| 已部署网站 | `GET http://localhost:8123/api/static/deploy/{deployKey}/`（六位字母数字，无需登录；URL 由部署接口返回） |
| 图片上传 | `POST http://localhost:8123/api/file/upload`，multipart 字段 `file`（需登录，PNG / JPEG ≤ 5MB，返回 URL） |
| 上传图片访问 | `GET http://localhost:8123/api/file/images/{filename}`（无需登录，URL 可直接赋给 `cover`） |
| 应用对话历史 | `GET /api/chatHistory/app/list/page/vo?appId=应用ID&beforeId=游标`（首次不传 beforeId，仅创建者或 admin） |
| 管理员历史监管 | `GET /api/chatHistory/admin/list/page/vo?pageNum=1&pageSize=10&appId=应用ID&messageType=ai_error`（筛选可选，仅 admin） |

## 六、依赖清单（pom.xml）

| 依赖                                    | 版本               | scope             | 说明                                                                                    |
|---------------------------------------|------------------|-------------------|---------------------------------------------------------------------------------------|
| `spring-boot-starter-webmvc`          | 4.1.2（parent 管理） | compile           | Web MVC + 内置 validation                                                               |
| `mysql-connector-j`                   | 9.7.0（parent 管理） | runtime           | MySQL 驱动                                                                              |
| `lombok`                              | 1.18.36          | compile（optional） | 注解处理，`@Slf4j` 等                                                                       |
| `spring-boot-starter-webmvc-test`     | 4.1.2            | test              | 测试                                                                                    |
| `hutool-all`                          | 5.8.25           | compile           | 工具集（体积较大，可按需拆 `hutool-core` 等）                                                        |
| `mybatis-flex-spring-boot4-starter`   | 1.11.8           | compile           | MyBatis-Flex 持久层（Spring Boot 4 专用 starter，传递 `mybatis-spring:4.0.0`）                  |
| `mybatis-flex-codegen`                | 1.11.8           | compile           | 代码生成模块，仅 `generator` 包使用                                                              |
| `spring-boot-starter-jdbc`            | 4.1.2（parent 管理） | compile           | 提供 `DataSourceAutoConfiguration` + `spring-jdbc` + `spring-tx`，MyBatis-Flex 自动配置的前置条件 |
| `spring-boot-starter-aspectj`         | 4.1.2（parent 管理） | compile           | AOP 支持（传递 `spring-aop` + `aspectjweaver`），即 Boot 3 的 `spring-boot-starter-aop`              |
| `HikariCP`                            | Boot 管理          | compile           | 数据库连接池（生成器单次元数据连接）                                                                    |
| `springdoc-openapi-starter-webmvc-ui` | 3.2.0            | compile           | OpenAPI 元数据 + 原生 UI                                                                   |
| `knife4j-openapi3-ui`                 | 4.5.0            | compile           | Knife4j 前端静态资源                                                                        |
| `langchain4j-open-ai-spring-boot4-starter` | `${langchain4j.version}` = 1.23.0-beta33 | compile | OpenAI 兼容协议模型自动配置（传递 `langchain4j-open-ai:1.23.0`、`langchain4j-core`、Boot 4 RestClient HTTP 客户端）；未配置 `langchain4j.open-ai.*` 时不创建模型 Bean |
| `langchain4j-spring-boot4-starter`    | `${langchain4j.version}` = 1.23.0-beta33 | compile | 声明式 `@AiService` 自动配置，传递 `langchain4j:1.23.0` 核心                                     |
| `langchain4j-reactor`                 | `${langchain4j.version}` = 1.23.0-beta33 | compile | Reactor 适配，AI Service 方法可返回 `Flux<String>`（流式输出）                                     |
| `langchain4j-community-redis` | `${langchain4j.version}` = 1.23.0-beta33 | compile | Redis 集成，传递引入 Jedis；提供 `RedisChatMemoryStore`（3.15.2 已注册）与 `RedisEmbeddingStore`（未创建） |
| `caffeine` | 3.2.4（parent 管理） | compile | Java 本地（进程内）缓存；当前用于 `AiCodeGeneratorServiceFactory` 的 AI 服务实例缓存（1000 个 / 写后 30 分钟 / 访问后 10 分钟），直接 `Caffeine.newBuilder()` 构建，未引入 `spring-boot-starter-cache`，`@Cacheable` / `CacheManager` 不可用 |

## 七、构建环境约定（本机）

| 项 | 值 |
|---|---|
| Maven 用户级配置 | `C:\Users\Administrator\.m2\settings.xml`（阿里云镜像 + D 盘仓库） |
| 本地仓库 | `D:\java\Maven\repository` |
| IDEA Maven home | `D:\java\maven\apache-maven-3.9.12` |
| 命令行构建前置 | `$env:JAVA_HOME='D:\Java\jdk21'`（系统默认是 JDK 11） |
| 归档仓库 | `C:\Users\Administrator\.m2\repo.bak`（原 C 盘仓库，观察期后清理） |

常用命令：
```powershell
$env:JAVA_HOME='D:\Java\jdk21'
.\mvnw.cmd -B -DskipTests compile        # 编译
.\mvnw.cmd -B test                       # 测试
.\mvnw.cmd -B spring-boot:run            # 启动（会触发 test-compile）
```

## 八、待补充

- `HealthController.check()` 改为 `public` 并返回 `Result.ok("ok")`
- 确定错误码与 HTTP 状态的映射方案（当前全部 400，见 pitfalls P-16）
- 业务层：User / App / ChatHistory 已按受控查询与统一响应打通；`RedisChatMemoryStore` 已接入 `ChatMemory`（`@MemoryId` 取 `appId`），`ChatHistoryServiceImpl#loadChatHistoryToMemory` 在 AI 服务实例缓存未命中时从 MySQL 回灌最近 `max-messages` 条历史，持久化历史与模型上下文已打通
- 静态预览已按目录尾部 `appId` 校验应用存在性（P-38）；部署入口 `/api/static/deploy/{deployKey}/**` 尚未反查 `app.deployKey`，删除应用时也不清理 `tmp` 目录，如需彻底收敛需补部署入口校验或物理清理
- 鉴权方案（若引入 JWT，需在 `Knife4jConfig` 增补 `SecurityScheme`）
