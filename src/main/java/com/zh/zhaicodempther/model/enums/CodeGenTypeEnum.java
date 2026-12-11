package com.zh.zhaicodempther.model.enums;

import cn.hutool.core.util.ObjUtil;
import lombok.Getter;

/**
 * 代码生成类型枚举
 * <p>
 * 每个类型自带 {@link OutputMode}，门面按它分派落盘方式：新增一种生成类型只要在此加一行并选定模式，
 * 不需要到调用方（AppServiceImpl）维护「支持哪些类型」的清单——那里的 switch 对枚举穷尽，漏分支直接编译失败。
 */
@Getter
public enum CodeGenTypeEnum {

    HTML("原生 HTML 模式", "html", OutputMode.PARSER),
    MULTI_FILE("原生多文件模式", "multi_file", OutputMode.PARSER),
    VUE_PROJECT("Vue 工程模式", "vue_project", OutputMode.TOOL);

    private final String text;
    private final String value;

    /**
     * 产物落盘方式，决定门面在流结束后走「解析 + 保存」还是「校验工具写入结果」
     */
    private final OutputMode mode;

    CodeGenTypeEnum(String text, String value, OutputMode mode) {
        this.text = text;
        this.value = value;
        this.mode = mode;
    }

    /**
     * 代码产物如何落盘
     */
    public enum OutputMode {

        /**
         * 模型把代码写在回复文本里，后端解析 Markdown 代码块后再落盘（HTML / 多文件）
         */
        PARSER,

        /**
         * 模型通过 CodeFileWriteTool 的 writeCodeFile 直接写盘，后端不解析文本，只校验目录是否真有产物
         */
        TOOL
    }

    /**
     * 根据 value 获取枚举
     *
     * @param value 枚举值的value
     * @return 枚举值
     */
    public static CodeGenTypeEnum getEnumByValue(String value) {
        if (ObjUtil.isEmpty(value)) {
            return null;
        }
        for (CodeGenTypeEnum anEnum : CodeGenTypeEnum.values()) {
            if (anEnum.value.equals(value)) {
                return anEnum;
            }
        }
        return null;
    }
}