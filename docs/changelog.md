# 变更记录

> 记录本项目的所有变更（遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/) 风格，日期格式 `YYYY-MM-DD`）。
> **维护约定**：任何依赖、配置、类结构、接口的增删改，都在本文件对应日期下新增条目，并同步更新 [file-class-reference.md](file-class-reference.md)；若涉及问题排查，另记入 [pitfalls.md](pitfalls.md)；若有功能 / 链路新增，同步更新 [project-guide.md](project-guide.md)（无新增则不改）。
>
> 最后更新：2026-12-11

## [未发布]

### 变更（Changed，2026-12-11，SSE 流内错误通道与代码块解析容错）

- `controller/AppController.java`：`chatToGenCode` 在 `concatWith(done)` 之后新增 `onErrorResume`，把流开始后的异常转为 `event:error`、`data:{"message":"原因"}`；`BizException` 直接透出原因，其他异常统一为「生成中断，请稍后重试」并丢弃原消息，避免把第三方细节（如请求参数、凭据）透给前端。`done` 与 `error` 互斥，出错后不再追加 `done`。
- `exception/GlobalExceptionHandler.java`：兜底 `handleException(Exception, HttpServletResponse)` 新增 SSE 守卫——响应已提交或 Content-Type 为 `text/event-stream` 时记 `error` 日志后返回 `null`（未提交时把状态码置 500），不再尝试写 JSON `Result`，消除 `HttpMessageNotWritableException: No converter for [...] with preset Content-Type 'text/event-stream'` 与 `Failure in @ExceptionHandler` 刷屏。其余分支保持 `.contentType(application/json)`（P-29）。返回 `null` 的安全性已用 `javap` 核对 Spring Framework 7.0.10 `HttpEntityMethodProcessor#handleReturnValue`：`setRequestHandled(true)` 后 `if (returnValue == null) return;`。
- `core/parser/CodeParser.java`：正则拆成 `closedBlock` / `unclosedBlock` 两套，容忍 ```` ``` html ```` 前的空格、围栏后的附加属性（如 ```` ```html title="index.html" ````）、CRLF 换行；结束围栏缺失（`max-tokens` 截断）时取剩余全文兜底。`extractCode` 改为三参 `(content, closedPattern, unclosedPattern)`，新增 `describeCodeBlocks` 输出 `长度=N，html=完整/未闭合(疑似截断)/缺失` 等诊断信息，仅用于日志。
- `core/handler/HtmlCodeHandler.java` / `MultiFileCodeHandler.java`：改用三参 `extractCode`；`MultiFileCodeHandler` 补 Lombok `@Slf4j`，html 块缺失时 `warn` 打印 `describeCodeBlocks`，用于区分「增量只回局部片段」与「输出被截断」。错误文案改为可操作提示：「本轮回复中没有完整的 html 代码块，已有文件未被覆盖；请重试或要求返回完整的 html + css + js 代码块」。
- 未改动：门面 `saveGeneratedCode` 的 `codeContent.contains("```")` 判定仍属假阳性门槛（P0 未授权）、`MultiFileCodeHandler.saveFiles` 仍会在有 html 时把缺失的 css / js 写成空文件（P0 S2）、提示词未加固；没有新增端点、配置项或 Maven 依赖。
- 测试：新增 `core/parser/CodeParserTest` 8 例、`controller/AppControllerStreamErrorTest` 3 例、`exception/GlobalExceptionHandlerTest` 3 例；与门面流式 / 保存用例合计 33 例通过。未启动服务、未调用真实模型、未提交。

### 验证（Verified，2026-12-11，流内错误与解析容错）

