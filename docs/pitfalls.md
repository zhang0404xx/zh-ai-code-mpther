# 踩坑记录

> 记录本项目（`zh-ai-code-mpther`）在搭建与开发过程中遇到的真实问题、根因与解决方式。
> **维护约定**：遇到新坑、或验证发现旧结论不再成立时，在本文件新增/修正章节，并同步更新 [changelog.md](changelog.md)。
>
> 最后更新：2026-12-11（P-46 代码块围栏容错与流内 `error` 事件；P-42 批量优化实测 4 轮完成，构建 / 成本闸门 / 完整性校验仍有缺口）
>
> 编号前缀 `【未解决】` 表示该条只定位了问题、尚未实施修复能力，落地后需去掉前缀并补「解决 / 验证」两段。

## 索引

| 编号   | 问题                                                   | 影响面   |
|------|------------------------------------------------------|-------|
| P-01 | Knife4j 4.x 与 Spring Boot 4 不兼容                      | 依赖选型  |
| P-02 | `knife4j.*` 配置在纯 UI 模式下不生效                           | 配置    |
| P-03 | `server.servlet.context-path` 使文档地址全部带前缀             | 访问路径  |
| P-04 | `mvnw` 不读安装版 Maven 的 `conf/settings.xml`，镜像失效        | 构建速度  |
| P-05 | 本地仓库来源 id 变更触发一次性重新校验                                | 构建日志  |
| P-06 | `mvnw` 默认用 JDK 11，编译 Java 21 项目失败                    | 构建环境  |
| P-07 | `spring-boot:run` 会先执行 `test-compile`，额外下载测试依赖       | 构建速度  |
| P-08 | IDEA 运行中直接改 `.idea/workspace.xml` 可能被覆盖              | 工具链   |
| P-09 | Spring Boot 4 的 starter 名称与内置 validation 变化          | 依赖/注解 |
| P-10 | `Result` 的 `isSuccess()` 被 Jackson 序列化成 `success` 字段 | 接口契约  |
| P-11 | PowerShell 控制台 GBK 编码导致中文响应"乱码"                      | 排查干扰  |
| P-12 | C 盘 `.m2/repository` 与 D 盘仓库分叉                       | 磁盘/配置 |
| P-13 | 控制器方法写成 `private` 也能跑通，但有隐患                          | 代码规范  |
| P-14 | 分页参数直接用 `pageSize` / `orderBy` 拼 SQL                 | 性能/安全 |
| P-15 | 对象参数加了 `@Parameter` 后不会被展开                           | 接口文档  |
| P-16 | 错误码改成 5 位后，所有错误都返回 HTTP 400                          | 接口契约  |
| P-17 | 带 body 的 DELETE 请求在部分客户端/网关不可用                       | 接口契约  |
| P-18 | 跨域配置的两个坑：`*` 与凭证互斥、404 响应无 CORS 头                    | 跨域    |
| P-19 | 生成器 `setLogicDeleteColumn` 按列名精确匹配（大小写敏感），写错时静默不生效   | 代码生成  |
| P-20 | Hutool 按路径读文件时以 classpath 为基准，传相对文件路径会失败             | 工具链   |
| P-21 | Spring Boot 4 下 Mapper Bean 不存在（starter 版本与 JDBC 依赖） | 依赖/启动 |
| P-22 | `QueryWrapper` 字符串列名写成下划线，报 `Unknown column 'user_account'` | 持久层   |
| P-23 | Hutool `JSONUtil` 序列化 record 得到 `{}`，日志切面返回值为空              | 日志    |
| P-24 | `@SystemMessage(value = "prompt/x.txt")` 把路径当提示词原文发送          | AI 提示词 |
| P-25 | 结构化输出要求 JSON，系统提示词却要求 Markdown 代码块                       | AI 输出解析 |
| P-26 | 雪花 ID 以数字返回被前端截断，查看可见、修改报「应用不存在」                     | 接口契约  |
| P-27 | 落盘目录改用 appId 后调用链未同步，重复保存将覆盖同名文件                  | 代码落盘  |
| P-28 | 再次生成时模型回复无代码块，已有网页文件被写成空文件                         | 代码落盘  |
| P-29 | SSE 接口参数 / 鉴权失败，JSON 错误体无法协商                         | 错误响应  |
| P-30 | 部署目录、静态映射与返回 URL 不一致会使部署副本无法访问                 | 部署访问  |
| P-31 | 只新增上传或 DTO 字段，未打通公开图片 URL 与应用封面更新                | 封面更新  |
| P-32 | 对话历史裸 CRUD、同秒游标漏查、流异常和应用删除关联遗漏                  | 对话历史  |
| P-33 | 流式模型默认思考模式耗尽 max-tokens，报「AI 返回内容为空」               | AI 输出   |
| P-34 | 对话记忆存储参数不能照搬 `spring.data.redis.*`，空密码 / 用户名 / 库号易错               | AI 对话记忆 |
| P-35 | AI Service 加了 `@MemoryId` 后其余参数必须显式注解，且只在调用时报错；STRING 记忆 key 不是 list | AI 对话记忆 |
| P-36 | IDEA 2025.1 运行测试报 `NoSuchMethodError: MethodSelector.getMethodParameterTypes()` | 工具链 / 测试 |
| P-37 | 从 MySQL 回灌的记忆在未配 Redis 时读不到：每个代理各 `new` 一个内存存储，且 id 类型须与 `@MemoryId` 一致 | AI 对话记忆 |
| P-38 | 预览静态资源不校验应用存在性，逻辑删除后 `tmp` 目录里的网站仍可访问 | 静态预览 |
| P-39 | AI 工具调用幻觉：编出不存在的工具名 / 参数不是合法 JSON，默认策略会中断整次生成 | AI 工具调用 |
| P-40 | 流式落盘放在 `doOnComplete` 里，异常只进日志，回复成功但磁盘无产物 | AI 输出 / 响应式 |
| P-41 | 【未解决】Vue 工程只能落盘，缺 npm 构建能力，部署入口被守卫拒绝 | 部署 / 待办 |
| P-42 | Vue 重复写入耗尽轮次：80 条记忆与批量优化后实测 4 轮完成 | AI 输出 / 已优化 |
| P-43 | 【未解决】工具模式 token 成本无闸门：整份源码进对话记忆每轮重发，记忆窗口只限条数 | 成本 / 待办 |
| P-44 | 【未解决】工具产物只校验「零文件」，识别不了正常结束时的部分写入 | AI 工具调用 / 待办 |
| P-45 | 创建时固定 multi_file 使 Vue 不可达，工具轮次过小与 vite 示例缺 import | 创建 / AI 提示词 |
| P-46 | 代码块围栏变体 / 截断使 html 解析为空，异常又撞上已锁定的 `text/event-stream` | AI 输出解析 / 错误响应 |

---

## P-46 代码块围栏变体 / 截断使 html 解析为空，异常又撞上已锁定的 `text/event-stream`

**现象**：一次 SSE 生成先在流内抛 `BizException: HTML 代码为空，跳过保存`（栈 `MultiFileCodeHandler.validateInput` → `CodeFileSaverTemplate.saveCode` → `AiCodeGeneratorFacade.saveGeneratedCode`），紧接着报 `HttpMessageNotWritableException: No converter for [class java.util.LinkedHashMap] with preset Content-Type 'text/event-stream'`、`Failure in @ExceptionHandler`，最后 `Ignoring exception, response committed already`。前端只看到连接被切断，拿不到任何原因。

**根因**分三层：
- **解析过窄**：原正则为 ```` ```html\s*\n([\s\S]*?)``` ````，要求围栏后直接换行。模型输出 ```` ``` html ````（多一个空格）、```` ```html title="index.html" ````（带属性）或 `\r\n` 时匹配不上；被 `max-tokens` 截断而没有结束围栏时也匹配不上，三种情况都得到 `htmlCode == null`，再被 `validateInput` 判为「空」。
- **门面假阳性**：`saveGeneratedCode` 用 `codeContent.contains("```")` 判断「本轮有代码」，上述文本含围栏但解析不出 html，于是进入保存链路并抛业务异常，而不是按纯对话跳过。
- **错误通道缺失**：流开始后响应已锁 `text/event-stream`，`GlobalExceptionHandler` 仍返回 `Result` 实体，Jackson 找不到转换器，异常处理本身再抛异常。

**解决**（本次落地 P3 + P2 + P1）：
- `CodeParser` 用 `closedBlock` / `unclosedBlock` 成对正则，容忍围栏后空格与附加属性、`\r\n`，并在结束围栏缺失时取剩余全文；新增 `describeCodeBlocks` 输出 `长度=N，html=完整/未闭合(疑似截断)/缺失`，两个 handler 在 html 缺失时 `warn` 打印，用于区分「增量只回局部片段」与「输出被截断」。
- 两个 handler 的 `validateInput` 文案改为可操作提示「本轮回复中没有完整的 html 代码块，已有文件未被覆盖；请重试或要求返回完整的 html + css + js 代码块」。
- `AppController#chatToGenCode` 在 `concatWith(done)` 后接 `onErrorResume`，异常转 `event:error` + `data:{"message":"原因"}`（`BizException` 透出原因，其他异常统一「生成中断，请稍后重试」），`done` 与 `error` 互斥。
- `GlobalExceptionHandler#handleException(Exception, HttpServletResponse)` 在 `response.isCommitted()` 或 Content-Type 为 `text/event-stream` 时返回 `null`（未提交时置 500），不再写 JSON；`null` 返回安全性已用 `javap` 核对 Spring 7 `HttpEntityMethodProcessor#handleReturnValue`。

**验证**：`mvnw -B -o test -Dtest=CodeParserTest,AppControllerStreamErrorTest,GlobalExceptionHandlerTest,AiCodeGeneratorFacadeStreamTest,AiCodeGeneratorFacadeSaveTest` → 33 例通过，覆盖空格围栏 / 附加属性 / CRLF / 未闭合兜底、诊断串区分截断与缺失、BizException 只发一个 `error` 且不发 `done`、非业务异常不透细节、committed 与未提交 SSE 均不返回 JSON。未启动服务、未真实调用模型、前端 `EventSource` 展示未实测。

**适用边界**：`unclosedBlock` 会一直匹配到文本末尾，若模型在同一轮里先输出未闭合 html 再输出 css / js，这些片段会一并进入 `htmlCode`（截断场景的可接受退化）；门面 `codeContent.contains("```")` 假阳性门槛与「有 html 时把缺失的 css / js 写成空文件」本次未改，仍是残留风险；`event:error` 只是新增流内事件名，旧前端若只监听 `done` 需同步适配。

---

## P-45 创建类型固定使 Vue 不可达，轮次与配置示例也需同步

**现象 / 根因**：`AppAddRequest` 原来只有 `initPrompt`，`createApp` 固定保存 `multi_file`，所以通过创建接口无法进入 Vue 分支。提示词逐文件写入而原工具轮次只有 5；`vite.config.js` 示例使用 `fileURLToPath` / `URL` 却缺少对应 import。

**解决**：请求增加选填 `codeGenType`，枚举校验后保存；不传 / 空白默认 `multi_file`，非法类型返回 `40000`。轮次改为 30，提示词补 `import { fileURLToPath, URL } from 'node:url'`。不改既有应用类型，不新增构建 / 部署能力。

