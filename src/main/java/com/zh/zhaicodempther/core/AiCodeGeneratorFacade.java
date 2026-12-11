package com.zh.zhaicodempther.core;

import com.zh.zhaicodempther.ai.AiCodeGeneratorService;
import com.zh.zhaicodempther.ai.AiCodeGeneratorServiceFactory;
import com.zh.zhaicodempther.ai.model.HtmlCodeResult;
import com.zh.zhaicodempther.ai.model.MultiFileCodeResult;
import com.zh.zhaicodempther.constant.AppConstant;
import com.zh.zhaicodempther.core.parser.CodeParserExecutor;
import com.zh.zhaicodempther.core.saver.CodeFileSaverExecutor;
import com.zh.zhaicodempther.exception.BizException;
import com.zh.zhaicodempther.exception.ErrorCode;
import com.zh.zhaicodempther.exception.ThrowUtils;
import com.zh.zhaicodempther.model.enums.CodeGenTypeEnum;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * @Author: zhaohuan
 * @Date: 2023/3/23 16:34
 * @Description: 代码生成器 门面类 只用作用组合代码生成和保存功能
 * 落盘方式由 {@link CodeGenTypeEnum.OutputMode} 决定：PARSER 解析回复文本后保存，TOOL 只校验工具写入结果
 * @Version: 1.0
 */
@Slf4j
@Service
public class AiCodeGeneratorFacade {

    /**
     * 按 appId 取 AI 服务实例（工厂内部用 Caffeine 缓存），避免每次请求重建代理
     */
    @Resource
    private AiCodeGeneratorServiceFactory aiCodeGeneratorServiceFactory;

    /**
     * 统一入口：根据类型生成并保存代码
     *
     * @param userMessage     用户提示词
     * @param codeGenTypeEnum 生成类型
     * @param appId           应用 ID，同时作为对话记忆 id，同一应用的多轮生成共享上下文
     * @return 保存的目录
     */
    public File generateAndSaveCode(String userMessage, CodeGenTypeEnum codeGenTypeEnum, Long appId) {
        ThrowUtils.throwIf(codeGenTypeEnum == null, ErrorCode.BAD_REQUEST, "生成类型为空");
        ThrowUtils.throwIf(appId == null, ErrorCode.BAD_REQUEST, "应用 ID 为空");
        return switch (codeGenTypeEnum) {
            case HTML -> generateAndSaveHtmlCode(userMessage, appId);
            case MULTI_FILE -> generateAndSaveMultiFileCode(userMessage, appId);
            // 工具模式没有结构化返回值，只能走流式入口
            case VUE_PROJECT -> throw new BizException(ErrorCode.BAD_REQUEST,
                    codeGenTypeEnum.getText() + "仅支持流式生成，请使用流式接口");
        };
    }

    /**
     * 生成 HTML 模式的代码并保存
     *
     * @param userMessage 用户提示词
     * @param appId       应用 ID
     * @return 保存的目录
     */
    private File generateAndSaveHtmlCode(String userMessage, Long appId) {
        AiCodeGeneratorService aiCodeGeneratorService = aiCodeGeneratorServiceFactory.getAiCodeGeneratorService(appId);
        HtmlCodeResult result = aiCodeGeneratorService.generateHtmlCode(String.valueOf(appId), userMessage);
        File dir = CodeFileSaverExecutor.executeSaver(result, CodeGenTypeEnum.HTML, appId);
        log.info("HTML 代码已保存：{}", dir.getAbsolutePath());
        return dir;
    }

    /**
     * 生成多文件模式的代码并保存
     *
     * @param userMessage 用户提示词
     * @param appId       应用 ID
     * @return 保存的目录
     */
    private File generateAndSaveMultiFileCode(String userMessage, Long appId) {
        AiCodeGeneratorService aiCodeGeneratorService = aiCodeGeneratorServiceFactory.getAiCodeGeneratorService(appId);
        MultiFileCodeResult result = aiCodeGeneratorService.generateMultiFileCode(String.valueOf(appId), userMessage);
        File dir = CodeFileSaverExecutor.executeSaver(result, CodeGenTypeEnum.MULTI_FILE, appId);
        log.info("多文件代码已保存：{}", dir.getAbsolutePath());
        return dir;
    }

    /**
     * 统一入口：根据类型流式生成代码，流结束后解析并保存
     *
     * @param userMessage     用户提示词
     * @param codeGenTypeEnum 生成类型
     * @param appId           应用 ID，同时作为对话记忆 id，同一应用的多轮生成共享上下文
     * @return 模型原始文本片段
     */
    public Flux<String> generateAndSaveCodeStream(String userMessage, CodeGenTypeEnum codeGenTypeEnum, Long appId) {
        ThrowUtils.throwIf(codeGenTypeEnum == null, ErrorCode.BAD_REQUEST, "生成类型为空");
        ThrowUtils.throwIf(appId == null, ErrorCode.BAD_REQUEST, "应用 ID 为空");
        // 类型校验同步抛出；模型调用延迟到订阅时
        // switch 对枚举穷尽：新增类型未处理会编译失败，不再存在“运行期才发现在不支持”的窗口
        Supplier<Flux<String>> codeStreamSupplier = switch (codeGenTypeEnum) {
            case HTML -> () -> aiCodeGeneratorServiceFactory.getAiCodeGeneratorService(appId)
                    .generateHtmlCodeStream(String.valueOf(appId), userMessage);
            case MULTI_FILE -> () -> aiCodeGeneratorServiceFactory.getAiCodeGeneratorService(appId)
                    .generateMultiFileCodeStream(String.valueOf(appId), userMessage);
            // Vue 走推理模型专用代理，并把本应用产物目录的绝对路径注入提示词的 {{appDir}}：
            // 模型无法得知 appId，不注入就只能猜路径（工具会拒写，浪费工具轮次）
            case VUE_PROJECT -> () -> aiCodeGeneratorServiceFactory.getReasoningAiCodeGeneratorService(appId)
                    .generateVueProjectCodeStream(String.valueOf(appId), appOutputDir(codeGenTypeEnum, appId), userMessage);
        };
        // defer 保证每次订阅使用独立的拼接缓冲
        return Flux.defer(() -> processCodeStream(codeStreamSupplier.get(), codeGenTypeEnum, appId));
    }