- `$env:JAVA_HOME='D:\Java\jdk21'; .\mvnw.cmd -B -o test "-Dtest=CodeParserTest,AppControllerStreamErrorTest,GlobalExceptionHandlerTest,AiCodeGeneratorFacadeStreamTest,AiCodeGeneratorFacadeSaveTest"` → `Tests run: 33, Failures: 0, Errors: 0`，`BUILD SUCCESS`（解析 8 + 流内错误 3 + 全局异常 3 + 门面流式 12 + 门面保存 7），耗时约 11.5 秒。
- 覆盖点：BizException 只产生 1 个 `event:error` 且不再追加 `done`；非业务异常文案为「生成中断」且断言不透出 `secret-token` 一类细节；正常流仍为 `data:{"d":"片段"}` + `event:done`；committed 与未提交两种 SSE 响应均不再返回 JSON 体（后者状态置 500）；普通响应仍返回 `application/json` 的 `Result`；` ``` html title=...`、CRLF、未闭合围栏三种变体均可解析，且诊断串能区分 `html=缺失` 与 `html=未闭合(疑似截断)`。
- 首次运行有 3 例 `UnnecessaryStubbingException`（`AppControllerStreamErrorTest` 多存根了 `loginUser.getId()`，而控制器只把登录用户透传给 `AppService`、不读字段），删除该存根后复跑全绿。
- 未启动服务、未真实调用模型；浏览器 / 前端 `EventSource` 对 `event:error` 的展示与重连行为未实测。

### 变更（Changed，2026-12-11，80 条记忆与 Vue 批量写入）

- `zh.chat-memory.max-messages` 显式配置与工厂默认值统一由 20 改为 80，保留需求与工具写入进度；按消息条数而非 token 限制，扩大窗口可能增加输入成本。工具轮次上限保持 30。
- `CodeFileWriteTool` 新增 `writeCodeFiles(@ToolMemoryId Object, List<CodeFile>)`，schema 只暴露 `files` 数组，每项含 `filePath` / `content`；每批严格 3～5 个文件，复用单文件路径隔离与 UTF-8 整体覆盖，规范化重复路径拒绝再次覆盖。逐文件返回结果，部分失败不回滚成功项；不足 3 个的尾批或失败项用保留的 `writeCodeFile`。
- Vue 提示词要求先列最小完整清单、按依赖批量写入、更新成功 / 失败 / 剩余状态；全部成功后一句完成提示并立即停止，禁止为了复核或美化重写成功文件。连续两次失败无法纠正则报告未完成；声明没有读取、终端、构建或删除工具。防幻觉提示同步两个工具名。
- 未新增 npm 构建 / 部署、持久化进度或流内错误事件；清单与停止规则属于提示词约束，不是后端完整性校验。

### 验证（Verified，2026-12-11，Vue 源码生成正常完成）

- JDK 21 离线回归：`mvnw -B -o test -Dtest=CodeFileWriteToolTest,AiCodeGeneratorServiceFactoryTest,AiCodeGeneratorFacadeStreamTest,AppServiceImplChatHistoryTest`，47 例（13 + 4 + 12 + 18），失败 / 错误 / 跳过均 0，`BUILD SUCCESS`。批量新增 7 例覆盖 schema、3～5 批量、非法大小 / 记忆 ID、路径隔离、规范化重复、空参数与 I/O 部分失败。
- 仅一次真实模型生成：应用 `488958776024584192`，个人技术博客，SSE 请求耗时 61.856 秒；4 次 `writeCodeFiles`，每次位于不同模型工具响应，计 4 轮，批次为 4 + 4 + 3 + 4，共 15 个文件全部成功，无重复覆盖或失败重试；最终说明不消耗工具轮，SSE 正常发送 `event:done`。
- 相比前次落盘 15 文件却耗尽 30 轮并中断，本次在 4 轮内正常完成；这是单次样本，不保证所有需求都能用相同轮次完成，也未统计 token / 费用。未执行 npm 安装、构建或页面运行验证。
- 证据保留：`tmp/verify-batch-18124.log`、`tmp/verify-batch-sse.txt`、`tmp/code_output/vue_project_488958776024584192/`。测试完成后验证服务及 Maven / cmd 父进程全部关闭，18124 已释放，未停止用户原有实例。
- 文档同步：四份文档更新 80 条窗口、批量契约与实测边界；P-42 回填优化结果，P-41 / P-43 / P-44 的构建、成本闸门与后端完整性校验缺口仍保留。

### 变更（Changed，2026-12-11，创建应用可选生成类型与 Vue 生成加固）

- `AppAddRequest` 新增选填 `codeGenType`（`html` / `multi_file` / `vue_project`）；`AppServiceImpl#createApp` 用枚举校验并保存，不传或空白默认 `multi_file`，非法值返回 `40000`。既有应用类型不变，无数据库结构变更。
- `AiCodeGeneratorServiceFactory.MAX_TOOL_CALLING_ROUND_TRIPS` 从 5 调到 30；轮次包含重写与重试，不等同于文件数量。
- Vue 提示词的 `vite.config.js` 示例补 `import { fileURLToPath, URL } from 'node:url'`。未新增 npm 构建、预览或部署能力。

### 验证（Verified，2026-12-11，真实 Vue 请求未完整通过）

- JDK 21 启动验证实例成功（8124；8123 已由用户原有 IDEA 实例占用，未停止该实例）。Redis `PING` 返回 `PONG`，真实注册、登录和 `vue_project` 创建成功；非法类型 `react` 返回 `40000`。
- 仅发起一次 Vue SSE 生成，应用 `488952515824455680`，约 108 秒，落盘 15 个文件（含三页 `.vue`、路由、入口及配置）；生成的 `vite.config.js` 包含 `node:url` import。
- **未通过完整端到端验证**：日志报 `exceeded 30 tool calling round trips (maxToolCallingRoundTrips)`，SSE 未发 `done`，curl 返回 18；流开始后全局 JSON 错误响应还触发 `HttpMessageNotWritableException`。未继续增加上限、未追加模型调用、未运行 npm 构建。日志与响应保留于 `tmp/verify-8124.log`、`tmp/verify-sse.txt`。
- `mvnw -B -o test -Dtest=AppServiceImplChatHistoryTest,AiCodeGeneratorServiceFactoryTest`：22 例，失败 / 错误均 0，`BUILD SUCCESS`；新增 3 例覆盖默认类型、全部合法枚举、非法类型 / 空 prompt 不保存。
- 验证服务与 Maven / cmd 父进程已关闭，8124 已释放；8123 原有进程保持不变。
- 文档同步：类与接口清单更新创建契约和轮次；踩坑记录新增 P-45、回填 P-42 与修正 P-44；项目讲解同步创建入口和真实验证边界。

### 记录（Noted，2026-12-08，登记 Vue 工具模式的四项未解决问题）

- 未改代码，仅在 [pitfalls.md](pitfalls.md) 登记四条标注**未解决**的事项，供后续任务直接取用：
  - **P-41** Vue 工程只能落盘、缺 npm 构建能力，`deployApp` 对 `OutputMode.TOOL` 返回 `10003` 是有意拒绝而非实现；候选方案（`CodeBuilderExecutor` + `ProcessBuilder`）与 RCE 安全前提已写明。
  - **P-42** Vue 工具模式端到端从未真实跑通（本轮只有编译 + Mock 单测）：`deepseek-reasoner` 是否支持 function calling、思维链抢占 `max-tokens: 16384`、`return-thinking` 与 `Flux<String>` 只透传 `content`、轮次上限 5 是否够用，四点均无实测证据。
  - **P-43** 工具模式 token 成本无闸门：澄清 `maxToolCallingRoundTrips` 与 `max-tokens` 都不是会话/账户预算；记录四项放大路径（源码进对话记忆每轮重发、`MessageWindowChatMemory$Builder` 在 1.23.0 **无 `evictionPolicy`**（`javap` 核对）、`sendExceptionMessageToLlm` 每次重试加一轮、思维链按输出计费）与四项候选方案，均未实施。
  - **P-44** `verifyToolOutput` 只识别「零文件」，识别不了部分写入与轮次截断；`afterToolExecution` 无结构化计数且代理跨请求复用，故需按 `memoryId` 记录写入清单才能比对。
- 索引表新增四行并统一加 `【未解决】` 前缀，文件头写明约定：落地后去前缀并补「解决 / 验证」两段。
- [project-guide.md](project-guide.md) 第七节现存问题清单同步引用 P-41 ~ P-44；`file-class-reference.md` 未改（无类 / 配置 / 端点变化）。

