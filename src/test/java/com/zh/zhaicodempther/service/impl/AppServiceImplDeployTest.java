package com.zh.zhaicodempther.service.impl;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.json.JSONUtil;
import com.mybatisflex.core.query.QueryWrapper;
import com.zh.zhaicodempther.constant.AppConstant;
import com.zh.zhaicodempther.controller.AppController;
import com.zh.zhaicodempther.controller.StaticResourceController;
import com.zh.zhaicodempther.exception.BizException;
import com.zh.zhaicodempther.exception.ErrorCode;
import com.zh.zhaicodempther.exception.GlobalExceptionHandler;
import com.zh.zhaicodempther.model.entity.App;
import com.zh.zhaicodempther.model.entity.User;
import com.zh.zhaicodempther.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.FileSystemUtils;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 部署测试：模拟数据库和登录查询，真实复制隔离文件；MockMvc 验证 HTTP 入口和返回地址，不启动服务或调用模型。
 */
@ExtendWith(MockitoExtension.class)
class AppServiceImplDeployTest {

    @Spy
    private AppServiceImpl service = new AppServiceImpl();

    @Mock
    private UserService userService;

    private App app;
    private User loginUser;
    private Path sourceDir;
    private final List<Path> createdDirs = new ArrayList<>();
    private final List<App> updates = new ArrayList<>();

    @BeforeEach
    void setUp() {
        long appId = IdUtil.getSnowflakeNextId();
        app = App.builder().id(appId).userId(1L).codeGenType("multi_file").build();
        loginUser = User.builder().id(1L).build();
        sourceDir = Paths.get(AppConstant.CODE_OUTPUT_ROOT_DIR, "multi_file_" + appId);
        assertFalse(Files.exists(sourceDir), "测试不能覆盖已有应用目录");
        createdDirs.add(sourceDir);
    }

    @AfterEach
    void tearDown() {
        createdDirs.forEach(path -> FileUtil.del(path.toFile()));
    }

    @Test
    void invalidAppId_rejectedBeforeQuery() {
        for (Long id : new Long[]{null, 0L, -1L}) {
            assertError(ErrorCode.BAD_REQUEST, () -> service.deployApp(id, loginUser));
        }
        verify(service, never()).getById(any());
    }

    @Test
    void missingLogin_rejectedBeforeQuery() {
        assertError(ErrorCode.UNAUTHORIZED, () -> service.deployApp(app.getId(), null));
        assertError(ErrorCode.UNAUTHORIZED, () -> service.deployApp(app.getId(), new User()));
        verify(service, never()).getById(any());
    }

    @Test
    void missingApp_rejected() {
        doReturn(null).when(service).getById(app.getId());
        assertError(ErrorCode.DATA_NOT_FOUND, () -> service.deployApp(app.getId(), loginUser));
        verify(service, never()).updateById(any(App.class));
    }

    @Test
    void otherOwner_rejectedEvenForAdmin() {
        doReturn(app).when(service).getById(app.getId());
        loginUser.setId(2L);
        loginUser.setUserRole("admin");
        assertError(ErrorCode.FORBIDDEN, () -> service.deployApp(app.getId(), loginUser));
        verify(service, never()).updateById(any(App.class));
    }

    @Test
    void invalidKeyOrCodeType_rejected() {
        doReturn(app).when(service).getById(app.getId());
        app.setDeployKey("../bad");
        assertError(ErrorCode.BAD_REQUEST, () -> service.deployApp(app.getId(), loginUser));
        app.setDeployKey(unusedKey());
        app.setCodeGenType("unknown");
        assertError(ErrorCode.BAD_REQUEST, () -> service.deployApp(app.getId(), loginUser));
        verify(service, never()).updateById(any(App.class));
    }

    @Test
    void missingOrEmptyCodeDirectory_rejected() throws IOException {
        doReturn(app).when(service).getById(app.getId());
        app.setDeployKey(unusedKey());
        assertError(ErrorCode.OPERATION_NOT_ALLOWED, () -> service.deployApp(app.getId(), loginUser));
        Files.createDirectories(sourceDir);
        assertError(ErrorCode.OPERATION_NOT_ALLOWED, () -> service.deployApp(app.getId(), loginUser));
        Files.writeString(sourceDir.resolve("style.css"), "body{}");
        assertError(ErrorCode.OPERATION_NOT_ALLOWED, () -> service.deployApp(app.getId(), loginUser));
        verify(service, never()).updateById(any(App.class));
    }

    @Test
    void httpDeploy_invalidRequest_rejectedBeforeService() throws Exception {
        MockMvc mvc = createMvc();
        for (String body : new String[]{"", "null", "{}", "{\"appId\":null}", "{\"appId\":0}",
                "{\"appId\":-1}", "{\"appId\":\"abc\"}"}) {
            mvc.perform(post("/api/app/deploy").contextPath("/api")
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(ErrorCode.BAD_REQUEST.getCode()));
        }
        verifyNoInteractions(userService);
        verify(service, never()).deployApp(any(), any());
    }