    /**
     * 通用流式处理：透传片段，流正常结束后按类型的 OutputMode 落盘
     *
     * @param codeStream      模型原始文本流
     * @param codeGenTypeEnum 生成类型
     * @param appId           应用 ID
     * @return 模型原始文本片段
     */
    private Flux<String> processCodeStream(Flux<String> codeStream, CodeGenTypeEnum codeGenTypeEnum, Long appId) {
        StringBuilder codeBuilder = new StringBuilder();
        return codeStream
                .doOnNext(codeBuilder::append)
                // Mono.fromRunnable：源流正常结束后才执行落盘，抛出的异常会变成下游的 onError 信号。
                // 旧写法是 doOnComplete + catch 只记日志，结果是“流正常结束 + HTTP 200 + 磁盘无产物”的静默半成功
                .concatWith(Mono.<String>fromRunnable(() -> saveGeneratedCode(codeBuilder, codeGenTypeEnum, appId)));
    }

    /**
     * 流结束后的落盘：解析模式解析回复文本再保存；工具模式文件已由 writeCodeFile 写入，只做完整性校验
     * 失败不再吞成日志，而是包成 BizException 往下报，让前端与 AI_ERROR 历史能看到；
     * 但“本轮根本没有产物要写”（纯对话回复 / 已有产物的追问轮）不算失败，只记日志正常结束
     */
    private void saveGeneratedCode(StringBuilder codeBuilder, CodeGenTypeEnum codeGenTypeEnum, Long appId) {
        try {
            if (codeGenTypeEnum.getMode() == CodeGenTypeEnum.OutputMode.TOOL) {
                verifyToolOutput(codeGenTypeEnum, appId);
                return;
            }
            String codeContent = codeBuilder.toString();
            if (!codeContent.contains("```")) {
                // 模型本轮只是回答 / 追问，没有代码块：不是失败，不能因此把已送达的回复报错
                log.info("{} 本轮回复不含代码块，按对话处理，跳过落盘", codeGenTypeEnum.getValue());
                return;
            }
            Object result = CodeParserExecutor.executeParser(codeContent, codeGenTypeEnum);
            File dir = CodeFileSaverExecutor.executeSaver(result, codeGenTypeEnum, appId);
            log.info("{} 代码（流式）已保存：{}", codeGenTypeEnum.getValue(), dir.getAbsolutePath());
        } catch (BizException e) {
            log.error("{} 代码（流式）保存失败", codeGenTypeEnum.getValue(), e);
            throw e;
        } catch (Exception e) {
            log.error("{} 代码（流式）保存失败", codeGenTypeEnum.getValue(), e);
            throw new BizException(ErrorCode.BUSINESS_ERROR, "代码保存失败，请重试", e);
        }
    }

    /**
     * 工具模式校验：本应用目录至少要有产物。已有产物的追问轮不重复写文件也能通过；
     * 只能判定“一个文件都没落盘”，“声称写了 10 个只落了 3 个”靠框架回调无法识别（见 pitfalls P-39）
     */
    private void verifyToolOutput(CodeGenTypeEnum codeGenTypeEnum, Long appId) {
        int files = countWrittenFiles(codeGenTypeEnum, appId);
        if (files > 0) {
            log.info("{} 代码由工具写入完成：{} 个文件，目录 {}", codeGenTypeEnum.getValue(), files,
                    appOutputDir(codeGenTypeEnum, appId));
            return;
        }
        throw new BizException(ErrorCode.BUSINESS_ERROR, "AI 未通过工具写入任何文件，本次生成没有产物，请重试");
    }

    /**
     * 本应用产物目录的绝对路径，与 CodeFileSaverTemplate / CodeFileWriteTool 的 {业务类型}_{appId} 约定一致
     */
    private String appOutputDir(CodeGenTypeEnum codeGenTypeEnum, Long appId) {
        return Paths.get(AppConstant.CODE_OUTPUT_ROOT_DIR, codeGenTypeEnum.getValue() + "_" + appId)
                .toAbsolutePath().normalize().toString();
    }

    /**
     * 递归统计工具模式已写入的文件数；目录不存在或不可读都算 0
     */
    private int countWrittenFiles(CodeGenTypeEnum codeGenTypeEnum, Long appId) {
        Path dir = Paths.get(appOutputDir(codeGenTypeEnum, appId));
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        try (Stream<Path> paths = Files.walk(dir)) {
            return (int) paths.filter(Files::isRegularFile).count();
        } catch (IOException e) {
            log.warn("统计 {} 产物目录文件数失败：{}", codeGenTypeEnum.getValue(), dir, e);
            return 0;
        }
    }
}