### 变更（Changed，2026-12-08，Vue 工程接入工具模式，落盘失败不再静默）

- `model/enums/CodeGenTypeEnum.java`：新增内嵌枚举 `OutputMode { PARSER, TOOL }` 与字段 `mode`（`HTML` / `MULTI_FILE` = `PARSER`，`VUE_PROJECT` = `TOOL`）。「该类型是否支持、产物怎么落盘」由枚举推导，不再由调用方维护白名单。
- `ai/AiCodeGeneratorService.java`：新增 `generateVueProjectCodeStream(@MemoryId String, @V("appDir") String, @UserMessage String)`，提示词取 `prompt/codegen-vue-project-system-prompt.txt`。`appDir` 是本应用产物目录的绝对路径，用于填充提示词里的 `{{appDir}}`——模型无法得知 `appId`，不注入只能猜路径，工具必拒写并白耗一轮工具往返。
- `ai/AiCodeGeneratorServiceFactory.java`：Caffeine 缓存 key 由 `appId` 改为复合 key（默认模型 `appId`、推理模型 `reasoning:appId`），新增 `getReasoningAiCodeGeneratorService(Long)` 与私有 `createAiCodeGeneratorService(boolean reasoning)` / `resolveStreamingChatModel(boolean)`；推理模型改用 `@Autowired(required = false)` + `@Qualifier("reasoningStreamingChatModel")` 注入（两个 `StreamingChatModel` Bean 共存，不能按类型注入），`zh.reasoning-chat-model.enabled=false` 时字段为 null，记 `warn` 后退回默认流式模型。3.15.3 的推理 Bean 自本次起真正进入调用链。
- `core/AiCodeGeneratorFacade.java`：两个入口的 `switch` 改为对枚举穷尽（去掉 `default`，新增类型未处理即编译失败），`VUE_PROJECT` 同步入口显式报「仅支持流式生成」，流式入口取推理专用代理并注入 `appDir`。**关键修正**：落盘从 `doOnComplete`（异常被 `catch` 只记日志 → 回复完整、HTTP 200、磁盘无产物的静默半成功）改为 `concatWith(Mono.fromRunnable(...))`，落盘异常转为下游 `onError`；同时两级豁免避免把正常对话误报为失败——`PARSER` 回复不含代码块围栏即按对话处理跳过落盘，`TOOL` 由新增的 `verifyToolOutput` 只在应用目录 0 文件时抛「AI 未通过工具写入任何文件」。另新增私有 `appOutputDir` / `countWrittenFiles`（`Files.walk` 统计，目录缺失或 IO 异常算 0）。
- `service/impl/AppServiceImpl.java`：`chatToGenCode` 删除 `codeGenType` 白名单（原硬编码 `HTML / MULTI_FILE`，只保留 `== null` 校验），支持性改由枚举 + 门面穷尽 switch 在编译期保证；`deployApp` 新增第 7 步守卫，`OutputMode.TOOL` 的产物未经构建静态复制只会得到白页，返回 `10003`「该生成类型的产物需要构建后才能访问，暂未支持直接部署」。
- `src/main/resources/prompt/codegen-vue-project-system-prompt.txt`：「严格输出约束」重写为声明唯一工具 `writeCodeFile`（`filePath` 必须以 `{{appDir}}` 为前缀的绝对路径、`content` 为完整覆盖内容、禁止调用未注册的 readFile / writeFile / createDir、不得回贴工具返回的相对路径），删除「特别注意」中描述不存在的文件读取 / 修改 / 删除工具的段落。
- `ai/tools/CodeFileWriteTool.java`：`resolveTarget` 对相对路径改为重定位——`appDirs(appId)` 扫 `code_output` 下目录名以 `_{appId}` 结尾的目录，恰好 1 个则以它为基准，否则退回根目录；拒绝消息追加 `appDirHint(appId)` 列出可用目录名（无目录时说明目录随首次写入自动创建）。
- 测试：`AiCodeGeneratorFacadeStreamTest` 9 → 12 例（Vue 零写入必须报 `onError`、Vue 已有产物时透传并跳过解析器且注入的 `appDir` 为绝对路径 + 目录名 `vue_project_{appId}`、Vue 同步入口拒绝）；`AiCodeGeneratorServiceFactoryTest` 3 → 4 例（推理代理独立 key 命中、与标准代理非同一实例、`null` appId 两入口）；`CodeFileWriteToolTest` 5 → 6 例（相对路径重定位）；`AppServiceImplChatHistoryTest` 原「vue_project 被白名单拒绝」断言改用 `unknown_type`，新增 `vueProject_noLongerBlockedBeforeReachingFacade`。
- 顺带修复既有测试缺陷：`AppServiceImplDeployTest#createMvc()` 只给 `AppController` 注入依赖，`new StaticResourceController()` 的 `appService` 为 null，P-38 新增的 `isAppAvailable` 触发 NPE 使部署后 GET 返回 400；补 `ReflectionTestUtils.setField(staticController, "appService", service)`。该缺陷本次改动前已存在。
- 验证：`$env:JAVA_HOME='D:\Java\jdk21'; .\mvnw.cmd -q -o compile` 通过；`mvnw -o test -Dtest=CodeFileWriteToolTest,AiCodeGeneratorServiceFactoryTest,AiCodeGeneratorFacadeStreamTest,AiCodeGeneratorFacadeSaveTest,AppServiceImplDeployTest,AppServiceImplChatHistoryTest,StaticResourceControllerTest` → `Tests run: 64, Failures: 0, Errors: 0`，`BUILD SUCCESS`。未启动服务、未真实调用模型、8123 空闲、无残留测试目录。**Vue 端到端仍未实测**：`deepseek-reasoner` 是否支持 function calling、思维链与 `max-tokens` 抢占（P-33）、缺少 npm 构建环节，均需真实环境验证。
- 文档同步：[file-class-reference.md](file-class-reference.md) 技术栈行、目录结构与测试清单、3.15.3 现状、3.19 接口方法表 / 实例缓存 / 工具调用与防幻觉、3.22 门面异常与流式机制；[pitfalls.md](pitfalls.md) 新增 P-40 并更新 P-39 遗留边界；[project-guide.md](project-guide.md) 一句话说明、能力表、5.1 流程与方法表、5.2 落盘与部署现状、第七节问题清单。