**验证**：新增创建入口 3 例，与工厂及既有历史测试合计 22 例全部通过；首次真实创建 Vue 应用成功、非法类型被拒绝，15 文件落盘但 30 轮超限。后续 80 条记忆与批量优化后，一次真实生成 4 轮完成 15 文件并发送 `done`，47 例相关回归通过（P-42）；构建与页面运行仍未验证。

**边界**：轮次与文件数不是同一指标，重写 / 重试也消耗轮次；已有 `multi_file` 应用不会因本次改动自动变成 Vue。

---

## P-41 【未解决】Vue 工程只能落盘，缺 npm 构建能力，部署入口被守卫拒绝

**状态**：⚠️ **未解决** —— 本次只加了拒绝守卫，没有实现构建能力。

**现状**：`OutputMode.TOOL`（`VUE_PROJECT`）的产物是 `.vue` / `package.json` / `vite.config.js` 等**源码**，必须 `npm install && npm run build` 才得到可访问的静态目录。`AppServiceImpl#deployApp` 第 7 步对 TOOL 模式直接返回 `10003`「该生成类型的产物需要构建后才能访问，暂未支持直接部署」；即便用户手动访问预览入口 `/api/static/vue_project_{appId}/`，浏览器也无法解析 `.vue`，`index.html` 引 `/src/main.js` 只会是白页——这正是本次加守卫的原因：静默复制出一堆打不开的站点比拒绝更难排查。

**还缺什么**：Node/npm 执行器、构建产物目录约定、构建超时与失败原因回传、`package.json` 依赖白名单、构建目录清理与并发锁。

**候选方案**：新增 `core/builder/CodeBuilderExecutor`，用 `ProcessBuilder` 在应用目录执行 `npm install --no-audit --no-fund` + `npm run build`（超时取 `zh.build.timeout-seconds`），把 `dist/` 复制到 `AppConstant.CODE_DEPLOY_ROOT_DIR` 后走既有部署链路与返回结构；构建日志按 `appId` 记入 `chat_history`（新消息类型）便于复盘；同 `appId` 串行（本地锁），构建失败返回可诊断信息而不是 500。

**安全前提**：在服务器上跑模型生成的 `package.json`，等于执行任意 npm `postinstall` 脚本，属 RCE 面。未做依赖白名单与沙箱（容器 / 独立用户 / 断网）之前，不要在共享环境开启构建入口。

**重新评估条件**：若改为前端构建（后端只交付源码 zip / 仓库）或接入云构建服务，本条作废；Node 版本策略（本机 `24.11.1`）与锁文件缺失导致 `npm install` 结果不可复现，实施时需一并固定。

---

## P-42 Vue 重复写入耗尽轮次：80 条记忆与批量优化

**历史现象**：2026-12-11 首次真实生成应用 `488952515824455680`，约 108 秒落盘 15 文件，却报 `exceeded 30 tool calling round trips (maxToolCallingRoundTrips)`，SSE 无 `done`、curl 返回 18。流开始后全局 JSON `Result` 又报 `HttpMessageNotWritableException`，属于次生错误，流内错误处理尚未修复；历史证据保留于 `tmp/verify-8124.log`、`tmp/verify-sse.txt`。

**根因与计数**：日志存在同名文件重复覆盖，唯一文件数不等于工具轮数；20 条窗口容易淘汰原始需求与早期进度，是重要诱因，但没有完整还原历史 30 轮的精确分布。模型响应含工具请求才计一轮，同一响应多个请求仍一轮；请求 / 结果不分别计轮，后续 HTTP 历史中的 `tool_calls` 不再次计数。第 31 个含工具请求的响应执行前触发上限，无工具的最终回复仍可结束。

**解决**：显式配置与工厂默认记忆窗口统一提高到 80；新增 `writeCodeFiles` 每批 3～5 文件，逐项复用安全写入、部分失败不回滚成功项、本批规范化重复路径拒绝再次覆盖，不足 3 个用单文件工具。Vue 提示词先定最小完整清单、按依赖分批、只重试失败项；所有必需文件成功即一句完成提示并停止，禁止复核 / 美化重写，连续两次失败无法纠正就报告未完成。工具上限保持 30。

**验证**：仅一次新真实模型请求，应用 `488958776024584192`，个人技术博客，耗时 61.856 秒；实际执行回调记录 4 次 `writeCodeFiles`，分别成功 4 / 4 / 3 / 4 文件，计 4 轮，共 15 文件全部成功，无重复覆盖或失败重试，SSE 正常发 `event:done`。47 例相关离线回归全部通过（批量工具 13、工厂 4、门面流式 12、应用历史 18）。证据保留于 `tmp/verify-batch-18124.log`、`tmp/verify-batch-sse.txt` 与 `tmp/code_output/vue_project_488958776024584192/`。

**收尾 / 边界**：验证服务及 Maven / cmd 父进程已关闭，18124 已释放，未停止用户原有实例。该样本证明源码生成在更少轮次正常完成，不保证所有需求都能 4 轮完成；未执行 npm 安装、构建、页面运行或统计 token / 花费。清单是提示词约束，不是后端持久化完整性校验（P-44）；80 条窗口可能增加输入成本（P-43），构建 / 部署仍未实现（P-41）。

---

## P-43 【未解决】工具模式的 token 成本没有闸门

**状态**：⚠️ **未解决** —— 批量写入与结束提示已减少实测轮次，但未实施 token / 字节裁剪或用户 / 账户预算闸门。

**先澄清一个误解**：`maxToolCallingRoundTrips(30)` 限的是**一次代理调用内的工具往返次数**，`max-tokens: 16384` 限的是**单次 HTTP 请求的输出长度**，两者都不构成会话预算，更不是账户预算。项目**没有任何按用户 / 应用的额度统计或限流**，所以一次多轮 Vue 生成的花费是「轮次 ×（整窗输入 + 输出）」量级——**有界**，但上限远高于 HTML 模式，且代码层无人对总额负责。

**四个已核对的放大路径**：
- **工具调用把整份源码写进对话记忆**：每次 `writeCodeFile` / `writeCodeFiles` 留下一条 `AiMessage(toolExecutionRequests)`（`arguments` 里含整文件内容）加一条 `ToolExecutionResultMessage`，之后每一轮整窗重发。这是工具模式相对解析模式的**净增开销**，也是 Vue 场景最贵的一项。
- **记忆窗口只限条数、不限字节**：`javap` 核对 `langchain4j:1.23.0` 的 `MessageWindowChatMemory$Builder` 只有 `id` / `maxMessages` / `chatMemoryStore`，**没有 `evictionPolicy`**，无法「优先驱逐工具消息」或按 token 裁剪；当前 `zh.chat-memory.max-messages: 80`，保留更多需求与工具进度，但整份源码仍留在工具参数里，单轮输入可能明显增加。
- **`toolArgumentsErrorHandler(sendExceptionMessageToLlm())` 本身就是「再加一轮」**：每次参数非法都额外付一次全额输入，属有意为之的降级，但没配成本上限。
- **推理模型按输出计费思维链**（P-33），Vue 需求又天然比 HTML 长。

**已实施的权衡**：窗口从 20 调到 80 以减少进度遗忘，配合批量 / 清单 / 结束规则，最新样本从耗尽 30 轮变为 4 轮完成（P-42）。这不是成本闸门；未取得总 usage 对照，不能据轮数减少就宣称费用同比下降。直接把窗口调到 4 可能再次遗忘需求与进度，不再作为无条件建议。

**候选方案**（均未实施）：① 在保留需求与写入清单的前提下自定义 `ChatMemoryStore`，把已写源码参数压成摘要；后续修改需有读取原文件能力，不能盲目丢弃内容；② 按 `userId` 记当日 token / 次数配额并在 `chatToGenCode` 前拒绝；③ 以真实 usage 对照评估 `reasoning-effort` / `max-tokens`；④ 有稳定进度摘要后，再评估工具模式的独立小窗口。

**重新评估条件**：升级 LangChain4j 后重查 `MessageWindowChatMemory$Builder` 是否补上 `evictionPolicy`（有则 ② 可退化为配置项）；若接入带 prompt caching 的网关，输入侧成本结论需重算；上述预算与模型参数方案仍需真实调用的 `usage` 数据支撑；P-42 最新样本已正常结束，但尚未统计总 usage。

---

## P-44 【未解决】工具产物只校验「零文件」，识别不了部分写入

**状态**：⚠️ **未解决** —— P-39 遗留边界的具体化，当前实现是有意的下界。

**现状**：`AiCodeGeneratorFacade#verifyToolOutput` 经 `countWrittenFiles`（`Files.walk` 数常规文件）只在**结果为 0** 时抛「AI 未通过工具写入任何文件」。模型正常结束时，声称写 10 个只落 3 个、只写 `package.json` 没写 `src/` 仍可能通过并发送 SSE `done`。**2026-12-11 实测修正**：触到 30 轮上限时框架抛异常，SSE 中断且无 `done`（P-42），不是此前描述的「轮次截断也静默成功」。

**为什么没在 `afterToolExecution` 里做**：该回调只有日志、无结构化计数；且工厂缓存的代理**跨请求复用同一实例**，用实例字段计数会在并发时串到别的 `appId`，用 `ThreadLocal` 又拿不到工具执行线程。要精确核对必须按 `memoryId`（即 `String.valueOf(appId)`）分组。

**本轮边界**：批量工具已返回逐项结果，提示词要求内部维护成功 / 失败 / 剩余清单；没有新增后端持久化清单或必需入口校验，P-42 一次 15 文件成功不等于本条已修复。

**候选方案**：`CodeFileWriteTool` 维护 `ConcurrentHashMap<String, List<String>>`（key = memoryId，值为成功写入的相对路径）或把写入清单作为自定义元数据写回 `ChatMemory`；门面在流结束时按 memoryId 取清单，与提示词要求「先列出文件清单再逐个写入」的清单做差集，缺失即报「已写 N 个，缺 M 个」并附文件名。需注意清理时机（流结束 `remove`，异常路径也要清）与多实例部署下内存态失效——届时清单要落 Redis（复用 `chat:memory:` 前缀）。

**重新评估条件**：若 Vue 改由前端构建（P-41 换方案），本校验退化为「有没有产物」即可接受；`maxToolCallingRoundTrips` 提高后，截断型残缺概率上升，优先实现清单比对。

---

## P-40 流式落盘异常被 `doOnComplete` 吞掉：回复完整 + HTTP 200 + 磁盘无产物

**现象**：`AiCodeGeneratorFacade#processCodeStream` 旧实现在 `doOnComplete` 里解析并保存，整段 `try/catch` 只记 `error` 日志。表现是「模型回复完整送达、SSE 正常发 `done`、HTTP 200，但 `tmp/code_output` 里什么都没有」，`chat_history` 也记为 `ai` 成功，用户打开预览才看到空页。接入工具模式（`writeCodeFile`）后更隐蔽：Vue 没有解析器兜底，模型一个文件都没写时既无异常也无产物。

**根因**：Reactor 的 `doOnComplete` 是纯副作用回调，在其中 `throw` 或在 `catch` 里丢弃异常都不会改变已经发出的 `onComplete` 信号。要把「完成后的动作失败」传递下去，动作本身必须位于流的下游。

