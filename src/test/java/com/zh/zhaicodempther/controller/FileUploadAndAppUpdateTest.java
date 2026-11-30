package com.zh.zhaicodempther.controller;

import cn.hutool.json.JSONUtil;
import com.zh.zhaicodempther.exception.BizException;
import com.zh.zhaicodempther.exception.ErrorCode;
import com.zh.zhaicodempther.exception.GlobalExceptionHandler;
import com.zh.zhaicodempther.model.entity.App;
import com.zh.zhaicodempther.model.entity.User;
import com.zh.zhaicodempther.service.AppService;
import com.zh.zhaicodempther.service.FileUploadService;
import com.zh.zhaicodempther.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 真实保存隔离图片，MockMvc 打通上传 URL → 图片访问 → 应用封面更新。
 * 不启动服务、不连接数据库；standaloneSetup 不加载 AOP，登录由方法体显式检查。
 */
@ExtendWith(MockitoExtension.class)
class FileUploadAndAppUpdateTest {

    @TempDir
    Path temporaryDirectory;
    @Mock
    UserService userService;
    @Mock
    AppService appService;

    FileUploadService storage;
    MockMvc mvc;
    User user = User.builder().id(1L).build();
    App ownedApp = App.builder().id(123L).userId(1L).build();

    @BeforeEach
    void setUp() {
        storage = new FileUploadService(temporaryDirectory.resolve("uploads").toString());
        mvc = createMvc("");
    }

    @Test
    void uploadUrl_canBeReadAndCopiedToCoverWithUpdateTime() throws Exception {
        login();
        when(appService.getById(123L)).thenReturn(ownedApp);
        when(appService.updateById(any(App.class))).thenReturn(true);
        byte[] image = imageBytes("png", 2, 2);
        String url = upload(image, "../../cover.png");
        assertTrue(url.startsWith("http://localhost:8123/api/file/images/"));
        mvc.perform(get(URI.create(url).getPath()).contextPath("/api"))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes(image));
        String time = "2026-11-30T12:00:00";
        mvc.perform(put("/api/app/update").contextPath("/api").contentType(MediaType.APPLICATION_JSON)
                        .content(JSONUtil.toJsonStr(Map.of("id", "123", "appName", "新应用", "cover", url, "updateTime", time))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(true));
        App update = capturedUpdate();
        assertEquals(url, update.getCover());
        assertEquals("新应用", update.getAppName());
        assertEquals(LocalDateTime.parse(time), update.getUpdateTime());
        assertNotNull(update.getEditTime());
        assertNull(update.getUserId());
    }

    @Test
    void jpeg_usesActualFormatNotClientFilenameOrContentType() throws Exception {
        login();
        byte[] image = imageBytes("jpeg", 2, 2);
        String url = upload(image, "pretend.png");
        assertTrue(url.endsWith(".jpg"));
        mvc.perform(get(URI.create(url).getPath()).contextPath("/api"))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(content().bytes(image));
    }

    @Test
    void sameOriginalName_doesNotOverwrite() throws Exception {
        login();
        byte[] image = imageBytes("png", 1, 1);
        String first = upload(image, "cover.png");
        String second = upload(image, "cover.png");
        assertNotEquals(first, second);
        assertNotNull(storage.getImage(Path.of(URI.create(first).getPath()).getFileName().toString()));
        assertNotNull(storage.getImage(Path.of(URI.create(second).getPath()).getFileName().toString()));
    }

    @Test
    void missingFile_returnsParameterError() throws Exception {
        mvc.perform(multipart("/api/file/upload").contextPath("/api"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40000));
        verifyNoInteractions(userService);
    }

    @Test
    void emptyFile_rejected() throws Exception {
        login();
        assertRejected(new byte[0], "empty.png");
    }

    @Test
    void fakeImage_rejectedEvenWithPngFilenameAndMime() throws Exception {
        login();
        assertRejected("<html><script>alert(1)</script></html>".getBytes(), "fake.png");
    }

    @Test
    void gif_rejected() throws Exception {
        login();
        assertRejected(imageBytes("gif", 1, 1), "image.gif");
    }

    @Test
    void truncatedImage_rejected() throws Exception {
        login();
        assertRejected(Arrays.copyOf(imageBytes("png", 1, 1), 20), "broken.png");
    }

    @Test
    void oversizedImage_rejectedBeforeDecodeOrWrite() throws Exception {
        login();
        assertRejected(new byte[(int) FileUploadService.MAX_IMAGE_SIZE + 1], "large.png");
    }

    @Test
    void excessiveDimensions_rejectedBeforeDecodeOrWrite() throws Exception {
        login();
        assertRejected(imageBytes("png", 8193, 1), "wide.png");
    }

    @Test
    void uploadWithoutLogin_doesNotCreateFiles() throws Exception {
        when(userService.getLoginUser(any(HttpServletRequest.class)))
                .thenThrow(new BizException(ErrorCode.UNAUTHORIZED, "用户未登录"));
        mvc.perform(multipart("/api/file/upload").contextPath("/api")
                        .file(new MockMultipartFile("file", "cover.png", "image/png", imageBytes("png", 1, 1))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40100));
        assertFalse(Files.exists(temporaryDirectory.resolve("uploads")));
    }

