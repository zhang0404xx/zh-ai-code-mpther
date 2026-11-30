package com.zh.zhaicodempther.service;

import com.zh.zhaicodempther.exception.BizException;
import com.zh.zhaicodempther.exception.ErrorCode;
import com.zh.zhaicodempther.exception.ThrowUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Iterator;
import java.util.Locale;
import java.util.UUID;

/**
 * 图片本地存储：只接收真实 PNG / JPEG，使用随机文件名隔离客户端路径。
 */
@Service
public class FileUploadService {

    public static final long MAX_IMAGE_SIZE = 5 * 1024 * 1024;
    private static final long MAX_IMAGE_PIXELS = 20_000_000;
    private final Path uploadDirectory;

    public FileUploadService(@Value("${zh.upload.directory:./tmp/uploads}") String directory) {
        this.uploadDirectory = Path.of(directory).toAbsolutePath().normalize();
    }

    /**
     * 校验并保存图片，返回由服务端生成的文件名。
     */
    public String uploadImage(MultipartFile file) {
        ThrowUtils.throwIf(file == null || file.isEmpty(), ErrorCode.BAD_REQUEST, "上传图片不能为空");
        ThrowUtils.throwIf(file.getSize() > MAX_IMAGE_SIZE, ErrorCode.BAD_REQUEST, "图片大小不能超过 5MB");
        byte[] bytes;
        try (var input = file.getInputStream()) {
            // 同时限制实际读取量，不仅信任客户端声明的大小。
            bytes = input.readNBytes((int) MAX_IMAGE_SIZE + 1);
        } catch (IOException e) {
            throw new BizException(ErrorCode.INTERNAL_SERVER_ERROR, "读取上传图片失败", e);
        }
        ThrowUtils.throwIf(bytes.length == 0, ErrorCode.BAD_REQUEST, "上传图片不能为空");
        ThrowUtils.throwIf(bytes.length > MAX_IMAGE_SIZE, ErrorCode.BAD_REQUEST, "图片大小不能超过 5MB");
        String extension = validateImage(bytes);
        String filename = UUID.randomUUID().toString().replace("-", "") + "." + extension;
        try {
            Files.createDirectories(uploadDirectory);
            // 原始文件名不参与路径拼接，CREATE_NEW 保证不会覆盖已有文件。
            Files.write(uploadDirectory.resolve(filename), bytes, StandardOpenOption.CREATE_NEW);
        } catch (IOException e) {
            throw new BizException(ErrorCode.INTERNAL_SERVER_ERROR, "保存图片失败", e);
        }
        return filename;
    }

    /**
     * 只允许访问本服务生成的图片文件；非法路径、符号链接或不存在的文件均视为不存在。
     */
    public Resource getImage(String filename) {
        if (filename == null || !filename.matches("[a-f0-9]{32}\\.(png|jpg)")) {
            return null;
        }
        Path file = uploadDirectory.resolve(filename);
        return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) ? new FileSystemResource(file) : null;
    }

    private String validateImage(byte[] bytes) {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            ThrowUtils.throwIf(!readers.hasNext(), ErrorCode.BAD_REQUEST, "仅支持真实的 PNG、JPEG 图片");
            ImageReader reader = readers.next();
            try {
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                ThrowUtils.throwIf(!format.equals("png") && !format.equals("jpeg"),
                        ErrorCode.BAD_REQUEST, "仅支持 PNG、JPEG 图片");
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                ThrowUtils.throwIf(width <= 0 || height <= 0 || width > 8192 || height > 8192
                                || (long) width * height > MAX_IMAGE_PIXELS,
                        ErrorCode.BAD_REQUEST, "图片尺寸过大，宽高不能超过 8192，像素总数不能超过 2000 万");
                ThrowUtils.throwIf(reader.read(0) == null, ErrorCode.BAD_REQUEST, "图片内容无效");
                return format.equals("jpeg") ? "jpg" : "png";
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "图片内容无效或已损坏", e);
        }
    }
}