### 变更（Changed，2026-12-08，工具调用增加防幻觉兜底）

- `ai/AiCodeGeneratorServiceFactory.java`：`createAiCodeGeneratorService()` 的 `AiServices.builder(...)` 在 `.tools(codeFileWriteTool)` 之后新增四项幻觉兜底——`.hallucinatedToolNameStrategy(request -> ToolExecutionResultMessage.from(request, HALLUCINATED_TOOL_HINT))`（模型编出未注册的工具名时，把纠正指令当工具结果回传而不是中断整次生成，并记 `warn`）、`.toolArgumentsErrorHandler(ToolArgumentsErrorHandler.sendExceptionMessageToLlm())`（参数不是合法 JSON / 缺字段 / 类型不符时让模型重试）、`.maxToolCallingRoundTrips(5)`（新增常量 `MAX_TOOL_CALLING_ROUND_TRIPS`，防止反复调用不收尾）、`.beforeToolExecution` / `.afterToolExecution` 日志（工具名、返回值、`hasFailed`、耗时），用于核对「模型声称已写文件」是否真有落盘调用。新增常量 `HALLUCINATED_TOOL_HINT` 写明只提供了 `writeCodeFile`，且要求「无法写入时不得谎称已写入，直接按格式输出代码」。
- 1.23.0 核对（`javap`）：`AiServices` 有 `hallucinatedToolNameStrategy(Function<ToolExecutionRequest, ToolExecutionResultMessage>)`、`toolArgumentsErrorHandler` / `toolExecutionErrorHandler`、`maxToolCallingRoundTrips(int)`、`beforeToolExecution` / `afterToolExecution`；`HallucinatedToolNameStrategy` 枚举只有 `THROW_EXCEPTION` 一个内置值（即框架内置行为是抛异常中断本次调用），因此改用自定义 `Function` 做非中断式纠正。`ToolExecutionResultMessage.from(ToolExecutionRequest, String)` 用于把结果与请求 id 对齐。
- 未改动：`CodeFileWriteTool` 本体、提示词、解析器 / 保存器、HTTP / SSE 端点、配置项与依赖。工具名幻觉与非法参数属于框架层兜底，工具内部已有的「写入失败：」返回与目录边界校验保持原样。
- 遗留：模型「声称已写入但实际没调用工具」这一类幻觉无法靠框架策略拦截（没有工具调用就不会触发上述回调），只能靠 `afterToolExecution` 日志留痕事后核对，或在提示词 / 门面后置校验中处理；提示词仍未声明该工具。
- 验证：`$env:JAVA_HOME='D:\Java\jdk21'; mvnw -q -o compile` 通过（`COMPILE_EXIT=0`）；`mvnw -o test -Dtest=AiCodeGeneratorServiceFactoryTest,CodeFileWriteToolTest` → `Tests run: 8, Failures: 0, Errors: 0`，`BUILD SUCCESS`（工厂用例通过说明新增的构建选项在 `AiServices.build()` 校验下可正常构建代理）。未启动服务、未真实调用模型、8123 未被占用；幻觉路径未做真实模型实测。
- 文档同步：[file-class-reference.md](file-class-reference.md) 3.19 工具调用段新增「防幻觉兜底」说明；[pitfalls.md](pitfalls.md) 新增 P-39；无新增链路与端点，[project-guide.md](project-guide.md) 未改。

### 新增（Added，2026-12-08，AI 文件写入工具）

- 新增 `ai/tools/CodeFileWriteTool.java`（`@Component`，`@Slf4j`）：`@Tool(name = "writeCodeFile")` 方法三个参数——`@ToolMemoryId Object memoryId`（框架注入，不进工具 schema）、`@P` 标注的文件绝对路径、文件内容。写盘用 `Files.createDirectories` + `Files.writeString`（UTF-8，`CREATE / WRITE / TRUNCATE_EXISTING`，存在即整体覆盖）；成功返回**相对项目根目录**的路径（`\` 统一换成 `/`，如 `tmp/code_output/multi_file_123/style.css`），失败返回以「写入失败：」开头的原因文本，模型可据此改参重试。
- appId 来源：工厂以 `String.valueOf(appId)` 作为 `@MemoryId`，`@ToolMemoryId` 把同一个值注入工具，`Long.parseLong` 失败（如默认记忆 id `default`、空值）直接拒写，因此写入天然按应用隔离，模型无法伪造 appId。
- 边界校验：路径先 `toAbsolutePath().normalize()` 再断言 ① 位于 `AppConstant.CODE_OUTPUT_ROOT_DIR` 内 ② 首段目录名以 `_{appId}` 结尾（即 `{bizType}_{appId}`），拦截 `..` 穿越与跨应用写入；`filePath` 传相对路径时按 `code_output` 根目录补全。
- `ai/AiCodeGeneratorServiceFactory.java`：`@Resource` 注入 `CodeFileWriteTool`，`createAiCodeGeneratorService()` 的 `AiServices.builder(...)` 新增 `.tools(codeFileWriteTool)`，同步与流式四类方法均获得该工具；工具为无状态单例，被全部 appId 的代理共用。
- 未改动：提示词文件、解析器 / 保存器、HTTP / SSE 端点、数据库、Maven 依赖与配置项（`zh.*` 无新增）。既有落盘链路（`CodeFileSaverExecutor`）仍照常工作，工具写入是新增的第二条落盘路径。
- 测试：新增 `ai/tools/CodeFileWriteToolTest` 5 例（真实写盘到 `tmp/code_output/multi_file_990001/`，`@AfterEach` 清理）：绝对路径写入并返回相对路径、重复写入覆盖、越出 `code_output` 拒绝、写别应用目录与 `..` 穿越拒绝、非数字 / `null` memoryId 与空路径 / 空内容拒绝。
- 顺带修复既有测试缺陷：`AiCodeGeneratorServiceFactoryTest#setUp` 用 `ReflectionTestUtils` 设的字段名 `streamingChatModel` 与工厂实际字段 `openAiStreamingChatModel` 不一致，3 例全部报 `Could not find field`（本次改动前已存在）；改为正确字段名，并补注入 `codeFileWriteTool`（否则 `.tools(null)` 构建代理失败）。
- 验证：`mvnw -o test -Dtest=CodeFileWriteToolTest,AiCodeGeneratorServiceFactoryTest` → `Tests run: 8, Failures: 0, Errors: 0`，`BUILD SUCCESS`（工厂用例通过说明 `AiServices` 能正确扫描 `@Tool` / `@P` / `@ToolMemoryId` 并构建代理）。未启动服务、未真实调用模型、8123 未被占用；模型实际发起工具调用的端到端行为未实测。
- 文档同步：[file-class-reference.md](file-class-reference.md) 目录结构 `ai/tools/`、测试清单、技术栈 AI 框架行、3.19 新增「工具调用」小节；[project-guide.md](project-guide.md) 能力表新增工具写入链路一行。无新坑，[pitfalls.md](pitfalls.md) 未改。