**解决**：`codeStream.doOnNext(拼接).concatWith(Mono.<String>fromRunnable(() -> saveGeneratedCode(...)))`——`Mono.fromRunnable` 在源流正常结束后才执行，抛出的异常按契约转为下游 `onError`，`AppServiceImpl` 因此能捕获并记 `ai_error`。

**但「本轮无产物」不能一律判失败**（第一次改造把 `htmlStream_blankContent_keepsExistingFile`、`multiFileStream_noHtmlBlock_keepsExistingFiles` 两例改红）：多轮对话里模型经常只回「好的，请问具体要改哪里？」，这一轮本来就没代码要落盘。改为两级判定——`PARSER` 模式回复不含代码块围栏即按对话处理、跳过落盘不报错；`TOOL` 模式只在应用目录 `Files.walk` 统计到 0 个常规文件时抛 `BUSINESS_ERROR`，已有产物的追问轮照常通过。

**验证**：`AiCodeGeneratorFacadeStreamTest` 新增 Vue 零写入用例（断 `BizException` 含「未通过工具写入」且未建目录）、Vue 已有产物用例（透传 + 跳过解析器）；修后 `mvnw -o test` 七个相关测试类 `Tests run: 64, Failures: 0, Errors: 0`，`BUILD SUCCESS`。未启动服务、未真实调用模型。

**重新评估条件**：`verifyToolOutput` 只能识别「一个文件都没落盘」，识别不了「声称写了 10 个只落了 3 个」；要精确核对需让 `CodeFileWriteTool` 按 memoryId 记录本次成功写入清单（`afterToolExecution` 有日志但无结构化计数），流结束时比对。SSE 已开始推送后错误无法再改成 JSON 响应（P-29），前端需处理流内错误。

---

## P-39 AI 工具调用幻觉：编造工具名 / 非法参数会中断整次生成

**发现**：给 `AiCodeGeneratorServiceFactory` 挂上 `CodeFileWriteTool` 后核对 `langchain4j:1.23.0` 的 `AiServices` 构建选项发现（属潜在风险，尚未用真实模型复现）：一旦向模型暴露 `@Tool`，模型就可能幻觉——调不存在的工具名（`writeFile` / `saveCode`）、给出不是合法 JSON 的 `arguments`、或一轮接一轮地调工具不收尾。而框架内置的 `HallucinatedToolNameStrategy` 枚举只有 `THROW_EXCEPTION` 一个值（`javap` 核对），即幻觉工具名默认会抛异常打断整次代码生成；参数解析失败同理容易直接失败而不是让模型重试。提示词未声明该工具（仍要求 Markdown 代码块 + JSON 结构化输出），模型在两套指令间抹路径，幻觉概率更高。

**根因**：function calling 的工具列表由客户端注册，但工具名与参数是模型生成的文本，二者不对齐是常态；框架的默认处理偏向“快速失败”，而本项目的生成链路希望“降级继续”——即使写盘失败也要把代码以文本形式返回给用户（P-28 的解析 / 保存链路仍可兜底落盘）。

**解决**：`createAiCodeGeneratorService()` 里显式配四项：`hallucinatedToolNameStrategy(request -> ToolExecutionResultMessage.from(request, HALLUCINATED_TOOL_HINT))`（当前回传“只有 writeCodeFiles / writeCodeFile 可用，优先批量、全部成功即停止、无法完成明确报告失败”）、`toolArgumentsErrorHandler(ToolArgumentsErrorHandler.sendExceptionMessageToLlm())`、`maxToolCallingRoundTrips(30)`、`beforeToolExecution` / `afterToolExecution` 日志留痕（工具名、结果、`hasFailed`、耗时）。工具本体继续返回「写入失败：…」文本而非抛异常。

**遗留边界**：最隐蔽的一类幻觉无法靠框架拦截——模型根本没调工具却在回复里声称“已写入 `tmp/code_output/...`”；没有工具调用就不会触发上述任何策略与回调，`CodeFileSaverExecutor` 也拿不到内容。已部分堵住：Vue 提示词显式声明 `writeCodeFiles` / `writeCodeFile` 与路径前缀 `{{appDir}}`，要求清单化与成功即停止，门面 `verifyToolOutput` 在流结束时校验产物目录。仍识别不了「声称写了 10 个只落了 3 个」，需按 memoryId 记录写入清单才能精确比对。

**验证**：`mvnw -q -o compile` 通过；`mvnw -o test -Dtest=AiCodeGeneratorServiceFactoryTest,CodeFileWriteToolTest` → `Tests run: 8, Failures: 0, Errors: 0`，`BUILD SUCCESS`（能构建代理即说明新增选项通过 `AiServices.build()` 校验）。幻觉分支本身未做真实模型实测，API 可用性、枚举取值与方法签名均来自 `javap` 字节码核对。

**重新评估条件**：升级 LangChain4j 后需重新核对 `HallucinatedToolNameStrategy` 是否仍只有 `THROW_EXCEPTION`、`toolExecutionErrorHandler` 默认策略与 `maxToolCallingRoundTrips` 的默认值；提示词已在 Vue 模式正式启用该工具（html / multi-file 仍走代码块解析，两套指令并存），若把前两者也迁到工具模式，`CodeParserExecutor` / `CodeFileSaverExecutor` 那段兜底落盘逻辑需同步重评；轮次上限已于 2026-12-11 从 5 提高至 30，首次实测超限、后续批量优化样本 4 轮完成（P-42），继续调整需同步关注重复调用、超时与额度消耗——`maxToolCallingRoundTrips` 只限轮次、不限每轮输出长度，两者不是同一个预算。

---

## P-38 预览静态资源不校验应用存在性，逻辑删除后 `tmp` 目录里的网站仍可访问

**发现**：日志中同一时刻出现 `业务异常: code=10001, message=应用不存在`（线程 `nio-8123-exec-9`）与 `GET /api/static/multi_file_48683035374`（线程 `io-8123-exec-10`）。核对代码发现两者是两个独立请求，但暴露了同一个缺口：`StaticResourceController` 只按目录名读 `tmp/code_output/{deployKey}/`，全程不查库；而 `deleteApp` 只做逻辑删除、不清理磁盘目录（P-32），因此目录名一旦泄露（历史记录、爬虫、猜 id），已删除应用的网页依旧能打开。

**根因**：落盘目录名 `{codeGenType}_{appId}` 与 `app.id` 是两个独立体系，预览接口只信任前者；数据库的逻辑删除对文件系统没有任何作用。

**解决**：`serveStaticResource` 进入文件读取前先调私有 `isAppAvailable(deployKey)`：取最后一个 `_` 之后的数字串作为 `appId`（解析失败、为空、非数字、溢出 `Long`、非正数直接 404 且不查库），再 `appService.getById(appId)` —— MyBatis-Flex 会为 `@Column(isLogicDelete = true)` 自动追加 `isDelete = 0`，所以逻辑删除的应用查不到；查不到即返回 404 并记一条 `info`。部署副本入口 `/api/static/deploy/{deployKey}/**` 本次**未加**同等校验（`deployKey` 是六位随机值，与 `appId` 不同源，需按 `app.deployKey` 反查）。

**代价**：一次页面加载（`index.html` + `style.css` + `script.js`）会变成 3 次主键查询，未加缓存；主键查询代价低，但预览访问量上升后需要重新评估。

**验证**：新增 `controller/StaticResourceControllerTest` 5 例（Mock `AppService` + `MockHttpServletRequest`，不依赖 `tmp` 真实文件）：应用不存在 → 404、应用存在 → 越过闸门进入原有 301 分支、尾部非数字 / 无分隔符 / 为空 / 溢出 → 404 且 `verifyNoInteractions` 证明不查库。`Tests run: 5, Failures: 0, Errors: 0`；未启动服务、未连真实 MySQL、未做浏览器端到端验证。

**重新评估条件**：若后续改为物理删除或删除时同步清理 `tmp/code_output/{codeGenType}_{appId}`，本闸门可退化为兼容旧数据的兼容层；预览 QPS 上升后应加短 TTL 本地缓存（可复用 Caffeine）或改用签名 URL；目录命名规则变更（如引入 `vue_project` 子目录、改 bizType 前缀）时，`lastIndexOf('_')` 的 appId 解析需跟着改；注入用 `@Autowired` 而非项目统一的 `@Resource`，因为本类已导入 `org.springframework.core.io.Resource`，两者同名冲突。

---

## P-37 回灌记忆与代理必须共用同一个 `ChatMemoryStore`，且 id 类型一致

**发现**：在 `AiCodeGeneratorServiceFactory#buildAiCodeGeneratorService` 接入 `loadChatHistoryToMemory` 时核对代码发现（属于潜在问题，还没有实际出现）：`createAiCodeGeneratorService()` 每次构建代理都执行一遍 `getIfAvailable()`，取不到时就 `new InMemoryChatMemoryStore()`。没配 Redis 时，回灌写入的是 A 存储，代理调用时 `chatMemoryProvider` 读的是 B 存储，回灌的历史模型看不到。另外，回灌窗口的 id 如果用 `Long appId`，而门面传给 `@MemoryId` 的是 `String.valueOf(appId)`，内存存储（按 `Object` 做 key）会把它们当成两个不同的 key。

**根因**：`MessageWindowChatMemory` 本身不保存消息，读写都按 id 去 `ChatMemoryStore` 查（P-35 附近已核对），所以要想让回灌生效，两边必须是同一个存储实例、同一个 id 值（类型也要相同）。Redis 存储是单例 Bean，key 按字符串拼接，所以这两个问题被掩盖了，只有降级为内存存储时才会暴露。

**解决**：存储改为在 `@PostConstruct initChatMemoryStore()` 中解析一次，存成字段 `chatMemoryStore`，所有代理和回灌都用它；回灌窗口统一用 `.id(String.valueOf(appId))`。

**验证**：新增 `AiCodeGeneratorServiceFactoryTest` 3 例（未配 Redis、走内存存储），用 `ArgumentCaptor` 断言回灌窗口 id 为 `"1001"`，同一 appId 第二次获取命中缓存、不再回灌；与门面 Save 7 例、Stream 9 例、`contextLoads` 合计 20 例全部通过。没有做「回灌后真实调用模型、确认上下文生效」的端到端实测。

**重新评估条件**：如果记忆 id 改为 `Long` 或复合对象，门面、工厂、回灌三处要一起改；如果改成多实例部署，内存降级存储只在单个进程内有效，必须配 Redis。

---

## P-36 IDEA 2025.1 的 JUnit 运行器与 JUnit 6 不兼容

**现象**：在 IDEA 2025.1.4.1 里点测试方法旁的运行按钮，测试还没开始执行就报错退出：

```
Exception in thread "main" java.lang.NoSuchMethodError: 'java.lang.String
  org.junit.platform.engine.discovery.MethodSelector.getMethodParameterTypes()'
    at com.intellij.junit5.JUnit5TestRunnerUtil.loadMethodByReflection(JUnit5TestRunnerUtil.java:127)
    at com.intellij.junit5.JUnit5TestRunnerUtil.buildRequest(JUnit5TestRunnerUtil.java:102)
```

