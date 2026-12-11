package com.zh.zhaicodempther.core;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.IdUtil;
import com.zh.zhaicodempther.ai.AiCodeGeneratorService;
import com.zh.zhaicodempther.ai.AiCodeGeneratorServiceFactory;
import com.zh.zhaicodempther.constant.AppConstant;
import com.zh.zhaicodempther.exception.BizException;
import com.zh.zhaicodempther.model.enums.CodeGenTypeEnum;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 门面流式生成单元测试：模拟 AI 服务返回的流式片段，不调用真实模型
 */
@ExtendWith(MockitoExtension.class)
class AiCodeGeneratorFacadeStreamTest {

    private static final String PROMPT = "做个zh的登录页面";

    private Long appId;

    @Mock
    private AiCodeGeneratorService aiCodeGeneratorService;

    /**
     * 门面按 appId 从工厂取实例，这里固定返回同一个 mock
     */
    @Mock
    private AiCodeGeneratorServiceFactory aiCodeGeneratorServiceFactory;

    @InjectMocks
    private AiCodeGeneratorFacade aiCodeGeneratorFacade;

    /**
     * 测试前已存在的输出目录，用于识别本次测试新建的目录
     */
    private Set<String> dirsBefore;

    /**
     * 本次测试新建的目录，测试结束后清理
     */
    private final List<File> createdDirs = new ArrayList<>();

    @BeforeEach
    void setUp() {
        appId = IdUtil.getSnowflakeNextId();
        dirsBefore = listOutputDirs();
        Mockito.lenient()
                .when(aiCodeGeneratorServiceFactory.getAiCodeGeneratorService(Mockito.anyLong()))
                .thenReturn(aiCodeGeneratorService);
        // 工具模式（Vue）走推理模型专用代理，测试里复用同一个 mock
        Mockito.lenient()
                .when(aiCodeGeneratorServiceFactory.getReasoningAiCodeGeneratorService(Mockito.anyLong()))
                .thenReturn(aiCodeGeneratorService);
    }

    @AfterEach
    void tearDown() {
        createdDirs.forEach(FileUtil::del);
    }

    @Test
    void htmlStream_passThroughChunksAndSaveParsedHtml() {
        // 代码块标记被拆在两个片段之间，模拟真实流式输出
        List<String> chunks = List.of(
                "这是一个登录页。\n```ht",
                "ml\n<!DOCTYPE html>\n<html><body>登录</body></html>\n",
                "```");
        Mockito.when(aiCodeGeneratorService.generateHtmlCodeStream(Mockito.anyString(), Mockito.eq(PROMPT))).thenReturn(Flux.fromIterable(chunks));

        List<String> received = aiCodeGeneratorFacade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.HTML, appId)
                .collectList()
                .block();