### 新增（Added，2026-12-08，DeepSeek 深度推理流式模型配置）

- 新增 `config/ReasoningStreamingChatModelConfig.java`（`@Configuration(proxyBeanMethods = false)`）：用 `OpenAiStreamingChatModel.builder()` 手动注册独立命名的 `reasoningStreamingChatModel` Bean，走 OpenAI 兼容协议直连 DeepSeek 并开启思考（`returnThinking` / `sendThinking`，可选 `reasoningEffort`），用于提升复杂需求的代码生成质量。`@ConditionalOnProperty(prefix = "zh.reasoning-chat-model", name = "enabled", havingValue = "true")`，`application.yml` 默认 `enabled: false`，不改变现有行为。
- 配置项 `zh.reasoning-chat-model.*`（`application.yml` 给默认块，`application-local.yml` 示例 `enabled: true`）：`model-name` 默认 `deepseek-reasoner`、`temperature` 1.0、`max-tokens` 16384（为思维链预留额度，呼应 pitfalls P-33 的「保留思考需放大 max-tokens」重新评估条件）、`reasoning-effort`（留空不下发）、`return-thinking` / `send-thinking` true、`timeout-seconds` 120、`log-requests` / `log-responses` true；`base-url` / `api-key` 留空时经 `@Value` 默认值回退到 `langchain4j.open-ai.streaming-chat-model.*`，避免重复密钥。Bean 方法内 `Assert` 校验 base-url / api-key / model-name 非空、`max-tokens > 0`、`timeout-seconds > 0`。
- 1.23.0 核对：`OpenAiStreamingChatModelBuilder` 无 `maxRetries`（流式不重试），故未设重试；改用 `timeout(Duration)`。与既有 `openAiStreamingChatModel` 并存不冲突——工厂 `@Resource` 按字段名 `openAiStreamingChatModel` 注入，`@AiService` 未在接口启用。
- **本次只注册 Bean**，当时尚未接入 `AiCodeGeneratorServiceFactory` 的调用链；同日「Vue 工程接入工具模式」条目起，`AiCodeGeneratorServiceFactory` 的 Vue 专用代理已引用该 Bean（`enabled=false` 时自动退回默认流式模型）。无新增 HTTP / SSE 端点。
- 验证：`$env:JAVA_HOME='D:\Java\jdk21'; mvnw -q -o compile` 通过，`ReasoningStreamingChatModelConfig.class` 产出；默认 `enabled: false` 不改变启动行为。未启动服务、未真实调用模型、8123 未被占用。
- 文档同步：[file-class-reference.md](file-class-reference.md) 目录结构 config 段新增该类、新增 3.15.3 小节、第四节配置项表新增 `zh.reasoning-chat-model.*` 行、技术栈 AI 框架行补注。

### 变更（Changed，2026-12-05，生成网站预览增加应用存在性校验）

- `controller/StaticResourceController.java`：新增 `@Autowired AppService`（类上同时新增 Lombok `@Slf4j`；此处不用项目统一的 `@Resource`，因为本类已导入 `org.springframework.core.io.Resource`，同名冲突）；`serveStaticResource` 先过私有 `isAppAvailable(deployKey)` 闸门——取目录名最后一个 `_` 之后的数字串作 `appId`，`appService.getById(appId)` 查不到（不存在或已逻辑删除）即返回 404 并记 `info`；解析不出合法 `appId`（无分隔符 / 尾部为空 / 非数字 / 溢出 / 非正数）直接 404 且不查库。方法签名、路由与原有重定向 / 默认首页 / 越界校验行为不变。
- 背景：应用删除只逻辑删库、不清 `tmp` 目录（P-32），而预览接口原本完全不查库，目录名一旦泄露就能访问已删除应用的网页。`GET /api/static/deploy/{deployKey}/**` 本次未改（六位随机 `deployKey` 与 `appId` 不同源）。
- 代价：一次页面加载（`index.html` / `style.css` / `script.js`）变为 3 次主键查询，未加缓存。
- 测试：新增 `controller/StaticResourceControllerTest` 5 例（Mock `AppService` + `MockHttpServletRequest`，不依赖 `tmp` 真实文件），覆盖应用不存在返回 404、应用存在越过闸门进入 301、四类非法目录名不查库。
- 验证：`mvnw -B test "-Dtest=StaticResourceControllerTest"` → `Tests run: 5, Failures: 0, Errors: 0`；未启动服务、未连真实 MySQL、未做浏览器端到端验证。
- 文档同步：[file-class-reference.md](file-class-reference.md) 3.26 与对外端点表；[pitfalls.md](pitfalls.md) 新增 P-38；[project-guide.md](project-guide.md) 预览能力行补上校验前提。

### 变更（Changed，2026-12-05，AI 服务实例缓存未命中时从 MySQL 回灌对话记忆）