    @Test
    void httpDeploy_missingLogin_doesNotCallService() throws Exception {
        when(userService.getLoginUser(any(HttpServletRequest.class)))
                .thenThrow(new BizException(ErrorCode.UNAUTHORIZED, "用户未登录"));
        createMvc().perform(post("/api/app/deploy").contextPath("/api")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"appId\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED.getCode()));
        verify(service, never()).deployApp(any(), any());
    }

    @Test
    void httpDeploy_serviceErrors_returnUnifiedResponse() throws Exception {
        when(userService.getLoginUser(any(HttpServletRequest.class))).thenReturn(loginUser);
        MockMvc mvc = createMvc();
        doReturn(null).when(service).getById(app.getId());
        mvc.perform(post("/api/app/deploy").contextPath("/api")
                        .contentType(MediaType.APPLICATION_JSON).content(JSONUtil.toJsonStr(Map.of("appId", app.getId()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.DATA_NOT_FOUND.getCode()));
        doReturn(app).when(service).getById(app.getId());
        loginUser.setId(2L);
        mvc.perform(post("/api/app/deploy").contextPath("/api")
                        .contentType(MediaType.APPLICATION_JSON).content(JSONUtil.toJsonStr(Map.of("appId", app.getId()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.FORBIDDEN.getCode()));
        loginUser.setId(app.getUserId());
        app.setDeployKey(unusedKey());
        mvc.perform(post("/api/app/deploy").contextPath("/api")
                        .contentType(MediaType.APPLICATION_JSON).content(JSONUtil.toJsonStr(Map.of("appId", app.getId()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.OPERATION_NOT_ALLOWED.getCode()));
        verify(service, never()).updateById(any(App.class));
    }

    @Test
    void firstDeploy_copiesFilesAndReturnsAccessibleSnapshot() throws Exception {
        prepareCode();
        stubSuccessfulUpdate();
        doReturn(0L).when(service).count(any(QueryWrapper.class));
        LocalDateTime before = LocalDateTime.now();

        when(userService.getLoginUser(any(HttpServletRequest.class))).thenReturn(loginUser);
        MockMvc mvc = createMvc();
        String response = mvc.perform(post("/api/app/deploy").contextPath("/api")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSONUtil.toJsonStr(Map.of("appId", app.getId().toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ErrorCode.SUCCESS.getCode()))
                .andReturn().getResponse().getContentAsString();
        String url = JSONUtil.parseObj(response).getStr("data");
        verify(service).deployApp(app.getId(), loginUser);
        App update = updates.getFirst();
        assertTrue(update.getDeployKey().matches("[a-zA-Z0-9]{6}"));
        assertEquals(app.getId(), update.getId());
        assertFalse(update.getDeployedTime().isBefore(before));
        assertNull(update.getAppName(), "部署只更新部署字段");
        assertEquals(AppConstant.CODE_DEPLOY_HOST + "/" + update.getDeployKey() + "/", url);
        Path deployed = deployDir(update.getDeployKey());
        assertEquals("<html>第一版</html>", Files.readString(deployed.resolve("index.html")));
        assertEquals("body{}", Files.readString(deployed.resolve("style.css")));
        assertEquals("console.log('hi');", Files.readString(deployed.resolve("assets/script.js")));
        assertFalse(Files.exists(deployed.resolve(sourceDir.getFileName())));

        // 生成代码再次改动不会直接影响已部署的副本
        Files.writeString(sourceDir.resolve("index.html"), "<html>第二版</html>");
        String path = URI.create(url).getPath();
        mvc.perform(get(path).contextPath("/api"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/html;charset=UTF-8"))
                .andExpect(content().string("<html>第一版</html>"));
        mvc.perform(get(path + "style.css").contextPath("/api"))
                .andExpect(status().isOk()).andExpect(content().string("body{}"));
        mvc.perform(get(path + "assets/script.js").contextPath("/api"))
                .andExpect(status().isOk()).andExpect(content().string("console.log('hi');"));
        mvc.perform(get(path.substring(0, path.length() - 1)).contextPath("/api"))
                .andExpect(status().isMovedPermanently()).andExpect(header().string("Location", path));
        mvc.perform(get(path + "missing.css").contextPath("/api"))
                .andExpect(status().isNotFound());
        mvc.perform(get(path + "../other/index.html").contextPath("/api"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/static/multi_file_" + app.getId() + "/").contextPath("/api"))
                .andExpect(status().isOk()).andExpect(content().string("<html>第二版</html>"));
    }

    @Test
    void repeatDeploy_reusesKeyAndOverwritesFiles() throws IOException {
        prepareCode();
        stubSuccessfulUpdate();
        app.setDeployKey(unusedKey());
        String firstUrl = service.deployApp(app.getId(), loginUser);
        Files.writeString(sourceDir.resolve("index.html"), "<html>第二版</html>");
        String secondUrl = service.deployApp(app.getId(), loginUser);
        assertEquals(firstUrl, secondUrl);
        assertEquals("<html>第二版</html>", Files.readString(deployDir(app.getDeployKey()).resolve("index.html")));
        assertEquals(2, updates.size());
        assertFalse(updates.get(1).getDeployedTime().isBefore(updates.getFirst().getDeployedTime()));
        verify(service, never()).count(any(QueryWrapper.class));
    }

    @Test
    void collidingKey_retried() throws IOException {
        prepareCode();
        stubSuccessfulUpdate();
        String collision = unusedKey();
        String available;
        do {
            available = unusedKey();
        } while (available.equals(collision));
        doReturn(1L, 0L).when(service).count(any(QueryWrapper.class));
        try (MockedStatic<RandomUtil> random = mockStatic(RandomUtil.class)) {
            random.when(() -> RandomUtil.randomString(6)).thenReturn(collision, available);
            service.deployApp(app.getId(), loginUser);
        }
        assertEquals(available, updates.getFirst().getDeployKey());
        verify(service, times(2)).count(any(QueryWrapper.class));
    }

    @Test
    void allKeyAttemptsCollide_rejected() {
        doReturn(app).when(service).getById(app.getId());
        doReturn(1L).when(service).count(any(QueryWrapper.class));
        String collision = unusedKey();
        try (MockedStatic<RandomUtil> random = mockStatic(RandomUtil.class)) {
            random.when(() -> RandomUtil.randomString(6)).thenReturn(collision);
            assertError(ErrorCode.INTERNAL_SERVER_ERROR, () -> service.deployApp(app.getId(), loginUser));
        }
        verify(service, times(10)).count(any(QueryWrapper.class));
        verify(service, never()).updateById(any(App.class));
    }

    @Test
    void copyFailure_doesNotUpdateDatabase() throws IOException {
        prepareCode();
        app.setDeployKey(unusedKey());
        IOException cause = new IOException("模拟复制失败");
        try (MockedStatic<FileSystemUtils> files = mockStatic(FileSystemUtils.class)) {
            files.when(() -> FileSystemUtils.copyRecursively(sourceDir, deployDir(app.getDeployKey())))
                    .thenThrow(cause);
            BizException error = assertError(ErrorCode.INTERNAL_SERVER_ERROR,
                    () -> service.deployApp(app.getId(), loginUser));
            assertSame(cause, error.getCause());
        }
        verify(service, never()).updateById(any(App.class));
    }

    @Test
    void databaseUpdateFailure_doesNotReturnSuccess() throws IOException {
        prepareCode();
        app.setDeployKey(unusedKey());
        createdDirs.add(deployDir(app.getDeployKey()));
        doReturn(false).when(service).updateById(any(App.class));
        assertError(ErrorCode.INTERNAL_SERVER_ERROR, () -> service.deployApp(app.getId(), loginUser));
    }

    private MockMvc createMvc() {
        AppController controller = new AppController();
        ReflectionTestUtils.setField(controller, "appService", service);
        ReflectionTestUtils.setField(controller, "userService", userService);
        // standaloneSetup 不加载 AOP；这里验证方法体登录检查及服务层归属校验
        // 预览接口会校验应用存在性（pitfalls P-38），依赖同样需要手动注入，否则 getById 空指针
        StaticResourceController staticController = new StaticResourceController();
        ReflectionTestUtils.setField(staticController, "appService", service);
        return MockMvcBuilders.standaloneSetup(controller, staticController)
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    private void prepareCode() throws IOException {
        doReturn(app).when(service).getById(app.getId());
        Files.createDirectories(sourceDir.resolve("assets"));
        Files.writeString(sourceDir.resolve("index.html"), "<html>第一版</html>");
        Files.writeString(sourceDir.resolve("style.css"), "body{}");
        Files.writeString(sourceDir.resolve("assets/script.js"), "console.log('hi');");
    }

    private void stubSuccessfulUpdate() {
        doAnswer(invocation -> {
            App update = invocation.getArgument(0);
            updates.add(update);
            createdDirs.add(deployDir(update.getDeployKey()));
            return true;
        }).when(service).updateById(any(App.class));
    }

    private String unusedKey() {
        String key;
        do {
            key = RandomUtil.randomString(6);
        } while (Files.exists(deployDir(key)));
        return key;
    }

    private Path deployDir(String key) {
        return Paths.get(AppConstant.CODE_DEPLOY_ROOT_DIR, key);
    }

    private BizException assertError(ErrorCode code, Runnable action) {
        BizException error = assertThrows(BizException.class, action::run);
        assertEquals(code, error.getErrorCode());
        return error;
    }
}