    @Test
    void missingOrIllegalImagePath_isNotFoundWithoutLogin() throws Exception {
        for (String filename : new String[]{"a".repeat(32) + ".png", "pom.xml", "bad.svg"}) {
            mvc.perform(get("/api/file/images/" + filename).contextPath("/api"))
                    .andExpect(status().isNotFound());
        }
        assertNull(storage.getImage("../pom.xml"));
        assertNull(storage.getImage("..\\pom.xml"));
        verifyNoInteractions(userService);
    }

    @Test
    void configuredPublicBaseUrl_isUsed() throws Exception {
        login();
        mvc = createMvc("https://images.example.com/api///");
        assertTrue(upload(imageBytes("png", 1, 1), "cover.png")
                .startsWith("https://images.example.com/api/file/images/"));
    }

    @Test
    void coverOnly_keepsNameAndDefaultsUpdateTime() throws Exception {
        login();
        when(appService.getById(123L)).thenReturn(ownedApp);
        when(appService.updateById(any(App.class))).thenReturn(true);
        LocalDateTime before = LocalDateTime.now();
        update("{\"id\":123,\"cover\":\"https://example.com/cover.png\"}");
        App app = capturedUpdate();
        assertNull(app.getAppName());
        assertEquals("https://example.com/cover.png", app.getCover());
        assertFalse(app.getUpdateTime().isBefore(before));
        assertEquals(app.getEditTime(), app.getUpdateTime());
    }

    @Test
    void legacyNameUpdate_keepsCover() throws Exception {
        login();
        when(appService.getById(123L)).thenReturn(ownedApp);
        when(appService.updateById(any(App.class))).thenReturn(true);
        update("{\"id\":123,\"appName\":\"新名称\"}");
        assertNull(capturedUpdate().getCover());
    }

    @Test
    void emptyCover_canClearExistingCover() throws Exception {
        login();
        when(appService.getById(123L)).thenReturn(ownedApp);
        when(appService.updateById(any(App.class))).thenReturn(true);
        update("{\"id\":123,\"cover\":\"\"}");
        assertEquals("", capturedUpdate().getCover());
    }

    @Test
    void invalidUpdateRequests_doNotQueryOrUpdate() throws Exception {
        for (String body : new String[]{"{}", "{\"id\":0,\"cover\":\"x\"}", "{\"id\":123}",
                "{\"id\":123,\"appName\":\" \"}", "{\"id\":123,\"updateTime\":\"invalid\"}",
                JSONUtil.toJsonStr(Map.of("id", 123, "cover", "a".repeat(513)))}) {
            mvc.perform(put("/api/app/update").contextPath("/api").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40000));
        }
        verifyNoInteractions(appService, userService);
    }

    @Test
    void missingAppOrOtherOwner_doesNotUpdate() throws Exception {
        login();
        when(appService.getById(123L)).thenReturn(null, App.builder().id(123L).userId(2L).build());
        for (int code : new int[]{10001, 40300}) {
            mvc.perform(put("/api/app/update").contextPath("/api").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"id\":123,\"cover\":\"https://example.com/a.png\"}"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(code));
        }
        verify(appService, never()).updateById(any(App.class));
    }

    @Test
    void updateFailure_doesNotReturnSuccess() throws Exception {
        login();
        when(appService.getById(123L)).thenReturn(ownedApp);
        when(appService.updateById(any(App.class))).thenReturn(false);
        mvc.perform(put("/api/app/update").contextPath("/api").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":123,\"cover\":\"\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(50000));
    }

    @Test
    void containerSizeError_hasUnifiedResponse() {
        var response = new GlobalExceptionHandler().handleUploadSizeExceeded(new MaxUploadSizeExceededException(5 * 1024 * 1024));
        assertEquals(400, response.getStatusCode().value());
        assertEquals(40000, response.getBody().code());
    }

    private MockMvc createMvc(String baseUrl) {
        AppController appController = new AppController();
        ReflectionTestUtils.setField(appController, "appService", appService);
        ReflectionTestUtils.setField(appController, "userService", userService);
        return MockMvcBuilders.standaloneSetup(new FileController(storage, userService, baseUrl), appController)
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    private void login() {
        when(userService.getLoginUser(any(HttpServletRequest.class))).thenReturn(user);
    }

    private String upload(byte[] bytes, String filename) throws Exception {
        String body = mvc.perform(multipart("/api/file/upload").contextPath("/api")
                        .file(new MockMultipartFile("file", filename, "image/png", bytes))
                        .with(request -> { request.setServerPort(8123); return request; }))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse().getContentAsString();
        return JSONUtil.parseObj(body).getStr("data");
    }

    private void assertRejected(byte[] bytes, String filename) throws Exception {
        mvc.perform(multipart("/api/file/upload").contextPath("/api")
                        .file(new MockMultipartFile("file", filename, "image/png", bytes)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40000));
        assertFalse(Files.exists(temporaryDirectory.resolve("uploads")));
    }

    private void update(String body) throws Exception {
        mvc.perform(put("/api/app/update").contextPath("/api").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(true));
    }

    private App capturedUpdate() {
        ArgumentCaptor<App> capture = ArgumentCaptor.forClass(App.class);
        verify(appService).updateById(capture.capture());
        return capture.getValue();
    }

    private byte[] imageBytes(String format, int width, int height) throws Exception {
        var output = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, output));
        return output.toByteArray();
    }
}
