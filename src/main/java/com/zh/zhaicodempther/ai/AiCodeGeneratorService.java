package com.zh.zhaicodempther.ai;

import com.zh.zhaicodempther.ai.model.HtmlCodeResult;
import com.zh.zhaicodempther.ai.model.MultiFileCodeResult;
import dev.langchain4j.service.MemoryId;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;
import reactor.core.publisher.Flux;

public interface AiCodeGeneratorService {
    /**
     * 生成html代码
     * @param memoryId 对话记忆 id，同一 id 的多轮调用共享上下文
     * @param prompt
     * @return
     */
    @SystemMessage(fromResource = "prompt/codegen-html-system-prompt.txt")
    HtmlCodeResult generateHtmlCode(@MemoryId String memoryId, @UserMessage String prompt);

    /**
     * 生成多文件代码
     * @param memoryId 对话记忆 id，同一 id 的多轮调用共享上下文
     * @param prompt
     * @return
     */
    @SystemMessage(fromResource = "prompt/codegen-multi-file-system-prompt.txt")
    MultiFileCodeResult generateMultiFileCode(@MemoryId String memoryId, @UserMessage String prompt);

    /**
     * 流式生成html代码（流式输出不支持结构化，返回模型原始文本片段）
     * @param memoryId 对话记忆 id，同一 id 的多轮调用共享上下文
     * @param prompt
     * @return
     */
    @SystemMessage(fromResource = "prompt/codegen-html-system-prompt.txt")
    Flux<String> generateHtmlCodeStream(@MemoryId String memoryId, @UserMessage String prompt);

    /**
     * 流式生成多文件代码（流式输出不支持结构化，返回模型原始文本片段）
     * @param memoryId 对话记忆 id，同一 id 的多轮调用共享上下文
     * @param prompt
     * @return
     */
    @SystemMessage(fromResource = "prompt/codegen-multi-file-system-prompt.txt")
    Flux<String> generateMultiFileCodeStream(@MemoryId String memoryId, @UserMessage String prompt);

    /**
     * 流式生成 Vue 工程（工具模式：文件由 writeCodeFile 落盘，返回的文本只是生成过程说明）
     *
     * @param memoryId 对话记忆 id，同一 id 的多轮调用共享上下文
     * @param appDir   本应用产物目录的绝对路径，注入提示词中的 {{appDir}}，供模型拼接工具入参（模型无法自行得知 appId）
     * @param prompt   用户需求
     * @return 模型文本片段
     */
    @SystemMessage(fromResource = "prompt/codegen-vue-project-system-prompt.txt")
    Flux<String> generateVueProjectCodeStream(@MemoryId String memoryId, @V("appDir") String appDir,
                                             @UserMessage String prompt);
}