- `ai/AiCodeGeneratorServiceFactory.java`：`@Resource` 注入 `ChatHistoryService`；`buildAiCodeGeneratorService(appId)` 先建 `MessageWindowChatMemory`（`id = String.valueOf(appId)`、`maxMessages`、共享存储），再调 `loadChatHistoryToMemory(appId, chatMemory, maxMessages)` 回灌最近历史，日志里带上回灌条数，最后构建代理。Caffeine 命中时不查库；未命中（首次访问 / 30 分钟写过期 / 10 分钟空闲过期 / 容量淘汰）时才回灌。回灌失败按原逻辑返回 0，不影响生成。
- 修正：记忆存储改为在 `@PostConstruct initChatMemoryStore()` 中解析一次并作为字段共用。原来每次构建代理都会 `new InMemoryChatMemoryStore()`，没配 Redis 时回灌写入的存储和代理读取的存储不是同一个（见 [pitfalls.md](pitfalls.md) P-37）。
- 循环依赖：`ChatHistoryServiceImpl` 只注入 `AppMapper`，不依赖工厂；`contextLoads` 通过。
- 测试：新增 `ai/AiCodeGeneratorServiceFactoryTest` 3 例。门面 Save / Stream 测试已经整体 mock 掉工厂，回灌逻辑走不到，因此无需新增 mock，代码未改。
- 验证：`mvnw -B test "-Dtest=AiCodeGeneratorServiceFactoryTest,AiCodeGeneratorFacadeSaveTest,AiCodeGeneratorFacadeStreamTest,ZhAiCodeMptherApplicationTests"` → `Tests run: 20, Failures: 0, Errors: 0`，`BUILD SUCCESS`；未启动服务，未调用真实模型。
- 文档同步：[file-class-reference.md](file-class-reference.md) 3.19 / 3.28 / 现状小结；[pitfalls.md](pitfalls.md) 新增 P-37；[project-guide.md](project-guide.md) 对话记忆链路补上回灌一步。

### 新增（Added，2026-12-05，从 MySQL 加载对话历史到记忆窗口）

- `service/ChatHistoryService.java` / `service/impl/ChatHistoryServiceImpl.java`：新增 `int loadChatHistoryToMemory(long appId, MessageWindowChatMemory chatMemory, int maxCount)`，类上新增 Lombok `@Slf4j`。流程：按 `appId` 查 `createTime DESC, id DESC` 的最近 `maxCount + 1` 条 → 丢弃最新 1 条（当前用户消息已入库）→ `Collections.reverse` 成「老 → 新」→ `chatMemory.clear()`（同时删除 `ChatMemoryStore` 里该 id 的存量消息，防重复叠加）→ 按时间正序 `add(UserMessage/AiMessage)` → 返回实际加载条数。
- 容错：`appId <= 0`、`chatMemory == null`、`maxCount <= 0` 直接 warn 返回 0；整段查询与写入用 `try/catch (RuntimeException)` 兜底，失败只记 `warn` 并返回 0，不影响本次生成。空消息、未知类型、`AI_ERROR`（失败/中断输出）跳过不灌入上下文。
- 本次只新增服务方法，**尚未在 `AiCodeGeneratorServiceFactory` 或 `AppServiceImpl` 中调用**，故现有 HTTP / SSE 链路行为不变，`project-guide.md` 未改。
- 验证：`mvnw -B compile`，`BUILD SUCCESS`；未启动服务、未跑测试、未连接真实 MySQL。
- 文档同步：[file-class-reference.md](file-class-reference.md) 3.28 Service 方法表新增一行，并修正「待补充」中已失效的「存储 Bean 已就绪但未接入 `ChatMemory`」。

### 变更（Changed，2026-12-05，门面改为经工厂按 appId 取 AI 服务实例）

- `core/AiCodeGeneratorFacade.java`：`@Resource AiCodeGeneratorService` 改为 `@Resource AiCodeGeneratorServiceFactory`，4 处生成调用改为 `getAiCodeGeneratorService(appId).generate*Code(String.valueOf(appId), prompt)`；同步方法在方法体首行取实例，流式方法把取实例放进 `Supplier` 内（仍在 `Flux.defer` 里，未订阅不会取实例）。对外方法签名与异常行为不变。
- `ai/AiCodeGeneratorServiceFactory.java`：`buildAiCodeGeneratorService` 与 `@Bean aiCodeGeneratorService()` 合并为共用私有 `createAiCodeGeneratorService()`；缓存加载时多打一行 `info` 日志。关键修正：按 appId 缓存的代理也改用 `chatMemoryProvider`，因为接口方法带 `@MemoryId`，LangChain4j 会拒绝配单个 `chatMemory` 的组合（见 [pitfalls.md](pitfalls.md) P-35 的「连带约束」）。`@Bean` 保留，`AiCodeGeneratorServiceTest` 仍注入它真实调用模型。
- 测试：`AiCodeGeneratorFacadeSaveTest` / `AiCodeGeneratorFacadeStreamTest` 增加 `@Mock AiCodeGeneratorServiceFactory`，`@BeforeEach` 用 `Mockito.lenient()` 固定返回同一个 mock，原有存根与断言不变。
- 验证：`mvnw -B test "-Dtest=AiCodeGeneratorFacadeSaveTest,AiCodeGeneratorFacadeStreamTest,ZhAiCodeMptherApplicationTests"`，`Tests run: 17, Failures: 0, Errors: 0`，`BUILD SUCCESS`；未启动服务、未真实调用模型。
- 文档同步：[file-class-reference.md](file-class-reference.md) 3.19「实例缓存」、3.22「注册方式」改写；[pitfalls.md](pitfalls.md) P-35 补「连带约束」；链路与接口未变，[project-guide.md](project-guide.md) 未改。
- 另：`getAiCodeGeneratorService` 补注释说明 `Cache#get(key, loader)` 的「未命中即构建并写回缓存、同 key 并发只计算一次」语义（易被误读为只做查询），仅注释改动，行为与编译结果不变。

### 变更（Changed，2026-12-05，AI 服务实例缓存增加移除日志）