同一批用例用 `mvnw test` 运行全部通过。

**根因**：`spring-boot-starter-parent` 4.1.2 管理的是 JUnit 6（Jupiter / Platform 6.x）。JUnit Platform 1.10 起已把 `MethodSelector#getMethodParameterTypes()` 标为过时（替代方法为 `getParameterTypeNames()`），6.0 正式删除。IDEA 2025.1 自带的 `junit5-rt`（`com.intellij.junit5.*`）在构建发现请求时仍反射调用旧方法，因此是 IDE 运行器与项目 classpath 之间的二进制不兼容，与业务代码无关。异常栈全部位于 `com.intellij.*`，没有项目类。

**解决**（按推荐顺序）：
1. 升级 IDEA 到支持 JUnit 6 的版本（2025.2 及以上，建议直接用最新版），这是根治办法。
2. 暂不升级时用 Maven 运行：Maven 工具窗口或命令行执行 `$env:JAVA_HOME='D:\Java\jdk21'; .\mvnw.cmd -B test "-Dtest=类名#方法名"`；也可以新建 Maven 运行配置（Command line 填 `test -Dtest=类名#方法名`），便于重复点击运行。
3. 不要在 `pom.xml` 中把 JUnit 降到 5.x 来迁就 IDE：Spring Boot 4 的测试依赖按 JUnit 6 管理，强行覆盖版本容易引入新的不兼容。

**验证**：根因依据异常栈（只有 IDEA 运行器帧）和此前 Maven 下 26 例全绿的结果判断；未反编译 IDEA 的 `junit5-rt`，也未在升级后的 IDEA 中复测。

**附加现象（偶发）**：Maven 下也可能偶发同类报错，例如 `NoSuchMethodError: ExtensionContext$Store.computeIfAbsent(Object, Function, Class)`（栈在 `SpringExtension#getTestContextManager`），单跑 / 重跑同一用例即恢复，同一命令其余用例正常。嫌疑是 IDEA 后台编译与 Maven 同时写 `target/classes` 导致瞬时不一致，未定论。处理：先重跑一次，再现后才查 classpath（`dependency:build-classpath` 确认只有一套 `junit-jupiter-api:6.0.3`）。

**重新评估条件**：升级 IDEA 后先在 IDE 中运行一个离线测试（如 `RedisConfigTest`）确认问题消失；若 Spring Boot 或 JUnit 再次升级大版本，需重新核对 IDE 运行器兼容性。

---

## P-35 AI Service 方法一旦引入 `@MemoryId`，其余参数必须显式注解

**现象**：给 `AiCodeGeneratorService` 的 4 个方法首参加上 `@MemoryId String memoryId` 后，`mvnw test-compile` 通过、`contextLoads` 通过、应用能正常启动，直到第一次真实调用才报错：

```
dev.langchain4j.service.IllegalConfigurationException:
The parameter 'prompt' in the method 'generateHtmlCode' of the class
com.zh.zhaicodempther.ai.AiCodeGeneratorService must be annotated with either
dev.langchain4j.service.UserMessage, V, MemoryId, or UserName
```

**原因**：LangChain4j 1.x 的参数语义校验（`AiServiceValidation#validateParameters`）在动态代理的 `invoke` 里执行，不在 Bean 创建时。单参数方法可被隐式当作 user 消息；一旦方法里出现其任何一个需注解的参数（如 `@MemoryId`），剩余参数不再享受隐式推断，每个都必须能判定语义。

**连带约束**：方法上只要有 `@MemoryId`，`AiServices.builder` 就必须配 `chatMemoryProvider`；配成单个 `chatMemory` 会抛 `IllegalConfigurationException: In order to use @MemoryId, please configure the ChatMemoryProvider on the '...'`（已用 `javap -c` 在 `AiServiceValidation` 常量池核对到该文案）。因此按 appId 缓存的代理也必须用 `chatMemoryProvider(memoryId -> ...)`，记忆分区靠 `memoryId`，不能靠「一个代理一个窗口」。

**附带现象**：`store-type: STRING` 下 `redis-cli llen chat:memory:1001` 返回 `WRONGTYPE Operation against a key holding the wrong kind of value`——整个消息列表被序列化为单个 String 值，不是 Redis list；`--scan` 能看到 key、`ttl` 正常返回。

**解决**：4 个方法统一为 `(@MemoryId String memoryId, @UserMessage String prompt)`；memoryId 由门面传 `String.valueOf(appId)`。读取记忆内容用 `GET` / `STRLEN`（`JSON` 模式用 RedisJSON 命令），不要用 `LRANGE`。工厂用 `ObjectProvider<RedisChatMemoryStore>.getIfAvailable()` + `new InMemoryChatMemoryStore()` 降级，注意 `getIfAvailable(Supplier)` 的泛型是 `Supplier<RedisChatMemoryStore>`，不能直接传 `InMemoryChatMemoryStore::new`。

**验证**：修后 `mvnw -B test "-Dtest=AiCodeGeneratorServiceTest#generateHtmlCode"` 通过（18.12 s），`redis-cli --scan --pattern "chat:memory:*"` 返回 `"chat:memory:1001"`，`ttl` 为 3599；`llen` 的 `WRONGTYPE` 为实测结果。26 例离线用例全绿。

**重新评估条件**：升级 LangChain4j 后需重新核对参数校验规则（不同版本对隐式 user 消息的容忍度不同）；若记忆粒度从 `appId` 改为会话 / chatId，门面与 `chat_history` 的职责边界需重新定义。

---

## P-34 Redis 对话记忆存储的参数不能照搬 `spring.data.redis.*`

**现象**：接入 `RedisChatMemoryStore` 时三处会启动失败或静默失效：把 `spring.data.redis.password` 的空串直接传给存储构造器，Bean 创建阶段抛 `IllegalArgumentException: password cannot be blank`；沿用其他环境的用户名（如 MySQL 习惯的 `root`）做 AUTH 时 Redis 返回 `WRONGPASS`；配了 `spring.data.redis.database` / `timeout` 却发现记忆仍写在 0 号库、超时也不生效。

**根因**：
- `RedisChatMemoryStore` 的构造参数只有 `host`、`port`、`user`、`password`、`prefix`、`ttl`、`storeType`、`ssl` 八项（`Builder` 同名方法，无 database / timeout），内部自建 `UnifiedJedis` 连接，**不读 Spring Data Redis 配置，也不复用 `RedisConfig` 的 `JedisPooled`**。
- 构造器对 `host`、`user`、`password` 调用 `ValidationUtils.ensureNotBlank`，非 `null` 的空白值直接抛异常；因此「无密码」的正确表达是**不传**这两个参数，而不是传空串。
- Redis 单用户模式下的账号名为 `default`，ACL 中不存在的用户名会认证失败；`store-type: JSON` 使用 RedisJSON 命令，未加载模块的 Redis 报未知命令。

**解决**：`RedisChatMemoryStoreConfig` 仅在 `spring.data.redis.password` 非空白时设置 `user = "default"` + `password`，否则跳过认证；只复用 host / port / password 三项，`database` / `timeout` 不参与该 Bean；`store-type` 默认 `STRING`（普通 String + TTL，无需模块）；记忆参数独立配在 `zh.chat-memory.*`，与通用客户端配置分离。

**验证**：`RedisChatMemoryStoreConfigTest` 5 例通过（与 `RedisConfigTest` 4 例合计 9 例，`BUILD SUCCESS`），用 Mockito `mockConstruction` 捕获构造参数顺序，覆盖空密码 / 空白密码不传 user、password，非空密码走 `default`，无 host 不建 Bean，以及 host / port / prefix / ttl 四项非法值；构造参数列表与 `ensureNotBlank` 已用 `javap` 核对 `langchain4j-community-redis:1.23.0-beta33` 字节码。`WRONGPASS` 现场与 RedisJSON 限制**未做真实 Redis 连接实测**。

**重新评估条件**：升级 `langchain4j-community-redis` 后需重新核对 `Builder` 参数（后续版本可能补 database / timeout）；需要非 0 号库、连接复用或自定义超时时，应改为自行实现 `ChatMemoryStore` 并复用 `JedisPooled`；Redis 启用 ACL 多用户或 TLS 时同步调整 `user` / `ssl`；`ttl` 过短会让长对话上下文丢失，与 `chat_history` 表的展示 / 监管职责不同，真正把存储接入 `ChatMemory` 前需确定模型上下文以谁为准。

---

## P-33 流式模型默认思考模式耗尽 max-tokens，报「AI 返回内容为空」

**现象**：调用对话生成接口，`AppServiceImpl#chatToGenCode` 的 `doOnComplete` 抛 `BizException: AI 返回内容为空`，历史记为 `ai_error`；模型调用本身未报错，流正常完成但没有任何片段。

**根因**：`deepseek-flash` 默认开启思考模式（effort=high），思维链通过 `reasoning_content` 返回，与 `content` 共用 `max-tokens: 8192` 额度。LangChain4j 的 `Flux<String>` 只透传 `content`；复杂提示词下思考阶段耗尽额度（`finish_reason: length`）时，`content` 一个字都没有，流空完成。

**解决**：`streaming-chat-model` 配置 `custom-parameters.thinking.type: disabled`，请求体追加 `"thinking": {"type": "disabled"}`（DeepSeek OpenAI 格式的思考开关，官方文档 Thinking Mode）。同步 `chat-model` 走结构化 JSON，未改动。

**验证**：真实调用 `AiCodeGeneratorServiceTest#generateHtmlCodeStream` 通过，请求日志含 `thinking` 字段。原报错现场的响应日志未复核，根因由官方文档与代码链路推定。

**重新评估条件**：若需要保留思考，改为提高 `max-tokens` 或设 `reasoning-effort: low`，并接受首个片段延迟变长；更换模型或 DeepSeek 调整默认思考行为时需重新核对。排查时看 `log-responses` 中是否只有 `reasoning_content` 且 `finish_reason` 为 `length`。

---

## P-32 对话历史需要同时闭合鉴权、游标和失败记录

**发现**：ChatHistory 原有六个裸 CRUD 路由没有鉴权；生成服务未保存消息，用户 / 管理员删除应用直接 `removeById`，不会清理历史。历史创建时间为秒级 `datetime`，仅按 `createTime < 游标时间` 过滤会遗漏同一秒内尚未加载的消息。

**根因**：生成器骨架不包含应用级权限或跨模块关联操作；流式错误和取消不会触发完成回调，若只有完成时写入记录则无法追踪失败。应用可能在生成过程中被删除，完成时补写历史又会产生孤立记录。旧 `TEXT` 列最多 64KB，较长 AI 代码回复可能保存失败。

**解决**：替换为创建者 / 管理员历史查询和管理员监管分页，不开放手工写历史。应用历史按 `(createTime, id)` 复合游标，整体括号限定 OR，始终与 appId 相交，查询最新 11 条后保留 10 条、反转后返回。用户消息先短事务提交，完整回复保存 `ai`，同步 / 流异常、空回复、保存失败或取消记录 `ai_error` 并保留片段。消息写入与应用事务删除锁定同一应用行，删除后拒绝补写；关联删除沿用逻辑删除，零条也是成功。已有库手动升级到 `MEDIUMTEXT` 与完整游标索引。

