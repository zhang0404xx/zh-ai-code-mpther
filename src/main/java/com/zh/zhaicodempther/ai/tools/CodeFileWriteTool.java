package com.zh.zhaicodempther.ai.tools;

import cn.hutool.core.util.StrUtil;
import com.zh.zhaicodempther.constant.AppConstant;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * AI 文件写入工具。
 * <p>
 * 让模型通过工具调用（function calling）直接落盘代码文件，而不是把内容写在回复文本里等后端解析。
 * 应用 ID 由 {@link ToolMemoryId} 从对话记忆 id 注入（门面调用时传的是 String.valueOf(appId)），
 * 该参数不会进入工具的入参 schema，模型看不到也无法伪造，因此写入天然按应用隔离。
 * <p>
 * 安全边界：只允许写 {@code tmp/code_output/{业务类型}_{appId}/} 下的文件，路径先 normalize 再校验前缀，
 * 拦截 {@code ..} 穿越与写到别的应用目录。返回值一律为相对项目根目录的路径（正斜杠分隔），便于回传前端预览。
 */
@Slf4j
@Component
public class CodeFileWriteTool {

    /**
     * 允许写入的根目录，与 CodeFileSaverTemplate 的落盘目录一致
     */
    private static final Path OUTPUT_ROOT = Paths.get(AppConstant.CODE_OUTPUT_ROOT_DIR).toAbsolutePath().normalize();

    /**
     * 返回相对路径的基准目录：进程工作目录（项目根）
     */
    private static final Path PROJECT_ROOT = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();

    /**
     * 失败信息前缀，返回给模型便于其纠正参数后重试
     */
    private static final String FAIL_PREFIX = "写入失败：";

    /**
     * 写入单个文件：不存在则连目录一起创建，存在则整体覆盖
     *
     * @param memoryId 对话记忆 id，由框架注入，等于当前应用的 appId 字符串
     * @param filePath 目标文件绝对路径（传相对路径时按 code_output 根目录解析）
     * @param content  文件完整内容，UTF-8 写入
     * @return 成功返回相对项目根目录的路径，失败返回以「写入失败：」开头的原因
     */
    @Tool(name = "writeCodeFile", value = {
            "把文本内容写入指定路径的文件：目录或文件不存在时自动创建，已存在时整体覆盖，成功返回该文件的相对路径。",
            "filePath 请传绝对路径，且必须位于当前应用的生成目录 tmp/code_output/{业务类型}_" + "{应用ID}/ 之内。",
            "应用 ID 由对话记忆自动注入，不需要也无法由你传入；不要试图写其他应用的目录。"
    })
    public String writeCodeFile(@ToolMemoryId Object memoryId,
                                @P("要写入文件的绝对路径，必须位于当前应用的生成目录 tmp/code_output 子目录下") String filePath,
                                @P("文件的完整文本内容，一次性写全，不要只写片段") String content) {
        // 1. 记忆 id 即 appId，取不到就不写，避免落到无主目录
        Long appId = parseAppId(memoryId);
        if (appId == null) {
            log.warn("AI 工具写入被拒，无法解析 appId，memoryId: {}", memoryId);
            return FAIL_PREFIX + "无法从对话记忆解析出应用 ID（当前记忆 id: " + memoryId + "）";
        }
        if (StrUtil.isBlank(filePath)) {
            return FAIL_PREFIX + "文件路径为空";
        }
        if (content == null) {
            return FAIL_PREFIX + "文件内容为空";
        }
        // 2. 解析并校验路径边界
        Path target;
        try {
            target = resolveTarget(filePath, appId);
        } catch (IllegalArgumentException e) {
            return FAIL_PREFIX + e.getMessage();
        }
        if (!target.startsWith(OUTPUT_ROOT)) {
            return FAIL_PREFIX + "只能写入应用生成目录 " + OUTPUT_ROOT + " 下的文件";
        }
        // 首段目录名即 {业务类型}_{appId}，必须属于当前应用
        String appDirName = OUTPUT_ROOT.relativize(target).getName(0).toString();
        if (!appDirName.endsWith("_" + appId)) {
            // 把本应用可用目录一并回传，模型下一轮能直接改对，不必猜
            return FAIL_PREFIX + "只能写入当前应用（appId=" + appId + "）的目录，当前目录为 " + appDirName
                    + "；" + appDirHint(appId);
        }
        // 3. 写文件
        try {
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(target, content, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            log.error("AI 工具写入文件失败，appId: {}, 路径: {}", appId, target, e);
            return FAIL_PREFIX + "写入异常：" + e.getMessage();
        }
        String relativePath = toRelativePath(target);
        log.info("AI 工具写入文件成功，appId: {}, 路径: {}, 字节数: {}", appId, relativePath,
                content.getBytes(StandardCharsets.UTF_8).length);
        return relativePath;
    }

    /**
     * 批量入参：公开字段便于框架生成嵌套 schema 并反序列化模型的 JSON 参数。
     */
    public static class CodeFile {
        public String filePath;
        public String content;

        public CodeFile() {
        }

        public CodeFile(String filePath, String content) {
            this.filePath = filePath;
            this.content = content;
        }
    }

    /**
     * 每批 3～5 个文件，逐项复用单文件的安全校验；不是事务，成功项不会因其他项失败而回滚。
     * 剩余或失败项不足 3 个时使用 writeCodeFile，禁止为凑批量重复写成功文件。
     */
    @Tool(name = "writeCodeFiles", value = {
            "批量写入当前应用的 3～5 个代码文件，每项包含 filePath（绝对路径）和 content（完整内容）。",
            "逐文件返回成功路径或失败原因，部分失败不回滚成功项；只重试失败项，不要重写已成功文件。",
            "同一批不能重复提交同一路径；尾批或失败项不足 3 个时改用 writeCodeFile。"
    })
    public String writeCodeFiles(@ToolMemoryId Object memoryId,
                                 @P("本批 3～5 个文件，每项必须提供 filePath 和 content；路径位于当前应用生成目录") List<CodeFile> files) {
        Long appId = parseAppId(memoryId);
        if (appId == null) {
            return FAIL_PREFIX + "无法从对话记忆解析出应用 ID";
        }
        if (files == null || files.size() < 3 || files.size() > 5) {
            return FAIL_PREFIX + "每批必须包含 3～5 个文件；不足 3 个的剩余或失败文件请用 writeCodeFile";
        }
        Set<Path> submittedPaths = new HashSet<>();
        List<String> results = new ArrayList<>();
        int succeeded = 0;
        for (int i = 0; i < files.size(); i++) {
            CodeFile file = files.get(i);
            String result;
            if (file == null || StrUtil.isBlank(file.filePath)) {
                result = FAIL_PREFIX + "文件项或路径为空";
            } else {
                try {
                    Path target = resolveTarget(file.filePath, appId);
                    result = submittedPaths.add(target)
                            ? writeCodeFile(memoryId, file.filePath, file.content)
                            : FAIL_PREFIX + "本批重复路径，未再次覆盖：" + file.filePath;
                } catch (IllegalArgumentException e) {
                    result = FAIL_PREFIX + e.getMessage();
                }
            }
            boolean success = !result.startsWith(FAIL_PREFIX);
            if (success) {
                succeeded++;
            }
            results.add("文件 " + (i + 1) + "：" + (success ? "写入成功：" : "") + result);
        }
        log.info("AI 批量写入完成，appId: {}, 文件数: {}, 成功: {}, 失败: {}",
                appId, files.size(), succeeded, files.size() - succeeded);
        return "批量写入结果：成功 " + succeeded + "，失败 " + (files.size() - succeeded) + "。\n"
                + String.join("\n", results)
                + "\n请更新文件清单，只处理剩余或失败项；清单全部成功后直接给出完成提示并停止调用工具。";
    }

    /**
     * 记忆 id 转 appId：门面以 String.valueOf(appId) 作为 @MemoryId，非数字（如默认记忆 id）视为无效
     */
    private Long parseAppId(Object memoryId) {
        if (memoryId == null) {
            return null;
        }
        String value = String.valueOf(memoryId).trim();
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            // 默认记忆 id（如 "default"）或空值走这里
            return null;
        }
    }

