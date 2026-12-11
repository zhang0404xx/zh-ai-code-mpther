package com.zh.zhaicodempther.controller;

import com.zh.zhaicodempther.constant.AppConstant;
import com.zh.zhaicodempther.service.AppService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.HandlerMapping;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 静态资源访问接口
 * <p>
 * 用于预览 AI 生成的网站：访问 {@code /api/static/{deployKey}/**}，
 * 映射到 {@code tmp/code_output/{deployKey}/**} 下的文件，deployKey 即生成目录名（如 {@code html_123}、{@code multi_file_123}）。
 * 部署后的网站通过 {@code /api/static/deploy/{deployKey}/**} 访问，读取 {@code tmp/code_deploy/{deployKey}/**}。
 * <p>
 * 访问目录时默认返回 {@code index.html}；目录地址未以 {@code /} 结尾时 301 重定向补齐，
 * 保证页面中 {@code style.css}、{@code script.js} 等相对路径能正确解析。
 * <p>
 * 预览接口会先按目录名尾部的 appId 查库校验：应用不存在或已逻辑删除时直接返回 404，
 * 避免删除应用后 {@code tmp} 目录里的文件仍能被访问（删除只逻辑删库、不清理磁盘）。
 *
 * @author zh
 */
@Slf4j
@Tag(name = "静态资源", description = "AI 生成网站的预览与部署访问")
@RestController
@RequestMapping("/static")
public class StaticResourceController {

    /**
     * 应用查询服务，用于校验预览目录对应的应用是否仍存在。
     * <p>
     * 此处用 {@code @Autowired} 而非项目其他类的 {@code @Resource}，
     * 因为本类已导入 {@code org.springframework.core.io.Resource}，两者同名会冲突。
     */
    @Autowired
    private AppService appService;

    /**
     * 预览根目录：tmp/code_output
     */
    private static final Path PREVIEW_ROOT_DIR = Paths.get(AppConstant.CODE_OUTPUT_ROOT_DIR).toAbsolutePath().normalize();

    /**
     * 部署根目录：tmp/code_deploy
     */
    private static final Path DEPLOY_ROOT_DIR = Paths.get(AppConstant.CODE_DEPLOY_ROOT_DIR).toAbsolutePath().normalize();

    /**
     * 默认首页文件
     */
    private static final String INDEX_FILE = "index.html";

    /**
     * 访问生成网站的静态资源
     *
     * @param deployKey 生成目录名，如 html_123
     * @param request   请求，用于获取 deployKey 之后的资源路径
     * @return 文件资源；应用不存在或已删除返回 404，文件不存在返回 404，目录未以 / 结尾返回 301
     */
    @Operation(summary = "访问生成网站的静态资源")
    @GetMapping("/{deployKey}/**")
    public ResponseEntity<Resource> serveStaticResource(@PathVariable String deployKey, HttpServletRequest request) {
        if (!isAppAvailable(deployKey)) {
            log.info("预览被拒绝，应用不存在或已删除，deployKey: {}", deployKey);
            return ResponseEntity.notFound().build();
        }
        return serveResource(PREVIEW_ROOT_DIR, deployKey, "/static/" + deployKey, request);
    }

    /**
     * 校验预览目录对应的应用是否存在且未删除
     * <p>
     * deployKey 由生成端按 {@code {codeGenType}_{appId}} 拼接（如 {@code multi_file_486082676302921728}），
     * 取最后一个下划线之后的数字串作为 appId；解析不出合法 appId 时视为不可访问，不查库。
     * {@code getById} 会由 MyBatis-Flex 自动追加 {@code isDelete = 0} 条件，逻辑删除的应用查不到。
     *
     * @param deployKey 生成目录名
     * @return 应用存在且未删除返回 true
     */
    private boolean isAppAvailable(String deployKey) {
        int separatorIdx = deployKey.lastIndexOf('_');
        if (separatorIdx < 0 || separatorIdx == deployKey.length() - 1) {
            return false;
        }
        long appId;
        try {
            appId = Long.parseLong(deployKey.substring(separatorIdx + 1));
        } catch (NumberFormatException e) {
            return false;
        }
        if (appId <= 0) {
            return false;
        }
        return appService.getById(appId) != null;
    }

    /**
     * 访问部署后的网站，不影响生成目录的预览接口
     *
     * @param deployKey 六位字母数字部署标识
     * @param request 请求，用于获取资源路径
     * @return 文件资源；不存在返回 404，目录未以 / 结尾返回 301
     */
    @Operation(summary = "访问部署网站的静态资源")
    @GetMapping("/deploy/{deployKey}/**")
    public ResponseEntity<Resource> serveDeployedResource(@PathVariable String deployKey, HttpServletRequest request) {
        if (!deployKey.matches("[a-zA-Z0-9]{6}")) {
            return ResponseEntity.notFound().build();
        }
        return serveResource(DEPLOY_ROOT_DIR, deployKey, "/static/deploy/" + deployKey, request);
    }

    /**
     * 按指定根目录读取资源，预览与部署共享重定向、路径校验和类型推断逻辑
     */
    private ResponseEntity<Resource> serveResource(Path rootDir, String deployKey, String prefix, HttpServletRequest request) {
        // 取 deployKey 之后的路径，如 /static/html_123/style.css -> /style.css
        String pathWithinMapping = (String) request.getAttribute(HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE);
        String resourcePath = pathWithinMapping.length() > prefix.length() ? pathWithinMapping.substring(prefix.length()) : "";

        // 目录地址未带 /：重定向补齐，否则页面内相对路径会解析到上一级
        if (resourcePath.isEmpty()) {
            return ResponseEntity.status(HttpStatus.MOVED_PERMANENTLY)
                    .header(HttpHeaders.LOCATION, request.getRequestURI() + "/")
                    .build();
        }
        if (resourcePath.endsWith("/")) {
            resourcePath += INDEX_FILE;
        }

        // 解析并规范化路径，防止 ../ 越出预览根目录
        Path filePath = rootDir.resolve(deployKey).resolve(resourcePath.substring(1)).normalize();
        if (!filePath.startsWith(rootDir.resolve(deployKey).normalize())
                || !filePath.startsWith(rootDir)
                || !Files.isRegularFile(filePath)) {
            return ResponseEntity.notFound().build();
        }

        Resource resource = new FileSystemResource(filePath);
        return ResponseEntity.ok()
                .contentType(getContentType(filePath.getFileName().toString()))
                .body(resource);
    }

    /**
     * 按文件扩展名推断 Content-Type，文本类资源统一追加 UTF-8 编码，避免中文乱码
     */
    private MediaType getContentType(String fileName) {
        MediaType mediaType = MediaTypeFactory.getMediaType(fileName).orElse(MediaType.APPLICATION_OCTET_STREAM);
        String subtype = mediaType.getSubtype();
        if ("text".equals(mediaType.getType()) || subtype.contains("javascript") || subtype.contains("json")) {
            return new MediaType(mediaType, StandardCharsets.UTF_8);
        }
        return mediaType;
    }
}
