package com.zh.zhaicodempther.model.dto.app;

import lombok.Data;

import java.io.Serializable;

/**
 * 应用创建请求
 */
@Data
public class AppAddRequest implements Serializable {

    /**
     * 应用初始化的 prompt（必填）
     */
    private String initPrompt;

    /**
     * 代码生成类型（选填）：html / multi_file / vue_project，不传默认 multi_file
     */
    private String codeGenType;

    private static final long serialVersionUID = 1L;
}