    /**
     * 绝对路径直接用，相对路径优先挂到本应用已有的输出目录下（只有一时才挂），
     * 否则按 code_output 根目录解析；统一 normalize 以消除 . 与 ..
     */
    private Path resolveTarget(String filePath, Long appId) {
        Path raw;
        try {
            raw = Paths.get(filePath.trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("文件路径不合法：" + filePath);
        }
        if (raw.isAbsolute()) {
            return raw.toAbsolutePath().normalize();
        }
        // 模型常只给项目内相对路径（如 src/App.vue）；应用只有一个输出目录时直接补全，省掉一轮纠错往返
        List<Path> appDirs = appDirs(appId);
        Path base = appDirs.size() == 1 ? appDirs.get(0) : OUTPUT_ROOT;
        return base.resolve(raw).toAbsolutePath().normalize();
    }

    /**
     * 本应用已有的输出目录（目录名以 _{appId} 结尾）；根目录还不存在时返回空列表
     */
    private List<Path> appDirs(Long appId) {
        String suffix = "_" + appId;
        try (Stream<Path> dirs = Files.list(OUTPUT_ROOT)) {
            return dirs.filter(Files::isDirectory)
                    .filter(p -> p.getFileName().toString().endsWith(suffix))
                    .toList();
        } catch (IOException e) {
            // 根目录未创建时 list 会抛 NoSuchFileException，等价于本应用没有目录
            return List.of();
        }
    }

    /**
     * 告知模型本应用可用的目录名，避免它反复用错前缀
     */
    private String appDirHint(Long appId) {
        List<Path> dirs = appDirs(appId);
        if (dirs.isEmpty()) {
            return "本应用还没有任何输出目录，请使用提示词中给出的应用目录绝对路径。";
        }
        return "本应用可用目录：" + String.join(", ", dirs.stream().map(p -> p.getFileName().toString()).toList()) + "。";
    }

    /**
     * 转成相对项目根目录的路径并统一为正斜杠；不在项目根内时退回绝对路径
     */
    private String toRelativePath(Path target) {
        if (!target.startsWith(PROJECT_ROOT)) {
            return target.toString();
        }
        return PROJECT_ROOT.relativize(target).toString().replace('\\', '/');
    }
}
