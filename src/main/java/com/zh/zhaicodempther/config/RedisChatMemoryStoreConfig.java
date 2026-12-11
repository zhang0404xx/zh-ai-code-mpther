package com.zh.zhaicodempther.config;

import dev.langchain4j.community.store.memory.chat.redis.RedisChatMemoryStore;
import dev.langchain4j.community.store.memory.chat.redis.StoreType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

/**
 * Redis 持久化对话记忆存储配置。
 * <p>
 * 连接参数复用 spring.data.redis.*，记忆参数读取 zh.chat-memory.*。
 * 存储内部自建 Jedis 连接，按「key 前缀 + memoryId」读写序列化后的消息列表。
 * 本配置只注册存储 Bean，尚未接入 AI 服务的 ChatMemory。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "spring.data.redis", name = "host")
public class RedisChatMemoryStoreConfig {

    /**
     * Redis 默认用户，ACL 中不存在的用户名（如 root）会导致 WRONGPASS
     */
    private static final String DEFAULT_REDIS_USER = "default";

    @Bean
    public RedisChatMemoryStore redisChatMemoryStore(
            @Value("${spring.data.redis.host}") String host,
            @Value("${spring.data.redis.port:6379}") int port,
            @Value("${spring.data.redis.password:}") String password,
            @Value("${zh.chat-memory.key-prefix:chat:memory:}") String keyPrefix,
            @Value("${zh.chat-memory.ttl:3600}") long ttlSeconds,
            @Value("${zh.chat-memory.store-type:STRING}") StoreType storeType) {
        Assert.hasText(host, "Redis host 不能为空");
        Assert.isTrue(port > 0 && port <= 65535, "Redis port 必须在 1 到 65535 之间");
        Assert.hasText(keyPrefix, "对话记忆 key 前缀不能为空");
        Assert.isTrue(ttlSeconds >= 0, "对话记忆 ttl 不能为负数，0 表示不过期");

        RedisChatMemoryStore.Builder builder = RedisChatMemoryStore.builder()
                .host(host)
                .port(port)
                .prefix(keyPrefix)
                .ttl(ttlSeconds)
                .storeType(storeType);
        // 存储构造器对非 null 密码做 ensureNotBlank，空密码必须不传，否则启动即报错
        if (StringUtils.hasText(password)) {
            builder.user(DEFAULT_REDIS_USER).password(password);
        }
        return builder.build();
    }
}
