package com.zh.zhaicodempther.config;

import dev.langchain4j.community.store.memory.chat.redis.RedisChatMemoryStore;
import dev.langchain4j.community.store.memory.chat.redis.StoreType;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mockConstruction;

/**
 * 仅加载对话记忆存储配置，模拟存储构造，验证构造参数与校验，不连接外部服务。
 * <p>
 * 存储构造参数顺序：host、port、user、password、prefix、ttl、storeType、ssl。
 */
class RedisChatMemoryStoreConfigTest {

    @Test
    void shouldBindDefaultsWithoutAuthWhenPasswordEmpty() throws IOException {
        List<?> args = createStoreAndCaptureArguments(true, Map.of());
        assertEquals("localhost", args.get(0));
        assertEquals(6379, args.get(1));
        assertNull(args.get(2));
        assertNull(args.get(3));
        assertEquals("chat:memory:", args.get(4));
        assertEquals(3600L, args.get(5));
        assertEquals(StoreType.STRING, args.get(6));
    }

    @Test
    void shouldUseDefaultUserWhenPasswordPresent() throws IOException {
        List<?> args = createStoreAndCaptureArguments(true, Map.of(
                "spring.data.redis.password", " secret ",
                "zh.chat-memory.key-prefix", "test:memory:",
                "zh.chat-memory.ttl", "0",
                "zh.chat-memory.store-type", "JSON"));
        assertEquals("default", args.get(2));
        assertEquals(" secret ", args.get(3));
        assertEquals("test:memory:", args.get(4));
        assertEquals(0L, args.get(5));
        assertEquals(StoreType.JSON, args.get(6));
    }

    @Test
    void shouldSkipAuthWhenPasswordBlank() throws IOException {
        List<?> args = createStoreAndCaptureArguments(true, Map.of("spring.data.redis.password", "   "));
        assertNull(args.get(2));
        assertNull(args.get(3));
    }

    @Test
    void shouldNotCreateStoreWithoutRedisHost() throws IOException {
        try (AnnotationConfigApplicationContext context = createContext(false, Map.of())) {
            assertTrue(context.getBeansOfType(RedisChatMemoryStore.class).isEmpty());
        }
    }

    @Test
    void shouldRejectInvalidProperties() {
        RedisChatMemoryStoreConfig config = new RedisChatMemoryStoreConfig();
        assertThrows(IllegalArgumentException.class,
                () -> config.redisChatMemoryStore(" ", 6379, "", "chat:memory:", 3600, StoreType.STRING));
        assertThrows(IllegalArgumentException.class,
                () -> config.redisChatMemoryStore("localhost", 0, "", "chat:memory:", 3600, StoreType.STRING));
        assertThrows(IllegalArgumentException.class,
                () -> config.redisChatMemoryStore("localhost", 6379, "", " ", 3600, StoreType.STRING));
        assertThrows(IllegalArgumentException.class,
                () -> config.redisChatMemoryStore("localhost", 6379, "", "chat:memory:", -1, StoreType.STRING));
    }

    private List<?> createStoreAndCaptureArguments(boolean loadYaml, Map<String, Object> properties)
            throws IOException {
        List<List<?>> arguments = new ArrayList<>();
        try (MockedConstruction<RedisChatMemoryStore> stores = mockConstruction(RedisChatMemoryStore.class,
                (store, construction) -> arguments.add(construction.arguments()));
             AnnotationConfigApplicationContext context = createContext(loadYaml, properties)) {
            assertSame(stores.constructed().getFirst(), context.getBean(RedisChatMemoryStore.class));
        }
        return arguments.getFirst();
    }

    private AnnotationConfigApplicationContext createContext(boolean loadYaml, Map<String, Object> properties)
            throws IOException {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        // 隔离本机环境变量，保证默认配置测试可重复。
        context.setEnvironment(new MockEnvironment());
        if (loadYaml) {
            YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
            for (String file : List.of("application-local.yml", "application.yml")) {
                loader.load(file, new ClassPathResource(file))
                        .forEach(source -> context.getEnvironment().getPropertySources().addLast(source));
            }
        }
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", properties));
        context.register(RedisChatMemoryStoreConfig.class);
        context.refresh();
        return context;
    }
}
