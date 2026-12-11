package com.zh.zhaicodempther.ai;

import com.zh.zhaicodempther.ai.tools.CodeFileWriteTool;
import com.zh.zhaicodempther.service.ChatHistoryService;
import dev.langchain4j.community.store.memory.chat.redis.RedisChatMemoryStore;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 工厂离线测试：不连模型、不连 Redis / MySQL，只验证 Caffeine 未命中时回灌、命中时不回灌
 */
@ExtendWith(MockitoExtension.class)
class AiCodeGeneratorServiceFactoryTest {

    private static final int MAX_MESSAGES = 80;

    @Mock
    private ChatModel chatModel;

    @Mock
    private StreamingChatModel streamingChatModel;

    @Mock
    private ObjectProvider<RedisChatMemoryStore> redisChatMemoryStoreProvider;

    @Mock
    private ChatHistoryService chatHistoryService;

    private AiCodeGeneratorServiceFactory factory;

    @BeforeEach
    void setUp() {
        factory = new AiCodeGeneratorServiceFactory();
        ReflectionTestUtils.setField(factory, "chatModel", chatModel);
        ReflectionTestUtils.setField(factory, "openAiStreamingChatModel", streamingChatModel);
        ReflectionTestUtils.setField(factory, "redisChatMemoryStoreProvider", redisChatMemoryStoreProvider);
        ReflectionTestUtils.setField(factory, "chatHistoryService", chatHistoryService);
        // 工具为无状态单例，离线测试直接 new，否则 createAiCodeGeneratorService 里 .tools(null) 会报错
        ReflectionTestUtils.setField(factory, "codeFileWriteTool", new CodeFileWriteTool());
        ReflectionTestUtils.setField(factory, "maxMessages", MAX_MESSAGES);
        // 未配 Redis：getIfAvailable 返回 null，降级为内存存储
        ReflectionTestUtils.invokeMethod(factory, "initChatMemoryStore");
    }

    @Test
    void cacheMissLoadsHistoryOnceAndHitSkips() {
        Mockito.when(chatHistoryService.loadChatHistoryToMemory(
                        Mockito.eq(1001L), Mockito.any(MessageWindowChatMemory.class), Mockito.eq(MAX_MESSAGES)))
                .thenReturn(3);

        AiCodeGeneratorService first = factory.getAiCodeGeneratorService(1001L);
        AiCodeGeneratorService second = factory.getAiCodeGeneratorService(1001L);

        assertNotNull(first);
        assertSame(first, second);
        ArgumentCaptor<MessageWindowChatMemory> captor = ArgumentCaptor.forClass(MessageWindowChatMemory.class);
        Mockito.verify(chatHistoryService, Mockito.times(1))
                .loadChatHistoryToMemory(Mockito.eq(1001L), captor.capture(), Mockito.eq(MAX_MESSAGES));
        // 必须与门面传给 @MemoryId 的 String.valueOf(appId) 一致
        assertEquals("1001", captor.getValue().id());
    }

    @Test
    void differentAppIdLoadsSeparately() {
        factory.getAiCodeGeneratorService(1001L);
        factory.getAiCodeGeneratorService(1002L);

        Mockito.verify(chatHistoryService).loadChatHistoryToMemory(
                Mockito.eq(1001L), Mockito.any(MessageWindowChatMemory.class), Mockito.eq(MAX_MESSAGES));
        Mockito.verify(chatHistoryService).loadChatHistoryToMemory(
                Mockito.eq(1002L), Mockito.any(MessageWindowChatMemory.class), Mockito.eq(MAX_MESSAGES));
    }

    @Test
    void nullAppIdRejected() {
        assertThrows(IllegalArgumentException.class, () -> factory.getAiCodeGeneratorService(null));
        assertThrows(IllegalArgumentException.class, () -> factory.getReasoningAiCodeGeneratorService(null));
        Mockito.verifyNoInteractions(chatHistoryService);
    }

    @Test
    void reasoningProxyCachedUnderSeparateKeyAndFallsBackWhenBeanAbsent() {
        // 未注入 reasoningStreamingChatModel（字段保持 null）时不报错，退回默认流式模型
        AiCodeGeneratorService reasoning = factory.getReasoningAiCodeGeneratorService(2001L);
        AiCodeGeneratorService reasoningAgain = factory.getReasoningAiCodeGeneratorService(2001L);
        AiCodeGeneratorService standard = factory.getAiCodeGeneratorService(2001L);

        assertSame(reasoning, reasoningAgain, "同一 appId 的推理代理应命中缓存");
        assertNotSame(reasoning, standard, "推理代理与默认代理各自独立缓存，不相互覆盖");
    }
}
