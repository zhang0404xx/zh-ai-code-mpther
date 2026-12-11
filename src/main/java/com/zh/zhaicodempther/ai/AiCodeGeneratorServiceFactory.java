package com.zh.zhaicodempther.ai;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.RemovalCause;
import com.zh.zhaicodempther.ai.tools.CodeFileWriteTool;
import com.zh.zhaicodempther.service.ChatHistoryService;
import dev.langchain4j.community.store.memory.chat.redis.RedisChatMemoryStore;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.tool.ToolArgumentsErrorHandler;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import dev.langchain4j.store.memory.chat.InMemoryChatMemoryStore;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * AI 代码生成服务工厂
 * ChatModel 由 langchain4j-open-ai-spring-boot4-starter 按 langchain4j.open-ai.chat-model.* 自动装配
 * StreamingChatModel 按 langchain4j.open-ai.streaming-chat-model.* 自动装配，供返回 Flux 的流式方法使用
 * 对话记忆按 memoryId 隔离：配了 spring.data.redis.host 时落在 Redis，否则退回进程内内存
 * 按 appId 取用的服务实例由 Caffeine 本地缓存（1000 个；写入后 30 分钟、访问后 10 分钟过期），避免重复构建代理
 * 缓存 key 为复合维度（appId / reasoning:appId）：AiServices 只能绑单个 StreamingChatModel，
 * 所以让 Vue 用推理模型的诉求只能靠另建一个代理实例满足，两类代理各自缓存、互不覆盖
 * 缓存未命中时从 MySQL 回灌最近的对话历史到记忆，命中时直接沿用存储中的记忆，不再查库
 * 每个代理都挂载 CodeFileWriteTool，模型可通过工具调用直接把代码写到本应用目录
 * 工具链路对幻觉调用（编造工具名、参数不是合法 JSON、反复调用不收尾）做了兜底，见 createAiCodeGeneratorService
 */
@Slf4j
@Configuration
public class AiCodeGeneratorServiceFactory {

    @Resource
    private ChatModel chatModel;

    @Resource
    private StreamingChatModel openAiStreamingChatModel;

    /**
     * 推理（思考）流式模型：ReasoningStreamingChatModelConfig 按 zh.reasoning-chat-model.enabled 条件注册，
     * 未启用时 Bean 不存在，required = false 让字段保持 null，Vue 代理退回默认流式模型。
     * 必须带 @Qualifier 指定 Bean 名，否则按 StreamingChatModel 类型匹配到两个 Bean 会歧义失败
     */
    @Autowired(required = false)
    @Qualifier("reasoningStreamingChatModel")
    private StreamingChatModel reasoningStreamingChatModel;

    /**
     * Redis 存储由 RedisChatMemoryStoreConfig 按条件注册，未配 Redis 时 Bean 不存在，不能用 @Resource 直接注入
     */
    @Resource
    private ObjectProvider<RedisChatMemoryStore> redisChatMemoryStoreProvider;

    /**
     * 单个记忆窗口保留的消息条数
     */
    @Value("${zh.chat-memory.max-messages:80}")
    private int maxMessages;

    /**
     * 缓存未命中时用于从 MySQL 回灌对话历史；ChatHistoryServiceImpl 不依赖本工厂，无循环依赖
     */
    @Resource
    private ChatHistoryService chatHistoryService;

    /**
     * AI 可自主调用的文件写入工具，内部靠 @ToolMemoryId 拿到当前 appId（即下面的 memoryId）
     */
    @Resource
    private CodeFileWriteTool codeFileWriteTool;

    /**
     * 工具调用最大轮次。模型可能一轮接一轮地调工具（含反复改参数重试），不设上限时可能陷入循环直到超时/耗尽额度
     * 为 Vue 批量写入及必要纠错预留 30 轮；重写和重试也会占用轮次，轮次上限不等同于文件数上限
     */
    private static final int MAX_TOOL_CALLING_ROUND_TRIPS = 30;

    /**
     * 推理代理的缓存 key 前缀，与默认代理区分
     */
    private static final String REASONING_CACHE_PREFIX = "reasoning:";