- `ai/AiCodeGeneratorServiceFactory.java`：类上新增 Lombok `@Slf4j`（该类原本没有 logger 字段，直接用 `log` 会报「找不到符号」），Caffeine 的 `removalListener` 改为 `log.info("AI 服务实例移出缓存，appId: {}, 原因: {}", key, cause)`，`cause` 为 `RemovalCause`（`EXPIRED` 过期 / `SIZE` 容量淘汰 / `EXPLICIT` 手动删除），不打印 `value`（动态代理 `toString` 无信息量）。
- 日志级别取 `info`：单个应用约 30 分钟才可能出现一次，量级很小，便于观测缓存回收。
- 验证：`mvnw -B compile`，`BUILD SUCCESS`；未启动服务、未跑测试。

### 变更（Changed，2026-12-05，AI 服务实例接入 Caffeine 缓存）

- `ai/AiCodeGeneratorServiceFactory.java`：新增 `Cache<Long, AiCodeGeneratorService>` 字段（`Caffeine.newBuilder()`，`maximumSize(1000)`、`expireAfterWrite(30 分钟)`、`expireAfterAccess(10 分钟)`）；`getaiCodeGeneratorService(Long)` 更名为 `getAiCodeGeneratorService(Long appId)`，改为先查缓存、未命中才由私有 `buildAiCodeGeneratorService` 建代理；`appId` 为 `null` 时抛 `IllegalArgumentException`。原方法无调用方，重命名不影响现有链路。
- 缓存只缓存「按 appId 绑定 `chatMemory` 的代理」；`@Bean aiCodeGeneratorService()`（`chatMemoryProvider` 版）未变，门面与 HTTP / SSE 接口行为也不变。
- 过期不会丢上下文：`MessageWindowChatMemory` 自身无消息列表，`messages()` 每次从 `ChatMemoryStore` 按 id 读取，因此重建代理后仍能读到 Redis / 内存里的历史。
- 验证：`mvnw -B test "-Dtest=RedisChatMemoryStoreConfigTest,ZhAiCodeMptherApplicationTests"`，`Tests run: 6, Failures: 0, Errors: 0`，`BUILD SUCCESS`；未启动服务、未调用模型。
- 文档同步：[file-class-reference.md](file-class-reference.md) 3.19 新增「实例缓存」说明、依赖清单 `caffeine` 行改为已有使用方；无新接口与链路，[project-guide.md](project-guide.md) 未改。

### 新增（Added，2026-12-05，本地缓存 Caffeine 依赖）

- `pom.xml` 新增 `com.github.ben-manes.caffeine:caffeine`（无显式版本，由 `spring-boot-starter-parent` 统一管理，实际解析为 `3.2.4`，scope `compile`），用于 Java 进程内缓存。
- 本次只加依赖：未引入 `spring-boot-starter-cache`，因此没有 `@EnableCaching` / `@Cacheable` / `CacheManager` 注解驱动；使用方式为 `Caffeine.newBuilder().maximumSize(...).expireAfterWrite(...)` 直接构建 `Cache`。当前代码中尚无使用方，未新增配置项、Bean 或接口。
- 验证：`mvnw -B dependency:tree "-Dincludes=com.github.ben-manes.caffeine:caffeine"` 输出 `com.github.ben-manes.caffeine:caffeine:jar:3.2.4:compile`，`BUILD SUCCESS`；未改主代码，未启动服务。
- 文档同步：[file-class-reference.md](file-class-reference.md) 技术栈表与依赖清单各新增一行；无新功能链路，[project-guide.md](project-guide.md) 未改。

### 记录（Noted，2026-12-05，IDEA 运行测试报 NoSuchMethodError）

- IDEA 2025.1.4.1 运行测试时报 `NoSuchMethodError: MethodSelector.getMethodParameterTypes()`：IDEA 自带的 JUnit 运行器与 Spring Boot 4.1.2 管理的 JUnit 6 不兼容，问题不在项目代码，Maven 下运行不受影响。本次未改代码和依赖，已记入 [pitfalls.md](pitfalls.md) P-36，并写明处理办法：升级 IDEA 到 2025.2 及以上，或改用 Maven 运行测试。

### 变更（Changed，2026-12-05，对话记忆接入 AI 链路）

- `ai/AiCodeGeneratorService.java`：4 个方法统一为 `(@MemoryId String memoryId, @UserMessage String prompt)`，新增 `dev.langchain4j.service.MemoryId` / `UserMessage` 导入。`prompt` 必须显式标 `@UserMessage`，否则只在代理调用时抛 `IllegalConfigurationException`（见 [pitfalls.md](pitfalls.md) P-35）。
- `ai/AiCodeGeneratorServiceFactory.java`：`AiServices.builder(...)` 新增 `chatMemoryProvider(memoryId -> MessageWindowChatMemory.builder().id(memoryId).maxMessages(maxMessages).chatMemoryStore(store).build())`；存储改用 `ObjectProvider<RedisChatMemoryStore>` 获取，取不到时降级为 `InMemoryChatMemoryStore`，保证未配 Redis 的环境仍能启动。
- `core/AiCodeGeneratorFacade.java`：4 处调用把已有 `appId` 以 `String.valueOf(appId)` 作为记忆 id 传入，同一应用的多轮生成共享模型上下文；门面对外方法签名未变，因此 HTTP / SSE 接口入参、返回与路由均无变化。
- `application.yml`：`zh.chat-memory` 新增 `max-messages: 10`（单个记忆窗口保留消息条数）；`application-local.yml` 与数据库未动，无新增 Maven 依赖、无新增类与端点。
- 测试适配新签名：`AiCodeGeneratorServiceTest` 4 例传入记忆 id，`AiCodeGeneratorFacadeSaveTest` / `AiCodeGeneratorFacadeStreamTest` 改存根为 `(Mockito.anyString(), Mockito.eq(PROMPT))`。
- 同日「Redis 对话记忆存储」条目中「只注册未使用、`AiServices.builder` 仍未调用 `.chatMemoryStore(...)`」的结论到本次失效：存储 Bean 已接入 `ChatMemory`，按 `appId` 落 Redis。

### 验证（Verified，2026-12-05，对话记忆接入）