**编译注意**：MyBatis-Flex 1.11.8 的 `and` / `or` 同时接受 LambdaGetter 与 Consumer，表达式 Lambda 返回 QueryWrapper 会导致重载歧义；嵌套条件使用无返回值代码块 Lambda。IDE 增量编译可能生成携带 `Unresolved compilation problem` 的 class，Maven 随后判定 up to date；修正源码后用干净构建排除旧产物，而不是把运行时 Error 当作业务异常处理。

**验证**：新增历史 34 例与既有回归 51 例合计 85 例全部通过；MockMvc 加真实权限切面，服务测试验证同秒游标 SQL、跨应用游标拒绝、完整拼接、同步 / 流失败、取消、历史保存失败保留原异常与关联删除顺序。数据库及门面模拟，未实测真实 MySQL 行锁 / 回滚，未执行升级脚本或启动服务。

**重新评估条件**：查询拒绝不能当作空历史；前端只有创建者成功查询且历史为空才初始化，管理员查看他人应用也不能触发生成。历史展示不等于 ChatMemory。数据库不可用或进程崩溃时无法保证失败记录补写，需更强保证时引入持久化任务 / outbox 等机制；当前没有请求幂等键，EventSource 自动重连仍可能重发消息。逻辑删除不会物理回收空间；批量删除或其他新增入口需统一调用持有应用行锁的关联删除业务方法。门面文件落盘失败仍按原契约只记日志，不等于 AI 回复失败。

---

## P-31 图片上传与应用封面更新必须同时打通

**发现**：实现前核对 `AppController#updateApp`，请求只允许 `appName`，构造更新实体时也只设置名称和编辑时间；实体虽已有 `cover` / `updateTime`，用户接口不会写入。项目原有静态路由只服务生成目录与部署目录，不能直接访问新上传目录。

**根因**：文件保存、公开 HTTP 访问、请求 DTO、实体更新赋值是四个独立环节；仅新增 DTO 字段或返回本地路径都不能完成封面更新。原全局异常处理器也未覆盖缺少 multipart 文件及容器超限，相关异常会落入通用兜底。

**解决**：`POST /api/file/upload` 保存真实 PNG / JPEG 到独立目录，返回可 GET 的 `/api/file/images/{filename}` 完整 URL；调用方取 `data` 赋给 `cover`，再请求 `PUT /api/app/update`。DTO 和实体赋值同时增加 `cover` / `updateTime`；支持只改封面，未传时间取当前时间。缺 multipart 字段及超限请求返回统一参数错误；真实格式、大小、像素数与服务端随机文件名校验避免信任客户端 MIME / 路径。

**验证**：新增 20 个隔离测试覆盖上传 → GET URL → JSON 更新封面及 ISO 时间绑定，兼容旧改名请求、仅封面更新、清除封面；非法图片 / 大小 / 路径、未登录与他人应用均被拒绝。与既有 31 个回归用例合计 51 例通过；数据库、登录查询模拟，未启动服务或加载 AOP，容器超限仅验证异常处理器。

**重新评估条件**：改域名 / 反向代理时配置 `zh.upload.base-url` 为实际公网前缀（含 context-path）；多实例或容器部署需持久化共享目录或对象存储。上传与更新非事务操作，替换封面与更新失败不会自动清理文件；不能将此公开图片入口用于隐私文件。`updateTime` 目前按请求值写入，若以后用于审计或乐观锁，应改为服务端维护并调整接口契约。

---

## P-30 部署目录、静态映射与返回 URL 的一致性

**发现**：实现 `deployApp` 前核对代码发现，部署常量指向 `tmp/code_deploy`，现有静态控制器却只读取 `tmp/code_output`；原 `CODE_DEPLOY_HOST` 为 `http://localhost`，未包含本服务的 8123 端口与 `/api` 前缀。直接复制后拼接该地址，无法访问部署副本。

**根因**：生成预览与部署副本是两个不同目录；文件复制成功不意味着对应的 HTTP 路由及 URL 已存在。

**解决**：保留原预览接口；增加 `/api/static/deploy/{deployKey}/**`，映射到 `tmp/code_deploy/{deployKey}/**`；访问前缀改为 `http://localhost:8123/api/static/deploy`，返回地址追加标识及尾 `/`。两类入口共享默认首页、重定向、媒体类型和路径越界处理。

**验证**：部署测试真实复制隔离文件，再通过 MockMvc 请求返回地址，HTML / CSS / 子目录 JS 均 200；无尾 `/` 为 301，缺失文件 / 越界请求为 404；修改源代码后原预览读新版本，部署地址仍读副本。未启动服务，数据库使用模拟。

**适用边界**：访问前缀为本机默认环境常量，域名、端口或 context-path 改动需同步调整；复制与数据库更新不具备事务原子性，重复复制不删除旧目录中多余资源，多实例并发标识唯一性仍需额外机制。

---

## P-29 SSE 接口参数 / 鉴权失败，JSON 错误体无法协商

**现象**：请求 `GET /api/app/chat/gen/code` 并携带 `Accept: text/event-stream`，未登录请求返回 500；缺参数虽返回 400，却没有 JSON 错误体。日志出现 `Failure in @ExceptionHandler` 和 `HttpMediaTypeNotAcceptableException: No acceptable representation`。

**根因**：接口声明 SSE，但全局异常处理器返回 JSON `Result` 时未指定响应媒体类型；Spring MVC 内容协商无法匹配 SSE 请求与 JSON 转换器。异常发生在流创建 / 输出之前，与模型输出无关。

**解决**：`GlobalExceptionHandler#build` 的 `ResponseEntity` 显式设置 `.contentType(MediaType.APPLICATION_JSON)`；正常 SSE 响应不变，流开始前的错误返回 JSON。沿用现有 HTTP 400 映射（P-16）。

**验证**：相同 Accept 下，未登录返回 HTTP 400 + `40100`；缺 `appId`、缺 `prompt`、`appId=abc` 返回 HTTP 400 + `40000`；四项均返回 `application/json` 及完整 `Result`。验证后关闭自启服务及其父进程，8123 已释放。

**适用边界**：只保证响应尚未提交时的错误返回；流已发送后不能切换为 JSON 或重设 HTTP 状态，改由流内 `event:error` 承载（P-46）。`GlobalExceptionHandler#handleException` 现已对已提交或 Content-Type 为 `text/event-stream` 的响应返回 `null` 并不写 JSON 体（仅未提交时置 500），因此不会再出现 `Failure in @ExceptionHandler` 刷屏。`@AuthCheck` 先于方法体执行，未登录不会触发方法体内的非正数 / 空白校验。

---

## P-28 再次生成时模型回复无代码块，已有网页文件被写成空文件

**现象**：分析 `AppServiceImpl#chatToGenCode` 的二次调用发现：同一应用目录 `{bizType}_{appId}` 已有代码时，若模型这次只回文字（如「好的，请问具体要改哪里？」），
多文件模式的 `index.html` / `style.css` / `script.js` 会全部被覆盖为空文件，已有应用丢失。

**根因**：
- `MultiFileCodeHandler#parseCode` 找不到代码块时字段为 `null`，解析不报错。
- 保存模板默认 `validateInput` 只校验结果对象非 `null`，不校验字段；`writeToFile` 用 `nullToEmpty` 把 `null` 写成空字符串。
- 目录按 `appId` 复用（P-27），因此空结果直接覆盖旧文件。

**解决**：两个处理器重写 `validateInput`，`htmlCode` 为空白时抛 `BizException(BUSINESS_ERROR)`，不写文件。流式路径由门面 `doOnComplete` 捕获并记 `error` 日志，旧文件保留。

**注意**：
1. 单文件模式无 html 代码块时仍把整段文本作为 `htmlCode`（兼容模型直接输出裸 HTML），纯文字回复非空白，仍会覆盖 `index.html`；如需拦截，可在兜底时检查是否含 `<html` / `<!DOCTYPE` 等标记。
2. 多文件模式只要有 HTML，css / js 缺失仍写空文件，不保留旧样式 / 脚本，避免新 HTML 混用旧资源。
3. 模型上下文已按 `appId` 接入 Redis ChatMemory（见 P-35），二次调用会带上该应用窗口内最近 `max-messages` 条消息；但窗口外的完整历史仍只存在 `chat_history` 表，模型看不到。

**验证**：`AiCodeGeneratorFacadeStreamTest` 新增多文件无代码块、单文件空白回复两例，断言旧文件内容不变；同步 / 流式 Mock 测试共 16 例通过。

---

## P-27 落盘目录改用 appId 后调用链需同步

**现象**：`buildUniqueDir` 改为接收 `Long appId` 后，`saveCode` 仍无参调用该方法，签名不匹配导致无法编译。

**根因**：应用 ID 只加入目录构建方法，尚未沿门面（同步 / 流式）→ 保存执行器 → 保存模板传递；原有测试也仍按旧签名调用。

**解决**：整条调用链增加并透传 `appId`，门面和目录构建处校验非空，避免创建 `html_null` 等共享目录；测试同步更新签名并精确断言 `{bizType}_{appId}`。

**注意**：同一应用同一类型现在复用目录，重复生成会覆盖同名网页文件；原有雪花 ID 目录不自动迁移或删除。测试每例生成独立应用 ID，只清理测试新建目录，避免覆盖已有应用输出。

**验证**：同步与流式 Mock 测试各 7 例全部通过，包含重复保存覆盖内容与空应用 ID 在模型调用前报错；未调用真实模型或启动服务。

---

## P-01 Knife4j 4.x 与 Spring Boot 4 不兼容

**现象**：按教程引入 `knife4j-openapi3-jakarta-spring-boot-starter`（或 `knife4j-openapi3-jakarta-servlet`）后，应用启动即失败。

**根因**：
- Knife4j 最新版 `4.5.0` 发布于 2024-01，内部锁定 **springdoc-openapi 2.x**，只适配 Spring Boot 3.x（Spring Framework 6）。
- 本项目是 **Spring Boot 4.1.2（Spring Framework 7）**，需要 springdoc **3.x**。
- 两代 springdoc 的自动配置与 API 均有破坏性变更，混用会直接启动报错。

**解决**：拆成"元数据"与"前端"两部分：
```xml
<!-- 负责生成 OpenAPI 元数据，适配 Boot 4 -->
<dependency>
    <groupId>org.springdoc</groupId>
    <artifactId>springdoc-openapi-starter-webmvc-ui</artifactId>
    <version>3.2.0</version>
</dependency>
<!-- 只提供 doc.html 静态资源，不含自动配置，不会冲突 -->
<dependency>
    <groupId>com.github.xiaoymin</groupId>
    <artifactId>knife4j-openapi3-ui</artifactId>
    <version>4.5.0</version>
</dependency>
```

**验证方式**：启动后 `GET /api/v3/api-docs`、`/api/doc.html`、`/api/webjars/js/*.js` 均返回 200。

**重新评估条件**：Knife4j 发布适配 springdoc 3.x 的 starter 之后，可换回官方 starter 以恢复 `knife4j.*` 后端增强配置。

---

## P-02 `knife4j.*` 配置在纯 UI 模式下不生效