    /**
     * 幻觉出未注册工具名时回传纠正指令，优先批量写入；无法完成时明确报告失败，不伪造完成状态
     */
    private static final String HALLUCINATED_TOOL_HINT =
            "该工具不存在，系统只提供 writeCodeFiles 和 writeCodeFile。请优先用 writeCodeFiles 每批写入 3～5 个文件，"
                    + "不足 3 个的剩余或失败项用 writeCodeFile；filePath 必须是当前应用 tmp/code_output 目录下的绝对路径。"
                    + "只处理清单剩余或失败项，全部成功后立即停止调用工具；无法完成时明确报告失败，不要谎称已写入。";

    /**
     * 全部代理与回灌共用的记忆存储：必须是同一个实例，
     * 否则降级为内存存储时回灌写入的消息，代理调用时读不到
     */
    private ChatMemoryStore chatMemoryStore;

    @PostConstruct
    private void initChatMemoryStore() {
        RedisChatMemoryStore redisStore = redisChatMemoryStoreProvider.getIfAvailable();
        chatMemoryStore = redisStore != null ? redisStore : new InMemoryChatMemoryStore();
    }

    /**
     * AI 服务实例缓存（Caffeine，进程内）
     * key 为 appId 字符串，推理代理额外加 {@link #REASONING_CACHE_PREFIX} 前缀；value 为绑定了对应流式模型的代理
     * 上限 1000 个；写入后 30 分钟过期（单实例最长存活 30 分钟），访问后 10 分钟过期（空闲 10 分钟回收）
     * 过期后再次调用会重建代理，历史消息仍由 ChatMemoryStore 按 memoryId 读回，不会丢上下文
     */
    private final Cache<String, AiCodeGeneratorService> aiServiceCache = Caffeine.newBuilder()
            .maximumSize(1000)
            .expireAfterWrite(Duration.ofMinutes(30))
            .expireAfterAccess(Duration.ofMinutes(10))
            // 实例被移除时打日志：区分过期（EXPIRED）、容量淘汰（SIZE）、显式删除（EXPLICIT）
            .removalListener((String key, AiCodeGeneratorService value, RemovalCause cause) ->
                    log.info("AI 服务实例移出缓存，key: {}, 原因: {}", key, cause))
            .build();

    /**
     * 创建 AI 代码生成服务（LangChain4j 为接口生成动态代理）
     * 接口方法带 @MemoryId，因此必须用 chatMemoryProvider（LangChain4j 拒绝 @MemoryId + chatMemory 的组合），
     * 记忆窗口按 memoryId 分区，门面传入的 memoryId 与 appId 相同
     * @return AiCodeGeneratorService
     */
    @Bean
    public AiCodeGeneratorService aiCodeGeneratorService() {
        return createAiCodeGeneratorService(false);
    }

    /**
     * 按 appId 获取默认流式模型的 AI 服务（HTML / 多文件等文本解析模式使用）
     * 实例缓存在 Caffeine 中：同一 appId 命中缓存时不重复构建代理
     * @param appId 应用 ID，不可为空；同时作为缓存 key 与记忆 id
     * @return AiCodeGeneratorService
     */
    public AiCodeGeneratorService getAiCodeGeneratorService(Long appId) {
        return getAiCodeGeneratorService(appId, false);
    }

    /**
     * 按 appId 获取推理（思考）流式模型的 AI 服务，供 Vue 工程等工具模式使用
     * 未启用 zh.reasoning-chat-model 时退回默认流式模型（见 resolveStreamingChatModel），调用方无需感知
     * @param appId 应用 ID，不可为空；同时作为记忆 id
     * @return AiCodeGeneratorService
     */
    public AiCodeGeneratorService getReasoningAiCodeGeneratorService(Long appId) {
        return getAiCodeGeneratorService(appId, true);
    }

    private AiCodeGeneratorService getAiCodeGeneratorService(Long appId, boolean reasoning) {
        if (appId == null) {
            throw new IllegalArgumentException("appId 不能为空");
        }
        // 复合 key：同一 appId 的默认代理与推理代理各自独立缓存，互不覆盖
        String key = reasoning ? REASONING_CACHE_PREFIX + appId : String.valueOf(appId);
        // get(key, loader) 本身就是「未命中就构建并写回缓存」：命中直接返回，未命中才调 buildAiCodeGeneratorService；
        // 同一 key 并发未命中时 Caffeine 保证只计算一次，其他线程等结果
        return aiServiceCache.get(key, k -> buildAiCodeGeneratorService(appId, reasoning));
    }

