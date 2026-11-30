package com.zh.zhaicodempther.model.dto.app;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 应用更新请求（用户），支持修改应用名称、封面及更新时间
 */
@Data
public class AppUpdateRequest implements Serializable {

    /**
     * id
     */
    private Long id;

    /**
     * 应用名称
     */
    private String appName;

    /**
     * 应用封面 URL，直接填入图片上传接口返回的 data；null 不修改，空字符串清除封面。
     */
    private String cover;

    /**
     * 更新时间（ISO 8601，例如 2026-11-30T12:00:00），未传时由服务端使用当前时间。
     */
    private LocalDateTime updateTime;

    private static final long serialVersionUID = 1L;
}
