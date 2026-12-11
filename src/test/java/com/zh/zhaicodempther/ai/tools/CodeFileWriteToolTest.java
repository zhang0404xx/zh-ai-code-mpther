package com.zh.zhaicodempther.ai.tools;

import cn.hutool.core.io.FileUtil;
import com.zh.zhaicodempther.constant.AppConstant;
import dev.langchain4j.agent.tool.ToolSpecifications;
import dev.langchain4j.model.chat.request.json.JsonArraySchema;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 文件写入工具离线测试：真实写盘到 tmp/code_output 下的测试应用目录，逐个断言后清理
 */
class CodeFileWriteToolTest {

    /**
     * 测试专用 appId，避免与真实应用目录冲突
     */
    private static final long APP_ID = 990001L;

    private static final String APP_DIR = AppConstant.CODE_OUTPUT_ROOT_DIR + File.separator + "multi_file_" + APP_ID;

    private final CodeFileWriteTool tool = new CodeFileWriteTool();

    @AfterEach
    void cleanUp() {
        FileUtil.del(APP_DIR);
    }

    @Test
    void writesAbsoluteTargetAndReturnsRelativePath() throws Exception {
        String filePath = APP_DIR + File.separator + "style.css";

        String relativePath = tool.writeCodeFile(String.valueOf(APP_ID), filePath, "body { color: red; }");

        assertEquals("tmp/code_output/multi_file_990001/style.css", relativePath);
        assertEquals("body { color: red; }", Files.readString(FileUtil.file(filePath).toPath(), StandardCharsets.UTF_8));
    }

    @Test
    void overwritesExistingFile() {
        String filePath = APP_DIR + File.separator + "index.html";
        tool.writeCodeFile(String.valueOf(APP_ID), filePath, "<html>old</html>");

        String relativePath = tool.writeCodeFile(String.valueOf(APP_ID), filePath, "<html>new</html>");

        assertEquals("tmp/code_output/multi_file_990001/index.html", relativePath);
        assertEquals("<html>new</html>", FileUtil.readString(FileUtil.file(filePath), StandardCharsets.UTF_8));
    }

    @Test
    void relativePathRebasedToSoleAppDir() {
        // 先建出本应用唯一的输出目录，后续相对路径直接挂到它下面
        tool.writeCodeFile(String.valueOf(APP_ID), APP_DIR + File.separator + "index.html", "<html>x</html>");

        String relativePath = tool.writeCodeFile(String.valueOf(APP_ID), "src/App.vue", "<template></template>");

        assertEquals("tmp/code_output/multi_file_990001/src/App.vue", relativePath);
        assertTrue(Files.isRegularFile(FileUtil.file(APP_DIR + File.separator + "src" + File.separator + "App.vue").toPath()));
    }

    @Test
    void rejectsPathOutsideOutputRoot() {
        String filePath = System.getProperty("user.dir") + File.separator + "pom.xml";

        String result = tool.writeCodeFile(String.valueOf(APP_ID), filePath, "x");

        assertTrue(result.startsWith("写入失败："), result);
    }

    @Test
    void rejectsOtherAppDirAndTraversal() {
        String otherApp = AppConstant.CODE_OUTPUT_ROOT_DIR + File.separator + "html_990002/index.html";
        assertTrue(tool.writeCodeFile(String.valueOf(APP_ID), otherApp, "x").startsWith("写入失败："));

        // normalize 后落到别的应用目录，同样拦下
        String traversal = APP_DIR + File.separator + ".." + File.separator + ".." + File.separator
                + "html_990002" + File.separator + "index.html";
        assertTrue(tool.writeCodeFile(String.valueOf(APP_ID), traversal, "x").startsWith("写入失败："));
    }

    @Test
    void batchSchemaExposesFileArrayButNotMemoryId() {
        var specification = ToolSpecifications.toolSpecificationsFrom(tool).stream()
                .filter(spec -> spec.name().equals("writeCodeFiles")).findFirst().orElseThrow();
        assertEquals(Set.of("files"), specification.parameters().properties().keySet());
        var array = (JsonArraySchema) specification.parameters().properties().get("files");
        var item = (JsonObjectSchema) array.items();
        assertEquals(Set.of("filePath", "content"), item.properties().keySet());
    }

    @Test
    void batchesOfThreeToFiveWriteAllFilesInUtf8() throws Exception {
        for (int size = 3; size <= 5; size++) {
            List<CodeFileWriteTool.CodeFile> files = batch(size, "batch" + size);
            String result = tool.writeCodeFiles(String.valueOf(APP_ID), files);
            assertTrue(result.contains("成功 " + size + "，失败 0"), result);
            for (var file : files) {
                assertEquals("中文内容", Files.readString(FileUtil.file(file.filePath).toPath(), StandardCharsets.UTF_8));
            }
        }
    }