- JDK 21 执行 `mvnw -B test "-Dtest=AiCodeGeneratorFacadeSaveTest,AiCodeGeneratorFacadeStreamTest,RedisChatMemoryStoreConfigTest,RedisConfigTest,ZhAiCodeMptherApplicationTests"`：`Tests run: 26, Failures: 0, Errors: 0`，`BUILD SUCCESS`（门面 7 + 9、存储配置 5、通用客户端 4、上下文加载 1）；`contextLoads` 通过说明工厂在无 Redis 连接下也能构建代理 Bean。
- 真实链路：`mvnw -B test "-Dtest=AiCodeGeneratorServiceTest#generateHtmlCode"` 通过（18.12 s）；`redis-cli --scan --pattern "chat:memory:*"` 返回 `"chat:memory:1001"`，`ttl chat:memory:1001` 为 `3599`，与 `zh.chat-memory.ttl: 3600` 一致——确认读写真实发生。
- `llen chat:memory:1001` 返回 `WRONGTYPE`，证实 `store-type: STRING` 下整个消息列表被序列化为单个 String 值，只能用 `GET` / `STRLEN` 读取，`store-type: JSON` 需 RedisJSON。
- 本轮未执行 `mvnw spring-boot:run`，没有后台进程遗留，8123 未被占用。

### 新增（Added，2026-12-05）

#### Redis 对话记忆存储

- 新增 `config/RedisChatMemoryStoreConfig.java`：存在 `spring.data.redis.host` 时注册 LangChain4j `RedisChatMemoryStore` Bean（`langchain4j-community-redis`），按「key 前缀 + memoryId」保存序列化后的消息列表；未配置 host 时不创建 Bean，应用照常启动。
- 连接参数复用 `spring.data.redis.host` / `port` / `password`，记忆参数读 `zh.chat-memory.*`：`key-prefix` 默认 `chat:memory:`、`ttl` 默认 `3600` 秒（`0` 表示不过期）、`store-type` 默认 `STRING`（`JSON` 需 Redis 加载 RedisJSON 模块）。配置块写在 `application.yml`，`application-local.yml` 未改动。
- 密码非空白时才设置 `user = default` 与 `password`，无密码不传该两项；校验 host 非空白、port `1~65535`、前缀非空白、`ttl` 非负，不合规在 Bean 创建阶段抛 `IllegalArgumentException`（见 [pitfalls.md](pitfalls.md) P-34）。
- 本次只注册存储 Bean：`AiCodeGeneratorServiceFactory` 仍未调用 `.chatMemoryStore(...)`，`chat_history` 表、SSE 链路、代码落盘与依赖均未改动，没有新增 HTTP 接口。该存储在内部自建 Jedis 连接，不复用也不共享 `RedisConfig` 的 `JedisPooled` 连接池，`spring.data.redis.database` / `timeout` 对记忆存储无效。
- 新增 `config/RedisChatMemoryStoreConfigTest.java`，5 例：默认值不认证、有密码走 `default` 用户、空白密码跳过认证、无 host 不创建 Bean、四类非法参数拒绝；`mockConstruction` 捕获构造参数，不连接 Redis。
- 文档同步：类清单新增 3.15.2，技术栈行、目录结构、`zh.chat-memory.*` 配置项与 `langchain4j-community-redis` 依赖说明更新；[pitfalls.md](pitfalls.md) 新增 P-34；[project-guide.md](project-guide.md) 5.1.1 由「仅通用客户端」扩为「客户端 + 对话记忆存储」。2026-12-03 条目中「不接入 AI 对话记忆」的结论以本次为准：存储 Bean 已注册，`ChatMemory` 仍未接入。

### 验证（Verified，2026-12-05）

- JDK 21 执行 `mvnw -B test "-Dtest=RedisChatMemoryStoreConfigTest,RedisConfigTest"`：`Tests run: 9, Failures: 0, Errors: 0`（对话记忆存储 5 例、通用客户端 4 例），`BUILD SUCCESS`；Mock 存储与客户端构造，未连接 Redis、未启动服务、未调用模型，8123 未被占用。
- 测试仅注册 `RedisChatMemoryStoreConfig` 并加载 `application-local.yml` + `application.yml`，用 `MockEnvironment` 隔离本机环境变量，保证默认值用例可重复。
- `WRONGPASS`、库号固定为 `0`、`JSON` 需 RedisJSON 三项限制来自构造参数核对与编码阶段观察，未做真实 Redis 连接实测；后续把存储接入 `ChatMemory` 时需按实际 Redis 配置复测。

### 新增（Added，2026-12-03）

- `application-local.yml` 新增 `spring.data.redis.*` 通用 Redis 连接配置，默认 `localhost:6379`、数据库 `0`、无密码、连接与读写超时 `2000` 毫秒；支持 `REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD`、`REDIS_DATABASE`、`REDIS_TIMEOUT` 环境变量覆盖。
- 新增 `config/RedisConfig.java`，存在 host 配置时手动注册 `JedisPooled` Bean，校验连接参数，容器关闭时自动关闭连接池；不接入 AI 对话记忆或向量存储，不新增业务接口。
- 新增 `config/RedisConfigTest.java`，4 例配置测试通过，验证默认值、参数覆盖、客户端关闭、未配置时不创建 Bean 及非法参数校验；模拟客户端构造，不依赖 Redis、数据库或模型服务。
- `pom.xml` 引入 `dev.langchain4j:langchain4j-community-redis`，复用 `${langchain4j.version}`（`1.23.0-beta33`），提供 Redis 向量存储集成依赖；本次未增加 Redis 连接配置或业务代码。自 `1.0.0-beta1` 起，原 `langchain4j-redis` 已迁移并更名为该 community 模块。

### 修复（Fixed，2026-12-02）

- `application-local.yml` 的 `streaming-chat-model` 新增 `custom-parameters.thinking.type: disabled`，流式请求体携带 `"thinking": {"type": "disabled"}` 关闭 `deepseek-flash` 默认思考模式，修复 `chatToGenCode` 偶发 `BizException: AI 返回内容为空`（见 pitfalls P-33）。同步 `chat-model` 未改动。
- 验证：JDK 21 运行真实调用 `AiCodeGeneratorServiceTest#generateHtmlCodeStream` 通过，请求日志含 `thinking` 字段。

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
