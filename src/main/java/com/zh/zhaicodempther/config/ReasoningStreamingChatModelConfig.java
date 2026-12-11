package com.zh.zhaicodempther.config;

import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

import java.time.Duration;

/**
 * DeepSeek 深度推理（思考）流式模型配置。
 * <p>
 * 与自动装配的 openAiStreamingChatModel 并存，单独注册一个开启思考的推理模型 Bean，
 * 供需要"先生成思维链再产出结果"的代码生成场景使用，提升复杂需求的生成质量。
 * 复用 langchain4j-open-ai 的 OpenAI 兼容客户端直连 DeepSeek，
 * 默认 base-url / api-key 回退到 langchain4j.open-ai.streaming-chat-model.*，避免重复配置密钥。
 * <p>
 * 注意：思维链通过 reasoning_content 返回，与最终 content 共用 max-tokens 额度
 * （见 pitfalls P-33）。因此这里默认把 max-tokens 调大，并开启 returnThinking 保留思维链；
 * 本配置只注册 Bean，尚未接入 AiCodeGeneratorServiceFactory 的调用链，需后续显式引用 reasoningStreamingChatModel。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "zh.reasoning-chat-model", name = "enabled", havingValue = "true")
public class ReasoningStreamingChatModelConfig {

    @Bean
    public OpenAiStreamingChatModel reasoningStreamingChatModel(
            @Value("${zh.reasoning-chat-model.base-url:${langchain4j.open-ai.streaming-chat-model.base-url}}") String baseUrl,
            @Value("${zh.reasoning-chat-model.api-key:${langchain4j.open-ai.streaming-chat-model.api-key}}") String apiKey,
            @Value("${zh.reasoning-chat-model.model-name:deepseek-reasoner}") String modelName,
            @Value("${zh.reasoning-chat-model.temperature:1.0}") Double temperature,
            @Value("${zh.reasoning-chat-model.max-tokens:16384}") Integer maxTokens,
            @Value("${zh.reasoning-chat-model.reasoning-effort:}") String reasoningEffort,
            @Value("${zh.reasoning-chat-model.return-thinking:true}") boolean returnThinking,
            @Value("${zh.reasoning-chat-model.send-thinking:true}") boolean sendThinking,
            @Value("${zh.reasoning-chat-model.timeout-seconds:120}") long timeoutSeconds,
            @Value("${zh.reasoning-chat-model.log-requests:true}") boolean logRequests,
            @Value("${zh.reasoning-chat-model.log-responses:true}") boolean logResponses) {
        Assert.hasText(baseUrl, "推理模型 base-url 不能为空");
        Assert.hasText(apiKey, "推理模型 api-key 不能为空，请配置 zh.reasoning-chat-model.api-key 或环境变量 DEEPSEEK_API_KEY");
        Assert.hasText(modelName, "推理模型 model-name 不能为空");
        Assert.isTrue(maxTokens != null && maxTokens > 0, "推理模型 max-tokens 必须为正数，且需为思维链预留额度");
        Assert.isTrue(timeoutSeconds > 0, "推理模型 timeout-seconds 必须为正数");

        OpenAiStreamingChatModel.OpenAiStreamingChatModelBuilder builder = OpenAiStreamingChatModel.builder()
                .baseUrl(baseUrl)
                .apiKey(apiKey)
                .modelName(modelName)
                .temperature(temperature)
                .maxTokens(maxTokens)
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .returnThinking(returnThinking)
                .sendThinking(sendThinking)
                .logRequests(logRequests)
                .logResponses(logResponses);
        // reasoning_effort 仅在想约束思考深度（low/medium/high）时下发，留空则用模型默认行为
        if (StringUtils.hasText(reasoningEffort)) {
            builder.reasoningEffort(reasoningEffort.trim());
        }
        return builder.build();
    }
}