**现象**：`application.yml` 里写了
```yaml
knife4j:
  enable: true
  setting:
    language: zh_cn
```
既不报错也不生效。

**根因**：这组配置由 **starter** 中的 `Knife4jProperties` 绑定。项目只引入了 `knife4j-openapi3-ui`（静态前端 jar，无任何 Java 类），没有 `@ConfigurationProperties` 去消费这些 key，Spring Boot 对未被绑定的属性**静默忽略**。

**解决**：从 yml 中删除该配置块，避免误导。Knife4j 前端侧的分组切换、接口搜索、在线调试等功能不受影响。

**注意**：不要为了"让它生效"去自己写 `@ConfigurationProperties(prefix = "knife4j")`，那是重复造轮子。

---

## P-03 `server.servlet.context-path` 使文档地址全部带前缀

**现象**：访问 `http://localhost:8123/doc.html` 得到 404。

**根因**：`server.servlet.context-path: /api`，所有 Servlet 路径（含 springdoc 端点与 Knife4j 静态资源）都以 `/api` 为前缀。

**解决**：统一使用带前缀的地址：

| 用途 | 地址 |
|---|---|
| Knife4j 界面 | `http://localhost:8123/api/doc.html` |
| 原生 Swagger UI | `http://localhost:8123/api/swagger-ui/index.html` |
| OpenAPI 元数据 | `http://localhost:8123/api/v3/api-docs` |
| 分组配置 | `http://localhost:8123/api/v3/api-docs/swagger-config` |

**附带说明**：`/api/favicon.ico` 返回 404 属正常现象（项目未提供图标），浏览器地址栏会出现一次失败请求，不影响功能。

---

## P-04 `mvnw` 不读安装版 Maven 的 `conf/settings.xml`，镜像失效

**现象**：IDEA 构建很快，命令行 `.\mvnw.cmd` 构建极慢，日志显示 `Downloading from central: https://repo.maven.apache.org/...`（4-18 kB/s），且依赖被下载到 `C:\Users\xxx\.m2\repository`。

**根因**：Maven 配置读取顺序为
`-s 参数` → `${user.home}/.m2/settings.xml`（用户级） → **当前 Maven 安装目录的 `conf/settings.xml`**（全局级）。

- 阿里云镜像与 `<localRepository>D:\java\Maven\repository</localRepository>` 只写在 `D:\java\maven\apache-maven-3.9.12\conf\settings.xml`（安装版全局配置）。
- Maven Wrapper 会**自己下载一份 Maven 3.10.0** 到 `~/.m2/wrapper/dists`，读取的是那份发行版自己的 `conf/settings.xml`（无镜像）。
- 用户级 `~/.m2/settings.xml` 当时是空模板，于是回落到官方 central + 默认 C 盘仓库。

**解决**：把镜像与仓库路径写入**用户级** `C:\Users\Administrator\.m2\settings.xml`，使 wrapper、安装版 Maven、IDEA 三方共用：
```xml
<localRepository>D:\java\Maven\repository</localRepository>
<mirrors>
  <mirror>
    <id>aliyun-public</id>
    <mirrorOf>central</mirrorOf>
    <url>https://maven.aliyun.com/repository/public</url>
  </mirror>
</mirrors>
```

**验证方式**：
```powershell
.\mvnw.cmd help:evaluate -Dexpression=settings.localRepository -q -DforceStdout
# 期望输出 D:\java\Maven\repository

.\mvnw.cmd dependency:get -Dartifact=org.apache.commons:commons-lang3:3.18.0
# 日志应出现 Downloading from aliyun-public
```
修复后同一项目全量编译：`BUILD SUCCESS, Total time: 2.8 s`（修复前数分钟）。

---

## P-05 本地仓库来源 id 变更触发一次性重新校验

**现象**：更换 settings.xml 后，构建日志大量出现
`Artifact ... is present in the local repository, but cached from a remote repository ID that is unavailable in current build context, verifying that is downloadable from [aliyun-public ...]`。

**根因**：每个 artifact 目录下的 `_remote.repositories` 文件记录了它当初的来源仓库 id（旧配置下是 `central`）。当前生效的仓库 id 变成 `aliyun-public`，Maven 认为来源不匹配，于是重新校验可下载性。

**解决**：无需处理，**一次性现象**，跑一遍完整构建后即消失。若想彻底跳过可用 `-o`（离线），但离线模式下同样会遇到校验失败，不建议长期使用。

---

## P-06 `mvnw` 默认用 JDK 11，编译 Java 21 项目失败

**现象**：命令行执行 `.\mvnw.cmd -v` 显示 `Java version: 11.0.27, runtime: D:\java\jdk11`，而项目 `java.version=21`。

**根因**：系统环境变量 `JAVA_HOME` 指向 JDK 11；IDEA 内部用自己的 JDK 21（`D:/Java/jdk21`），两者互不影响。

**解决**：命令行执行 Maven 前显式覆盖：
```powershell
$env:JAVA_HOME='D:\Java\jdk21'
.\mvnw.cmd -B -DskipTests compile
```

---

## P-07 `spring-boot:run` 会先执行 `test-compile`

**现象**：仅想启动应用，却看到 `spring-boot-starter-test`、`spring-test`、`byte-buddy` 等测试依赖被下载。

**根因**：`spring-boot:run` 默认的前置生命周期是 `test-compile`。

**解决**：首次构建属正常成本；若确实不需要测试编译，可用 `-Dspring-boot.run.useTestClasspath=false` 或先 `mvn compile` 再直接 `java -cp` 运行 `target/classes`。

---

## P-08 IDEA 运行中直接改 `.idea/workspace.xml` 可能被覆盖

**现象**：手动修改 `workspace.xml` 中的 `MavenGeneralSettings` 后，重启 IDEA 发现被还原。

**根因**：IDEA 运行时在内存中持有 workspace 状态，退出或触发保存时会把内存状态写回文件。

**解决**：修改前建议关闭 IDEA；或在 `File → Settings → Build, Execution, Deployment → Build Tools → Maven` 中直接改 UI（勾选 `User settings file` 的 Override），改完 Apply 即可固化。

---

## P-09 Spring Boot 4 的 starter 名称与内置 validation 变化

**要点**：
1. **starter 名称变化**：Boot 4 使用 `spring-boot-starter-webmvc`，不再是 `spring-boot-starter-web`；AOP 使用
   `spring-boot-starter-aspectj`，`spring-boot-starter-aop` 在 4.1.2 的 BOM 中已不存在（照搬 Boot 3 教程会报缺少版本号）。
2. **内置 validation**：`spring-boot-starter-webmvc` 已传递引入 `spring-boot-validation`（含 `hibernate-validator 9.1.5` + `jakarta.validation-api 3.1.1`），因此 `@Valid` / `@NotBlank` 开箱可用，**不需要**再单独引 `spring-boot-starter-validation`。
3. **Jackson 版本**：Boot 4 主用 Jackson 3（`tools.jackson.core:jackson-databind:3.1.7`），同时传递 Jackson 2；Java `record` 序列化正常。
4. **LangChain4j starter 后缀**：Boot 4 必须用 `langchain4j-*-spring-boot4-starter`（如 `langchain4j-open-ai-spring-boot4-starter`、
   `langchain4j-spring-boot4-starter`）；网上教程常见的 `langchain4j-*-spring-boot-starter` 只支持 Boot 3.5+，在 Boot 4 下会启动报错
   （见 langchain4j issue #4268）。starter 版本带 `-betaNN` 后缀（如 `1.23.0-beta33`），传递的核心库为同主版本正式版（`1.23.0`），属正常现象。

**验证方式**：
```powershell
.\mvnw.cmd -B dependency:tree | Select-String "validation|jackson-databind"
.\mvnw.cmd -B dependency:tree "-Dincludes=dev.langchain4j"   # 应只出现 spring-boot4 后缀的 starter
```

---

## P-10 `Result` 的 `isSuccess()` 被 Jackson 序列化成 `success` 字段

**现象**：接口返回 `{"code":404,"message":"...","data":null,"success":false}`，比预期多一个 `success`。

**根因**：Jackson 会把形如 `isXxx()` 的无参方法识别为属性 `xxx`。`Result` 是 record，`isSuccess()` 被视为业务读取方法并参与序列化。

**处理**：保留该字段（前端可直接判断成功与否）或加 `@JsonIgnore` / 改名为 `checkSuccess()` 取消输出。

---

## P-11 PowerShell 控制台 GBK 编码导致中文响应"乱码"

**现象**：`Invoke-WebRequest` 打印出的 JSON 中文变成 `æ¥å£ææ` 之类。

**根因**：接口返回 UTF-8，但 PowerShell 控制台默认 GBK 显示，属**展示层**问题。

**解决**：浏览器或 `curl.exe` 查看即可；PowerShell 内可设置 `[Console]::OutputEncoding=[Text.Encoding]::UTF8`。

---

## P-12 C 盘 `.m2/repository` 与 D 盘仓库分叉

**现象**：机器上同时存在 `C:\Users\Administrator\.m2\repository`（1181 MB / 18698 文件）与 `D:\java\Maven\repository`（847 MB）。

**根因**：见 P-04。C 盘那份是早期使用默认配置时累积的仓库，其中 **737 个 jar 在 D 盘不存在**（涉及 springfox、mybatis-plus、TDengine、rabbitmq、jjwt、undertow 等旧技术栈）。

**处理**：统一到 D 盘后，将 C 盘仓库重命名为 `repo.bak` 归档（不直接删除），观察 1-2 周无异常再清理，避免历史项目的依赖需要重新下载、个别已下架版本无法拉回。

**回滚方式**：将 `repo.bak` 改回 `repository` 即可。

---

## P-13 控制器方法写成 `private` 也能跑通，但有隐患

**现象**：`HealthController` 的处理方法声明为 `private String check()`，访问 `GET /api/health/check` 仍返回 200 `ok`，且 `/v3/api-docs` 中也能看到该接口。

**根因**：Spring MVC 通过反射扫描带映射注解的方法，不受 Java 访问修饰符限制（内部 `setAccessible(true)`）。因此 `private`/`protected` 方法同样会被注册为处理器。

**隐患**：
1. 依赖反射绕过访问控制，在启用 AOP 代理（CGLIB 子类代理无法覆写 private 方法）、AOT 编译或 GraalVM 原生镜像等场景下可能失效。
2. 与 IDE、静态分析、团队规范冲突，且无法被单元测试直接调用。
3. 异常堆栈与日志可读性变差，排查成本上升。

**解决**：控制器处理方法统一声明为 `public`。

**验证方式**：修改后重跑应用，`GET /api/health/check` 仍为 200，`/api/v3/api-docs` 中接口不变。

---

## P-14 分页参数直接用 `pageSize` / `orderBy` 拼 SQL

**现象**：分页接口上线后，偶发慢查询（单次扫描全表），或无排序功能的接口也能被传入 `orderBy` 任意表达式。

**根因**：
1. `pageSize` 未设上限，前端传 `100000` 直接变成大 `LIMIT`。
2. `orderBy` 是 SQL 子句片段，**不能用 `#{}` 预编译占位符**，一旦直接 `${}` 拼接就存在 SQL 注入可能。