    /**
     * 缓存未命中时的加载逻辑：先从 MySQL 回灌对话历史到记忆，再构建代理
     * 回灌用的记忆 id 必须与门面传给 @MemoryId 的 String.valueOf(appId) 一致，
     * 内存存储下 Long 与 String 是两个不同的 key
     * 同一 appId 的两个代理都未命中时会各回灌一次：loadChatHistoryToMemory 内部先 clear 再按时间正序追加，
     * 结果幂等不会叠加；且一个应用的 codeGenType 固定，实际只会构建其中一类代理
     */
    private AiCodeGeneratorService buildAiCodeGeneratorService(Long appId, boolean reasoning) {
        MessageWindowChatMemory chatMemory = MessageWindowChatMemory.builder()
                .id(String.valueOf(appId))
                .maxMessages(maxMessages)
                .chatMemoryStore(chatMemoryStore)
                .build();
        // 回灌失败时内部只记 warn 并返回 0，不影响构建
        int loaded = chatHistoryService.loadChatHistoryToMemory(appId, chatMemory, maxMessages);
        log.info("构建 AI 服务实例，appId: {}, 推理模型: {}, 回灌历史 {} 条", appId, reasoning, loaded);
        return createAiCodeGeneratorService(reasoning);
    }

    /**
     * 实际的代理构建：存储优先取 Redis 记忆，取不到时降级为进程内内存（见 initChatMemoryStore）
     */
    private AiCodeGeneratorService createAiCodeGeneratorService(boolean reasoning) {
        ChatMemoryStore store = chatMemoryStore;
        return AiServices.builder(AiCodeGeneratorService.class)
                .chatModel(chatModel)
                .streamingChatModel(resolveStreamingChatModel(reasoning))
                .chatMemoryProvider(memoryId -> MessageWindowChatMemory.builder()
                        .id(memoryId)
                        .maxMessages(maxMessages)
                        .chatMemoryStore(store)
                        .build())
                // 工具按对象扫描 @Tool 注解；单例无状态，可被全部 appId 的代理共用
                .tools(codeFileWriteTool)
                // 防幻觉 1：模型可能编出不存在的工具名（writeFile / saveCode 等）。默认策略抛异常会中断整次生成，
                // 把纠正指令作为工具结果回传，让模型改用已注册的批量或单文件写入工具
                .hallucinatedToolNameStrategy(request -> {
                    log.warn("AI 调用未注册的工具（幻觉），工具名: {}, 参数: {}", request.name(), request.arguments());
                    return ToolExecutionResultMessage.from(request, HALLUCINATED_TOOL_HINT);
                })
                // 防幻觉 2：参数不是合法 JSON / 缺字段 / 类型不符时，把异常信息回传给模型重试，而不是让整个请求失败
                // （工具内部已 catch IOException，这里只兜框架层解析不出参数的情况）
                .toolArgumentsErrorHandler(ToolArgumentsErrorHandler.sendExceptionMessageToLlm())
                // 防幻觉 3：限制工具调用轮次，避免模型反复调用工具不收尾
                .maxToolCallingRoundTrips(MAX_TOOL_CALLING_ROUND_TRIPS)
                // 留痕：用于核对「模型声称已写文件」是否真的有工具调用与真实返回值，返回以「写入失败」开头的属于未落盘
                .beforeToolExecution(exec -> log.info("AI 准备调用工具: {}", exec.request().name()))
                .afterToolExecution(exec -> log.info("AI 工具调用完成: {}, 结果: {}, 是否失败: {}, 耗时: {}ms",
                        exec.request().name(), exec.result(), exec.hasFailed(),
                        exec.duration() == null ? -1 : exec.duration().toMillis()))
                .build();
    }

    /**
     * 选取流式模型：推理 Bean 未注册（zh.reasoning-chat-model.enabled != true）时退回默认模型，
     * 不阻断生成，只是没有深度思考
     */
    private StreamingChatModel resolveStreamingChatModel(boolean reasoning) {
        if (!reasoning) {
            return openAiStreamingChatModel;
        }
        if (reasoningStreamingChatModel == null) {
            log.warn("推理模型未启用（zh.reasoning-chat-model.enabled=false），本次生成退回默认流式模型");
            return openAiStreamingChatModel;
        }
        return reasoningStreamingChatModel;
    }
}
