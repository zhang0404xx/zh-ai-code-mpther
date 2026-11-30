package com.zh.zhaicodempther.controller;

import com.zh.zhaicodempther.annotation.AuthCheck;
import com.zh.zhaicodempther.common.Result;
import com.zh.zhaicodempther.exception.ErrorCode;
import com.zh.zhaicodempther.exception.ThrowUtils;
import com.zh.zhaicodempther.service.FileUploadService;
import com.zh.zhaicodempther.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * 图片上传及公开访问，上传返回的 URL 可直接用作应用 cover。
 */
@RestController
@RequestMapping("/file")
public class FileController {

    private final FileUploadService fileUploadService;
    private final UserService userService;
    private final String baseUrl;

    public FileController(FileUploadService fileUploadService, UserService userService,
                          @Value("${zh.upload.base-url:}") String baseUrl) {
        this.fileUploadService = fileUploadService;
        this.userService = userService;
        this.baseUrl = baseUrl.trim().replaceAll("/+$", "");
    }

    @Operation(summary = "上传应用封面图片", description = "登录后上传 PNG / JPEG，最大 5MB；返回 data 即完整图片 URL")
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @AuthCheck
    public Result<String> uploadImage(@RequestParam("file") MultipartFile file, HttpServletRequest request) {
        userService.getLoginUser(request);
        // 默认从本次请求生成域名、端口和 context-path；反向代理环境可配置公网访问前缀。
        String prefix = baseUrl.isEmpty()
                ? ServletUriComponentsBuilder.fromRequest(request).replacePath(request.getContextPath())
                    .replaceQuery(null).build().toUriString()
                : baseUrl;
        ThrowUtils.throwIf(prefix.length() + "/file/images/".length() + 36 > 512,
                ErrorCode.BAD_REQUEST, "图片访问地址过长");
        String filename = fileUploadService.uploadImage(file);
        return Result.ok(prefix + "/file/images/" + filename);
    }

    @Operation(summary = "访问已上传图片", description = "公开访问，图片链接可用于应用封面")
    @GetMapping("/images/{filename}")
    public ResponseEntity<Resource> getImage(@PathVariable String filename) {
        Resource image = fileUploadService.getImage(filename);
        if (image == null) {
            return ResponseEntity.notFound().build();
        }
        MediaType type = filename.endsWith(".png") ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG;
        return ResponseEntity.ok().contentType(type).header("X-Content-Type-Options", "nosniff").body(image);
    }
}