**解决**：用 `common.PageQuery` 统一兜底：
- `getPageSize()` 夹到 `1~100`，`getPageNum()` 小于 1 时归 1；
- `getOrderBy()` 剔除白名单以外的字符（仅保留字母、数字、下划线、空格、逗号、点）。

**仍有风险的部分**：字符过滤挡不住 `case when ... then` 这类无特殊字符的表达式，因此真正拼接到 SQL 前，建议再按**实体字段白名单**校验（如 `Set<String> SORTABLE_FIELDS`）。

**适用边界**：使用 MyBatis-Plus 的 `Page` / `QueryWrapper.orderBy` 时同样需要该白名单，框架不会帮你挡注入。

---

## P-15 对象参数加了 `@Parameter` 后不会被展开

**现象**：`GET /api/users/page` 已经开启 `springdoc.default-flat-param-object: true`，但在 `/v3/api-docs` 里参数只有单个
`query`，看不到 `pageNum` / `pageSize` / `orderBy`，Knife4j 界面上也无法逐个填写。

**根因**：给 Bean 参数加了 `@Parameter` 注解后，springdoc 会把它当成**单个参数**描述，不再执行对象展平逻辑，`default-flat-param-object` 因此失效。

**解决**：改用 springdoc 的 `@ParameterObject` 注解：
```java
@GetMapping("/page")
public Result<PageResult<UserVO>> page(@ParameterObject PageQuery query) { ... }
```
修复后参数列表变为：`pageNum, pageSize, orderBy, keyword`。

**验证方式**：
```powershell
(Invoke-WebRequest 'http://localhost:8123/api/v3/api-docs' -UseBasicParsing).Content | ConvertFrom-Json |
  Select-Object -ExpandProperty paths | Select-Object -ExpandProperty '/users/page'
# 期望 parameters 中包含 pageNum / pageSize / orderBy
```

**适用范围**：任何要作为 query 参数接收的 Bean（分页、搜索条件、筛选条件）都适用；请求体（`@RequestBody`）不受影响。

---

## P-16 错误码改成 5 位后，所有错误都返回 HTTP 400

**现象**：`ErrorCode` 现为 `40000` / `50000` / `50300` 等 5 位码，实测 `GET /api/demo/exception/unexpected` 返回 `HTTP 400 + {"code":50000}`，`/demo/exception/wrap` 返回 `HTTP 400 + {"code":50300}`——系统内部异常和服务不可用都没有返回 5xx。

**根因**：`GlobalExceptionHandler.build(int code, String message)` 用 `HttpStatus.resolve(code)` 把业务码反查成 HTTP 状态。该方法只认标准的三位状态码（100~599），传入 `50000` 返回 `null`，于是走 `status != null ? status : HttpStatus.BAD_REQUEST` 的兜底分支，**所有错误统一变成 400**。

**方案 A（推荐，语义最正）**：业务码与 HTTP 状态解耦，状态由 `ErrorCode` 单独携带：
```java
public enum ErrorCode {
    BAD_REQUEST(40000, 400, "请求参数错误"),
    INTERNAL_SERVER_ERROR(50000, 500, "系统内部异常"),
    SERVICE_UNAVAILABLE(50300, 503, "服务暂不可用"),
    DATA_NOT_FOUND(10001, 400, "数据不存在");   // 业务码默认 400
    private final int code;
    private final int httpStatus;
}
```
处理器改成 `HttpStatus.resolve(errorCode.getHttpStatus())`。

**方案 B（最小改动）**：保留现状，把 `HttpStatus.resolve` 换成 `code / 100` 取整数，即 `50000 / 100 = 500`、`40000 / 100 = 400`——前提是所有错误码都按「HTTP 状态 × 100 + 序号」编码。

**方案 C（前端全按 code 判断）**：HTTP 状态统一 200，错误信息只放在 `code` 里。改动最小，但会破坏 HTTP 语义，网关/监控无法按 5xx 告警。

**当前状态**：代码未改，仍为「business code 5 位 + HTTP 全 400」。已确认这是设计取舍而非 bug，但如果前端或网关依赖 HTTP 状态做重试/告警，需要先落地方案 A 或 B。

**验证方式**：
```powershell
Invoke-WebRequest 'http://localhost:8123/api/demo/exception/unexpected?index=99' -UseBasicParsing
# 期望：方案 A/B 下为 500；当前为 400
```

---

## P-17 带 body 的 DELETE 请求在部分客户端/网关不可用

**现象**：`DELETE /api/demo/delete` 用 `@RequestBody` 接收 `DeleteRequest`，在 Knife4j、axios、OkHttp 中正常，但 `HttpURLConnection`（Java 原生）与部分 Nginx / API 网关配置会丢弃或拒绝 DELETE 的 body。

**根因**：HTTP 规范不禁止 DELETE 带 body，但 `HttpURLConnection` 不支持、部分代理会剥离请求体，属于**实现层差异**。

**解决**（三选一）：
1. 改成 `@PostMapping("/delete")`，路径带动词，最省心；
2. 保留 DELETE，把 ID 放 query：`DELETE /api/demo/delete?ids=1,2,3`；
3. 维持现状，但在接口文档与前端约定中明确要求客户端支持 DELETE body。

**本项目选择**：DemoController 用 `@DeleteMapping + @RequestBody`（配合 DeleteRequest 演示封装），注释中已标注可改为 POST。业务模块若走网关，建议优先方案 1 或 2。

**验证方式**：
```powershell
Invoke-WebRequest -Uri 'http://localhost:8123/api/demo/delete' -Method Delete `
  -Body '{"ids":[1,2,3]}' -ContentType 'application/json' -UseBasicParsing
# 期望 {"code":0,...,"data":3}
```

---

## P-18 跨域配置的两个坑：`*` 与凭证互斥、404 响应无 CORS 头

### 坑 1：`setAllowedOrigins("*")` + `setAllowCredentials(true)` 直接抛异常

**现象**：按旧教程写 `allowedOrigins("*")` 并开启 `allowCredentials(true)`，启动或首次请求时报错：
`When allowCredentials is true, allowedOrigins cannot contain the special value "*"`。

**根因**：浏览器规范禁止「任意来源 + 携带凭证」的组合（等于把 Cookie 交给任意站点）。Spring 在 `CorsConfiguration.validateAllowCredentials()` 中主动拦截。

**解决**：改用 `setAllowedOriginPatterns(...)`（Spring 5.3+），它支持 `*` 与 `https://*.example.com` 通配，且能与 `allowCredentials(true)` 共存。本项目 `CorsConfig` 已统一用 `originPatterns`。

### 坑 2：`WebMvcConfigurer#addCorsMappings` 下 404 / 异常响应没有 CORS 头

**现象**：接口正常时跨域没问题，但请求一个不存在路径，控制台只报 CORS 错误，看不到真正的 404。

**根因**：`addCorsMappings` 的 CORS 处理发生在 `DispatcherServlet` 内部（找到处理器之后），没匹配到 handler 的请求走不到该逻辑，响应自然不带 `Access-Control-Allow-Origin`，于是被浏览器当成「跨域失败」。

**解决**：改用 `CorsFilter` + `FilterRegistrationBean`，并设 `Ordered.HIGHEST_PRECEDENCE`——过滤器在 Servlet 之前执行，预检直接返回，404 / 异常响应同样带 CORS 头。若将来引入 Spring Security，CorsFilter 必须在 Security 过滤器链之前，或者在 Security 中开 `http.cors()` 并复用同一个 `CorsConfigurationSource`。

**验证方式**（本项目实测）：
```powershell
# 预检：200 + Allow-Origin / Allow-Methods / Max-Age
Invoke-WebRequest 'http://localhost:8123/api/users/page' -Method Options `
  -Headers @{'Origin'='http://localhost:5173';'Access-Control-Request-Method'='GET'} -UseBasicParsing