    @Test
    void invalidBatchSizeOrMemoryIdDoesNotWrite() {
        assertTrue(tool.writeCodeFiles(String.valueOf(APP_ID), null).startsWith("写入失败："));
        for (int size : new int[]{0, 1, 2, 6}) {
            assertTrue(tool.writeCodeFiles(String.valueOf(APP_ID), batch(size, "invalid")).startsWith("写入失败："));
        }
        assertTrue(tool.writeCodeFiles(null, batch(3, "invalid")).startsWith("写入失败："));
        assertTrue(tool.writeCodeFiles("default", batch(3, "invalid")).startsWith("写入失败："));
        assertTrue(!Files.exists(FileUtil.file(APP_DIR).toPath()));
    }

    @Test
    void batchKeepsSuccessfulItemsAndRejectsOtherAppAndTraversal() {
        var files = List.of(
                new CodeFileWriteTool.CodeFile(APP_DIR + "/valid.txt", "安全内容"),
                new CodeFileWriteTool.CodeFile(AppConstant.CODE_OUTPUT_ROOT_DIR + "/html_990002/blocked.txt", "x"),
                new CodeFileWriteTool.CodeFile(APP_DIR + "/../../blocked.txt", "x"));
        String result = tool.writeCodeFiles(String.valueOf(APP_ID), files);
        assertTrue(result.contains("成功 1，失败 2"), result);
        assertEquals("安全内容", FileUtil.readUtf8String(APP_DIR + "/valid.txt"));
        assertTrue(result.contains("文件 2：写入失败："), result);
        assertTrue(result.contains("文件 3：写入失败："), result);
    }

    @Test
    void batchRejectsNormalizedDuplicateWithoutOverwriting() {
        var files = List.of(
                new CodeFileWriteTool.CodeFile(APP_DIR + "/same.txt", "原内容"),
                new CodeFileWriteTool.CodeFile(APP_DIR + "/./same.txt", "不应覆盖"),
                new CodeFileWriteTool.CodeFile(APP_DIR + "/other.txt", "另一文件"));
        String result = tool.writeCodeFiles(String.valueOf(APP_ID), files);
        assertTrue(result.contains("成功 2，失败 1"), result);
        assertTrue(result.contains("本批重复路径"), result);
        assertEquals("原内容", FileUtil.readUtf8String(APP_DIR + "/same.txt"));
    }

    @Test
    void batchReportsNullItemAndContentWithoutLosingSuccess() {
        List<CodeFileWriteTool.CodeFile> files = new ArrayList<>();
        files.add(null);
        files.add(new CodeFileWriteTool.CodeFile(APP_DIR + "/null.txt", null));
        files.add(new CodeFileWriteTool.CodeFile(APP_DIR + "/valid.txt", "成功内容"));
        String result = tool.writeCodeFiles(String.valueOf(APP_ID), files);
        assertTrue(result.contains("成功 1，失败 2"), result);
        assertTrue(!Files.exists(FileUtil.file(APP_DIR + "/null.txt").toPath()));
        assertEquals("成功内容", FileUtil.readUtf8String(APP_DIR + "/valid.txt"));
    }

    @Test
    void batchIoFailureIsReportedAndOtherFilesStillWrite() {
        tool.writeCodeFile(String.valueOf(APP_ID), APP_DIR + "/parent.txt", "不是目录");
        var files = List.of(
                new CodeFileWriteTool.CodeFile(APP_DIR + "/parent.txt/child.txt", "x"),
                new CodeFileWriteTool.CodeFile(APP_DIR + "/a.txt", "a"),
                new CodeFileWriteTool.CodeFile(APP_DIR + "/b.txt", "b"));
        String result = tool.writeCodeFiles(String.valueOf(APP_ID), files);
        assertTrue(result.contains("成功 2，失败 1"), result);
        assertTrue(result.contains("写入异常"), result);
        assertEquals("a", FileUtil.readUtf8String(APP_DIR + "/a.txt"));
    }

    private List<CodeFileWriteTool.CodeFile> batch(int size, String prefix) {
        return IntStream.range(0, size)
                .mapToObj(i -> new CodeFileWriteTool.CodeFile(APP_DIR + "/" + prefix + i + ".txt", "中文内容"))
                .toList();
    }

    @Test
    void rejectsInvalidMemoryIdOrArgs() {
        String filePath = APP_DIR + File.separator + "script.js";

        // 未绑定应用会话时记忆 id 不是数字，不允许写
        assertTrue(tool.writeCodeFile("default", filePath, "x").startsWith("写入失败："));
        assertTrue(tool.writeCodeFile(null, filePath, "x").startsWith("写入失败："));
        assertTrue(tool.writeCodeFile(String.valueOf(APP_ID), "  ", "x").startsWith("写入失败："));
        assertTrue(tool.writeCodeFile(String.valueOf(APP_ID), filePath, null).startsWith("写入失败："));
    }
}
