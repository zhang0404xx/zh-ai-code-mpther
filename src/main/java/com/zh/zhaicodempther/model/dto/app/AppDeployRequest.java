package com.zh.zhaicodempther.model.dto.app;

import lombok.Data;

import java.io.Serializable;

/**
 * 应用部署请求
 */
@Data
public class AppDeployRequest implements Serializable {

    /**
     * 待部署的应用 ID，必须为正数
     */
    private Long appId;

    private static final long serialVersionUID = 1L;
}