# 404 也带 CORS 头
Invoke-WebRequest 'http://localhost:8123/api/not-exist' -Headers @{'Origin'='http://localhost:5173'} -UseBasicParsing
```

**扩展坑**：`UrlBasedCorsConfigurationSource` 匹配的是 **servletPath**（不含 `context-path=/api`），所以注册 `/**` 即可覆盖全部接口，写成 `/api/**` 反而全部不生效。

---

## P-19 生成器 `setLogicDeleteColumn` 按列名精确匹配，写错时静默不生效

**现象**：`StrategyConfig.setLogicDeleteColumn("is_delete")` 或写成 `"ISDELETE"` 后，生成的实体没有任何逻辑删除标记，也没有任何报错或警告。

**根因**：MyBatis-Flex 1.11.0 的 `StrategyConfig#getColumnConfig(table, column)` 内部用
`columnName.equals(logicDeleteColumn)` 做**区分大小写的精确比较**，既不忽略大小写，也不做驼峰/下划线转换；不相等时只是不设置
`logicDelete`，属于静默失败。

**解决**：传入与数据库完全一致的列名（本项目 `sql/create_table.sql` 写作 `isDelete`，生成器里也直接写 `"isDelete"`
）；若担心库间大小写差异，改用显式列配置：

```java
strategyConfig.setColumnConfig("user",
                               ColumnConfig.create().

setColumnName("isDelete").

setLogicDelete(true));
```

**验证方式**：不落盘，直接看生成器解析出的列元数据：

```java
new Generator(dataSource, globalConfig).getTables()
    .forEach(t -> t.getColumns().forEach(c ->
        System.out.println(t.getName() + "." + c.getName() + " logicDelete="
            + c.getColumnConfig().getLogicDelete())));
// 期望三张表的 isDelete 均输出 logicDelete=true
```

**附带注意**：生成器用 Hutool `YamlUtil.loadByPath("application.yml")` 读取 classpath 资源，实际读的是 `target/classes`
里的副本；改完 `src/main/resources/application.yml` 未重新构建时会连旧库（路径解析规则见 P-20）。

---

## P-20 Hutool 按路径读文件时以 classpath 为基准，传相对文件路径会失败

**现象**：

- `YamlUtil.loadByPath("src/main/resources/application.yml")` 抛 `NoResourceException`；
- `FileUtil.getReader("src/main/resources/application.yml", UTF_8)` 抛 `FileNotFoundException`，报错路径变成
  `target/classes/src/main/resources/application.yml`。

**根因**：Hutool 的 `ResourceUtil.getResourceObj` / `FileUtil` 的 String 重载把入参当 **classpath 资源名**
解析，不会按进程工作目录（项目根）找文件；只有 classpath 中不存在时才回落到文件路径，而回落时仍以 classpath 根为基准拼接。

**解决**：

- 读 classpath 资源：`YamlUtil.loadByPath("application.yml")`（项目生成器采用此写法，要求 `target/classes` 已同步）；
- 必须读源文件时：用 JDK API 明确以工作目录为基准，如
  `Files.newBufferedReader(Path.of("src/main/resources/application.yml"))`。

**验证方式**：同一目录下分别运行上述两种写法，前者能打印出 `url/username/password`，后者抛异常；换成 `application.yml` 作为
`loadByPath` 入参后返回正常。

---

## P-21 Spring Boot 4 下 Mapper Bean 不存在（starter 版本与 JDBC 依赖）

**现象**：启动报
`NoSuchBeanDefinitionException: No qualifying bean of type 'com.zh.zhaicodempther.mapper.AppMapper' available`，
而 `AppMapper` 只是个继承 `BaseMapper<App>` 的空接口，堆栈底层落在 `AppServiceImpl` 继承的 `ServiceImpl` 字段 `mapper`
的注入上。

**根因（两个叠在一起）**：

1. `pom.xml` 只声明了 `mysql-connector-j` + `HikariCP`，没有 `spring-boot-starter-jdbc`。Boot 4 把 JDBC 自动配置拆到
   `spring-boot-jdbc` 模块（`org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration`），缺该 starter 就没有
   `DataSource`、没有 `spring-jdbc` / `spring-tx`，MyBatis-Flex 自动配置的前置条件不满足，Mapper 扫描根本不启动。
2. `mybatis-flex-spring-boot3-starter:1.11.0` 的 `MybatisFlexAutoConfiguration` 用
   `@AutoConfigureAfter(org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration.class)` 引用 Boot 3
   的旧包名，Boot 4 中该类已迁移，排序失效。补上 JDBC starter 后 Mapper Bean 虽被扫描注册，但依赖 `DataSource` 的
   `sqlSessionFactory` Bean 未创建，报错变为 `Property 'sqlSessionFactory' or 'sqlSessionTemplate' are required`。它传递的
   `mybatis-spring:3.0.4` 也是 Spring 6 世代。

**解决**：

```xml

<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-jdbc</artifactId>
</dependency>
<dependency>
<groupId>com.mybatis-flex</groupId>
<artifactId>mybatis-flex-spring-boot4-starter</artifactId>
<version>1.11.8</version>
</dependency>
```

- MyBatis-Flex 自 `1.11.5` 起提供 Boot 4 专用 starter，自动配置在 `com.mybatisflex.spring.boot.v4` 包，
  `@AutoConfigureAfter` 指向 `org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration`，传递
  `mybatis-spring:4.0.0`。
- `mybatis-flex-codegen` 同步升到同一版本，避免与 `mybatis-flex-core` 跨版本混用。

**验证方式**：

```powershell
$env:JAVA_HOME='D:\Java\jdk21'
.\mvnw.cmd -B -o clean compile          # BUILD SUCCESS
.\mvnw.cmd -B -o dependency:tree | Select-String 'mybatis|starter-jdbc|spring-jdbc'
# 期望：mybatis-flex-spring-boot4-starter:1.11.8、mybatis-spring:4.0.0、spring-boot-starter-jdbc:4.1.2
.\mvnw.cmd -B spring-boot:run
# 期望：打印 MyBatisFlex v1.11.8 banner，appMapper / appServiceImpl 正常创建
```

**附带注意**：依赖修好后暴露出另一个阻塞启动的问题——生成的 `UserController` 与示例 `UsersController` 都映射
`GET /user/page`，报 `Ambiguous mapping`；示例接口已改到 `/users/page`
（见 [file-class-reference.md](file-class-reference.md) 3.10.1）。

**重新评估条件**：回到 Spring Boot 3.x 应改回 `mybatis-flex-spring-boot3-starter`；若暂时无法升级 starter，可自建
`@MapperScan` + `FlexSqlSessionFactoryBean` 手动配置兜底（官方 starter 的自动配置思路同样可照搬）。

---

## P-22 `QueryWrapper` 字符串列名写成下划线，报 `Unknown column 'user_account'`

**现象**：调用注册接口时抛
`java.sql.SQLSyntaxErrorException: Unknown column 'user_account' in 'where clause'`。

**根因**：`UserServiceImpl#register` 中写了 `queryWrapper.eq("user_account", userAccount)`。字符串形式的列名会**原样**
拼进 SQL，不经过实体映射；而 `sql/create_table.sql` 的列名是驼峰 `userAccount`（实体也是 `@Column("userAccount")`），库中不存在
`user_account` 列。

**解决**：改用方法引用，由 MyBatis-Flex 按实体 `@Column` 解析真实列名：

```java
queryWrapper.eq(User::getUserAccount, userAccount);
```

**适用边界**：本项目所有表均为驼峰列名（`userId`、`isDelete`、`createTime` 等），凡是 `QueryWrapper` / `orderBy` 中手写字符串列名的地方都有同样风险，
优先使用 `User::getXxx` 方法引用或 APT 生成的 `USER.USER_ACCOUNT` 表定义。

---

## P-23 Hutool `JSONUtil` 序列化 record 得到 `{}`，日志切面返回值为空

**现象**：`ControllerLogAspect` 初版用 `JSONUtil.toJsonStr` 序列化返回值，`GET /api/demo/page` 的日志为 `返回: {}`，而接口
实际响应正常。

**根因**：`Result` / `PageResult` 是 Java `record`，访问器是 `code()` 而非 `getCode()`；Hutool 5.8.25 按 JavaBean getter
反射取值，识别不到 record 组件，静默输出空对象。

**解决**：切面构造器注入 Spring 容器中的 Jackson 3 `tools.jackson.databind.ObjectMapper`，用 `writeValueAsString`
序列化——与接口响应规则一致（含 `success` 字段、日期格式）。

**验证方式**：启动后调用 `GET /api/demo/page?pageNum=1&pageSize=2`，日志返回值包含 `"code":0` 与 `"total":12`。

**适用边界**：凡涉及 record（`Result`、`PageResult`、`DeleteRequest`、`UserVO`）的 JSON 序列化，都不要用 Hutool
`JSONUtil` / `BeanUtil.beanToMap`。切面只作用于 `public` 方法，`HealthController#check`（`private`）不会记日志，见 P-13。

**重新评估条件**：Hutool 升级到支持 record 的版本（如 6.x）后可重新评估，但仍建议与接口共用 Jackson。

---

## P-24 `@SystemMessage(value = "prompt/x.txt")` 把路径当提示词原文发送

**现象**：`AiCodeGeneratorService` 用 `@SystemMessage(value = "prompt/codegen-html-system-prompt.txt")`，编译、启动都正常，
但模型收到的系统消息只是这串路径文本，生成结果不遵循提示词约定。

**根因**：LangChain4j 的 `@SystemMessage.value` 是提示词**模板原文**；读取 classpath 文件需用 `fromResource` 属性。

**解决**：
```java
@SystemMessage(fromResource = "prompt/codegen-html-system-prompt.txt")
```

**验证方式**：`log-requests: true` 下调用一次接口，请求日志中 `system` 消息应为提示词文件全文而非路径。

**适用边界**：`@UserMessage` 同理（同样有 `fromResource`）；路径相对 classpath 根，不加 `classpath:` 前缀。

---

## P-25 结构化输出要求 JSON，系统提示词却要求 Markdown 代码块

**现象**：`AiCodeGeneratorService` 返回类型改为 `HtmlCodeResult` / `MultiFileCodeResult` 后，测试通过，但响应日志显示
模型输出格式不稳定：单文件用例返回裸 JSON，多文件用例把 JSON 包在 ```` ```json ```` 代码块里。

**根因**：
- 未配置 `response-format` 时，LangChain4j 的结构化输出只是在 user 消息末尾追加
  `You must answer strictly in the following JSON format: {...}`，属于**提示词约束**，不是接口层强制。
- `prompt/codegen-*-system-prompt.txt` 仍要求「输出 ```` ```html ```` 等代码块，可在代码块之外添加解释文字」，与 JSON
  指令冲突，模型选哪条不确定。

**当前状态**：已缓解。`application-local.yml` 的 `chat-model` 配置 `response-format: json_object` 后，请求体携带
`response_format: {type: json_object}`，实测两个用例的响应均为裸 JSON（无代码块包裹）。系统提示词中的「代码块 + 解释文字」
要求仍未修改，两者仍有语义冲突。

**建议**：
1. 把两份系统提示词的「输出格式」段落改为按 JSON 字段返回，去掉「代码块 + 解释文字」的要求。注意：流式方法
   `generate*CodeStream` 复用同一份提示词且依赖 Markdown 代码块输出，改提示词前需先拆分同步 / 流式提示词。门面流式落盘由
   `CodeParser` 按 ```` ```html ```` / ```` ```css ```` / ```` ```js ````（`javascript`）标记提取代码，标记不匹配时多文件对应文件写为空、
   单文件把整段文本（含解释文字）写入 `index.html`，且不报错。
2. 测试断言补充字段非空（如 `assertNotNull(result.getHtmlCode())`），避免字段为空也通过。
3. `strict-json-schema: true` 只在 `response-format: json_schema` 时起作用，配合 `json_object` 无效果；DeepSeek 文档的 JSON
   Output 使用 `json_object` 模式，且要求提示词含 "json" 字样（LangChain4j 追加的格式说明已满足）。
4. `streaming-chat-model` 有意不配置 `response-format`：流式方法返回 `Flux<String>` 原始文本，LangChain4j 不追加 JSON 格式说明，
   提示词中也无 "json" 字样；开启 `json_object` 只会得到转义后的 JSON 片段，且可能不满足 DeepSeek 的提示词要求。

**验证方式**：`log-requests/log-responses: true` 下运行 `AiCodeGeneratorServiceTest`，检查响应体 `content` 是否为可直接解析的
JSON。流式解析侧：`AiCodeGeneratorFacadeStreamTest`（Mock）用固定片段校验 `CodeParser` 与落盘逻辑，**无法发现提示词变化**；
改提示词后需运行 `AiCodeGeneratorFacadeTest` 的两个流式用例（真实调用），并检查落盘文件非空、首行为代码。

**重新评估条件**：系统提示词改为 JSON 输出格式之后，本条可关闭。

---

## P-26 雪花 ID 以数字返回被前端截断，查看可见、修改报「应用不存在」

**现象**：Knife4j 中调用查看接口能看到应用，复制返回的 `id` 调 `PUT /api/app/update`，日志为
`参数: {"appUpdateRequest":{"appName":"...","id":483194714099613700}} | 异常: BizException: 应用不存在`，响应 `10001`。

**根因**：
- 主键为雪花 ID（`Long`，约 `4.8×10^17`），Jackson 默认按 JSON 数字输出。
- 浏览器（Knife4j / 前端）用 JS `Number`（IEEE 754 双精度）解析，安全整数上限 `2^53-1 ≈ 9.0×10^15`；该量级下只能精确到 64 的倍数，
  末几位被四舍五入（典型特征：结尾变成 `00`）。
- 回传的是截断后的值，`getById` 查不到，`checkOwnApp` 抛 `DATA_NOT_FOUND`。

**解决**：新增 `config/JsonConfig`，用 `JsonMapperBuilderCustomizer` 为 `Long` / `long` 注册 Jackson 3 `ToStringSerializer`，响应中
`Long` 统一输出为字符串；反序列化默认支持字符串转 `Long`，请求侧无需改动。

**注意**：
1. Boot 4 为 Jackson 3，类在 `tools.jackson.databind.*`，定制器为 `org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer`；
   照抄 Boot 3 教程的 `Jackson2ObjectMapperBuilderCustomizer` / `com.fasterxml.jackson.databind.*` 不会作用于接口响应。
2. 修复前已被截断的 id 无法还原，需按真实 id 重新获取（真实值与截断值相差不超过 ±32）。

**验证方式**：任一返回 `Long` 的接口（如 `GET /api/chatHistory/page`），响应中对应字段应带引号。
