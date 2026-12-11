package com.zh.zhaicodempther.config;

import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.JedisClientConfig;
import redis.clients.jedis.JedisPooled;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;

/**
 * 仅加载 Redis 配置，模拟客户端构造，验证属性绑定和销毁，不连接外部服务。
 */
class RedisConfigTest {

    @Test
    void shouldBindLocalDefaultsAndCloseClient() throws IOException {
        List<List<?>> arguments = new ArrayList<>();
        try (MockedConstruction<JedisPooled> clients = mockConstruction(JedisPooled.class,
                (client, construction) -> arguments.add(construction.arguments()))) {
            JedisPooled client;
            try (AnnotationConfigApplicationContext context = createContext(true, Map.of())) {
                client = context.getBean(JedisPooled.class);
                assertSame(clients.constructed().getFirst(), client);
                HostAndPort address = (HostAndPort) arguments.getFirst().get(0);
                JedisClientConfig config = (JedisClientConfig) arguments.getFirst().get(1);
                assertEquals("localhost", address.getHost());
                assertEquals(6379, address.getPort());
                assertEquals(0, config.getDatabase());
                assertNull(config.getPassword());
                assertEquals(2000, config.getConnectionTimeoutMillis());
                assertEquals(2000, config.getSocketTimeoutMillis());
            }
            verify(client).close();
        }
    }

    @Test
    void shouldBindCustomConnectionProperties() throws IOException {
        List<List<?>> arguments = new ArrayList<>();
        Map<String, Object> properties = Map.of(
                "spring.data.redis.host", "redis.example.test",
                "spring.data.redis.port", "6380",
                "spring.data.redis.password", " test-password ",
                "spring.data.redis.database", "2",
                "spring.data.redis.timeout", "3500");
        try (MockedConstruction<JedisPooled> clients = mockConstruction(JedisPooled.class,
                (client, construction) -> arguments.add(construction.arguments()));
             AnnotationConfigApplicationContext context = createContext(true, properties)) {
            assertSame(clients.constructed().getFirst(), context.getBean(JedisPooled.class));
            HostAndPort address = (HostAndPort) arguments.getFirst().get(0);
            JedisClientConfig config = (JedisClientConfig) arguments.getFirst().get(1);
            assertEquals("redis.example.test", address.getHost());
            assertEquals(6380, address.getPort());
            assertEquals(" test-password ", config.getPassword());
            assertEquals(2, config.getDatabase());
            assertEquals(3500, config.getConnectionTimeoutMillis());
            assertEquals(3500, config.getSocketTimeoutMillis());
        }
    }

    @Test
    void shouldNotCreateClientWithoutRedisHost() throws IOException {
        try (AnnotationConfigApplicationContext context = createContext(false, Map.of())) {
            assertTrue(context.getBeansOfType(JedisPooled.class).isEmpty());
        }
    }

    @Test
    void shouldRejectInvalidConnectionProperties() {
        RedisConfig config = new RedisConfig();
        assertThrows(IllegalArgumentException.class,
                () -> config.jedisPooled(" ", 6379, "", 0, 2000));
        assertThrows(IllegalArgumentException.class,
                () -> config.jedisPooled("localhost", 65536, "", 0, 2000));
        assertThrows(IllegalArgumentException.class,
                () -> config.jedisPooled("localhost", 6379, "", -1, 2000));
        assertThrows(IllegalArgumentException.class,
                () -> config.jedisPooled("localhost", 6379, "", 0, 0));
    }

    private AnnotationConfigApplicationContext createContext(boolean loadLocal, Map<String, Object> properties)
            throws IOException {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        // 隔离本机环境变量，保证本地默认配置测试可重复。
        context.setEnvironment(new MockEnvironment());
        if (loadLocal) {
            new YamlPropertySourceLoader().load("local", new ClassPathResource("application-local.yml"))
                    .forEach(source -> context.getEnvironment().getPropertySources().addLast(source));
        }
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", properties));
        context.register(RedisConfig.class);
        context.refresh();
        return context;
    }
}