        // 片段原样透传
        Assertions.assertEquals(chunks, received);
        // 流结束后解析并落盘，index.html 只含代码块内容
        File dir = findSingleNewDir(CodeGenTypeEnum.HTML);
        Assertions.assertEquals("<!DOCTYPE html>\n<html><body>登录</body></html>", readFile(dir, "index.html"));
        Mockito.verify(aiCodeGeneratorService, Mockito.never()).generateHtmlCode(Mockito.anyString(), Mockito.anyString());
    }

    @Test
    void multiFileStream_passThroughChunksAndSaveThreeFiles() {
        List<String> chunks = List.of(
                "```html\n<link rel=\"stylesheet\" href=\"style.css\">\n```\n",
                "```css\nbody{margin:0}\n```\n```javascript\nconsole.log('hi');\n",
                "```\n以上是登录页代码");
        Mockito.when(aiCodeGeneratorService.generateMultiFileCodeStream(Mockito.anyString(), Mockito.eq(PROMPT))).thenReturn(Flux.fromIterable(chunks));

        List<String> received = aiCodeGeneratorFacade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.MULTI_FILE, appId)
                .collectList()
                .block();

        Assertions.assertEquals(chunks, received);
        File dir = findSingleNewDir(CodeGenTypeEnum.MULTI_FILE);
        Assertions.assertEquals("<link rel=\"stylesheet\" href=\"style.css\">", readFile(dir, "index.html"));
        Assertions.assertEquals("body{margin:0}", readFile(dir, "style.css"));
        Assertions.assertEquals("console.log('hi');", readFile(dir, "script.js"));
    }

    @Test
    void htmlStream_errorPropagatedAndNothingSaved() {
        Mockito.when(aiCodeGeneratorService.generateHtmlCodeStream(Mockito.anyString(), Mockito.eq(PROMPT)))
                .thenReturn(Flux.concat(Flux.just("```html\n<html>"), Flux.error(new IllegalStateException("模型中断"))));

        IllegalStateException e = Assertions.assertThrows(IllegalStateException.class,
                () -> aiCodeGeneratorFacade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.HTML, appId).blockLast());

        Assertions.assertEquals("模型中断", e.getMessage());
        Assertions.assertTrue(newDirs(CodeGenTypeEnum.HTML).isEmpty(), "流异常结束时不应落盘");
    }

    @Test
    void stream_notSubscribed_modelNotCalled() {
        // 只构建不订阅：Flux.defer 延迟到订阅时才调用 AI 服务
        aiCodeGeneratorFacade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.MULTI_FILE, appId);

        Mockito.verifyNoInteractions(aiCodeGeneratorService);
    }

    @Test
    void stream_nullType_throwsBizException() {
        Assertions.assertThrows(BizException.class,
                () -> aiCodeGeneratorFacade.generateAndSaveCodeStream(PROMPT, null, appId));
        Mockito.verifyNoInteractions(aiCodeGeneratorService);
    }

    @Test
    void sameApp_streamAgain_reusesDirectoryAndOverwritesFile() {
        Mockito.when(aiCodeGeneratorService.generateHtmlCodeStream(Mockito.anyString(), Mockito.eq(PROMPT)))
                .thenReturn(Flux.just("```html\n<html>第一版</html>\n```"),
                        Flux.just("```html\n<html>第二版</html>\n```"));

        aiCodeGeneratorFacade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.HTML, appId).blockLast();
        File dir = findSingleNewDir(CodeGenTypeEnum.HTML);
        aiCodeGeneratorFacade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.HTML, appId).blockLast();

        Assertions.assertEquals(1, newDirs(CodeGenTypeEnum.HTML).size(), "重复保存不应新建额外目录");
        Assertions.assertEquals("<html>第二版</html>", readFile(dir, "index.html"));
    }

    @Test
    void multiFileStream_noHtmlBlock_keepsExistingFiles() {
        Mockito.when(aiCodeGeneratorService.generateMultiFileCodeStream(Mockito.anyString(), Mockito.eq(PROMPT)))
                .thenReturn(Flux.just("```html\n<html>第一版</html>\n```\n```css\nbody{}\n```\n```js\nlet a;\n```"),
                        Flux.just("好的，请问具体要改哪里？"));

        aiCodeGeneratorFacade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.MULTI_FILE, appId).blockLast();
        File dir = findSingleNewDir(CodeGenTypeEnum.MULTI_FILE);
        // 第二次回复不含代码块：片段仍透传，但不应覆盖已有文件
        List<String> received = aiCodeGeneratorFacade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.MULTI_FILE, appId)
                .collectList()
                .block();

        Assertions.assertEquals(List.of("好的，请问具体要改哪里？"), received);
        Assertions.assertEquals("<html>第一版</html>", readFile(dir, "index.html"));
        Assertions.assertEquals("body{}", readFile(dir, "style.css"));
        Assertions.assertEquals("let a;", readFile(dir, "script.js"));
    }

    @Test
    void htmlStream_blankContent_keepsExistingFile() {
        Mockito.when(aiCodeGeneratorService.generateHtmlCodeStream(Mockito.anyString(), Mockito.eq(PROMPT)))
                .thenReturn(Flux.just("```html\n<html>第一版</html>\n```"), Flux.just("  \n "));

        aiCodeGeneratorFacade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.HTML, appId).blockLast();
        File dir = findSingleNewDir(CodeGenTypeEnum.HTML);
        aiCodeGeneratorFacade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.HTML, appId).blockLast();

        Assertions.assertEquals("<html>第一版</html>", readFile(dir, "index.html"));
    }

    @Test
    void stream_nullAppId_throwsBeforeCallingModel() {
        BizException e = Assertions.assertThrows(BizException.class,
                () -> aiCodeGeneratorFacade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.HTML, null));

        Assertions.assertEquals("应用 ID 为空", e.getMessage());
        Assertions.assertTrue(newDirs(CodeGenTypeEnum.HTML).isEmpty(), "应用 ID 为空时不应建目录");
        Mockito.verifyNoInteractions(aiCodeGeneratorService);
    }

    @Test
    void vueStream_nothingWrittenByTool_errorSignalInsteadOfSilentSuccess() {
        Mockito.when(aiCodeGeneratorService.generateVueProjectCodeStream(
                        Mockito.anyString(), Mockito.anyString(), Mockito.eq(PROMPT)))
                .thenReturn(Flux.just("开始规划", "生成完毕"));

        // 旧实现会把落盘失败吞成日志（前端看到完整回复 + HTTP 200），现在必须报为 onError
        BizException e = Assertions.assertThrows(BizException.class,
                () -> aiCodeGeneratorFacade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.VUE_PROJECT, appId)
                        .blockLast());

        Assertions.assertTrue(e.getMessage().contains("未通过工具写入"), e.getMessage());
        Assertions.assertTrue(newDirs(CodeGenTypeEnum.VUE_PROJECT).isEmpty(), "没有任何产物时不应建目录");
    }

    @Test
    void vueStream_toolAlreadyWroteFiles_passThroughAndSkipParser() throws IOException {
        File dir = prepareVueOutputDir();
        Mockito.when(aiCodeGeneratorService.generateVueProjectCodeStream(
                        Mockito.anyString(), Mockito.anyString(), Mockito.eq(PROMPT)))
                .thenReturn(Flux.just("生成计划", "生成完毕"));

        List<String> received = aiCodeGeneratorFacade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.VUE_PROJECT, appId)
                .collectList()
                .block();

        Assertions.assertEquals(List.of("生成计划", "生成完毕"), received);
        // 工具模式不经过解析器，不应误伤已有文件
        Assertions.assertEquals("<html>vue shell</html>", readFile(dir, "index.html"));

        // 注入给提示词的是本应用产物目录的绝对路径（模型无法自行得知 appId）
        ArgumentCaptor<String> appDirCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(aiCodeGeneratorService).generateVueProjectCodeStream(
                Mockito.eq(String.valueOf(appId)), appDirCaptor.capture(), Mockito.eq(PROMPT));
        Path injected = Paths.get(appDirCaptor.getValue());
        Assertions.assertTrue(injected.isAbsolute(), "注入的 appDir 必须是绝对路径：" + injected);
        Assertions.assertEquals("vue_project_" + appId, injected.getFileName().toString());
        Mockito.verify(aiCodeGeneratorService, Mockito.never())
                .generateMultiFileCodeStream(Mockito.anyString(), Mockito.anyString());
    }

    @Test
    void vueSync_rejectedAsStreamOnly() {
        BizException e = Assertions.assertThrows(BizException.class,
                () -> aiCodeGeneratorFacade.generateAndSaveCode(PROMPT, CodeGenTypeEnum.VUE_PROJECT, appId));

        Assertions.assertTrue(e.getMessage().contains("仅支持流式生成"), e.getMessage());
        Mockito.verifyNoInteractions(aiCodeGeneratorService);
    }

    /**
     * 模拟工具已落盘：预先创建本应用的 Vue 产物目录并写入 index.html，测试结束后由 createdDirs 清理
     */
    private File prepareVueOutputDir() throws IOException {
        File dir = new File(AppConstant.CODE_OUTPUT_ROOT_DIR,
                CodeGenTypeEnum.VUE_PROJECT.getValue() + "_" + appId);
        Files.createDirectories(dir.toPath());
        createdDirs.add(dir);
        FileUtil.writeString("<html>vue shell</html>", new File(dir, "index.html"), StandardCharsets.UTF_8);
        return dir;
    }

    private Set<String> listOutputDirs() {
        File[] dirs = new File(AppConstant.CODE_OUTPUT_ROOT_DIR).listFiles(File::isDirectory);
        return dirs == null ? new HashSet<>() : Arrays.stream(dirs).map(File::getName).collect(Collectors.toSet());
    }

    private List<File> newDirs(CodeGenTypeEnum type) {
        String prefix = type.getValue() + "_";
        return listOutputDirs().stream()
                .filter(name -> !dirsBefore.contains(name) && name.startsWith(prefix))
                .map(name -> new File(AppConstant.CODE_OUTPUT_ROOT_DIR, name))
                .toList();
    }

    private File findSingleNewDir(CodeGenTypeEnum type) {
        List<File> dirs = newDirs(type);
        createdDirs.addAll(dirs);
        Assertions.assertEquals(1, dirs.size(), "应新建且仅新建一个输出目录");
        Assertions.assertEquals(type.getValue() + "_" + appId, dirs.get(0).getName(), "目录名应包含传入的应用 ID");
        return dirs.get(0);
    }

    private String readFile(File dir, String filename) {
        File file = new File(dir, filename);
        Assertions.assertTrue(file.isFile(), filename + " 未生成");
        return FileUtil.readString(file, StandardCharsets.UTF_8);
    }
}
