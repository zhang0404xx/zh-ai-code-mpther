package com.zh.zhaicodempther.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.JedisPooled;

/**
 * 通用 Redis 客户端配置。
 * <p>
 * 复用 LangChain4j Redis 集成传递引入的 Jedis，读取 spring.data.redis.* 配置。
 * 客户端使用连接池，业务调用命令时才连接 Redis；容器关闭时释放连接池。
 * 本配置不创建向量索引，也不自动接入 AI 对话记忆。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "spring.data.redis", name = "host")
public class RedisConfig {

    @Bean(destroyMethod = "close")
    public JedisPooled jedisPooled(
            @Value("${spring.data.redis.host}") String host,
            @Value("${spring.data.redis.port:6379}") int port,
            @Value("${spring.data.redis.password:}") String password,
            @Value("${spring.data.redis.database:0}") int database,
            @Value("${spring.data.redis.timeout:2000}") int timeoutMillis) {
        Assert.hasText(host, "Redis host 不能为空");
        Assert.isTrue(port > 0 && port <= 65535, "Redis port 必须在 1 到 65535 之间");
        Assert.isTrue(database >= 0, "Redis database 不能为负数");
        Assert.isTrue(timeoutMillis > 0, "Redis timeout 必须为正数，单位毫秒");

        DefaultJedisClientConfig.Builder clientConfig = DefaultJedisClientConfig.builder()
                .database(database)
                .connectionTimeoutMillis(timeoutMillis)
                .socketTimeoutMillis(timeoutMillis);
        // 无密码时不发送 AUTH；密码原样传入，避免修改包含空格的合法密码。
        if (StringUtils.hasLength(password)) {
            clientConfig.password(password);
        }
        return new JedisPooled(new HostAndPort(host, port), clientConfig.build());
    }
}
