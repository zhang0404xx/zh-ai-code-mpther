package com.zh.zhaicodempther.core.parser;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @Author: zhaohuan
 * @Date: 2023/3/23 16:34
 * @Description: 代码解析器策略接口，把流式输出拼接后的 Markdown 文本解析为结构化结果
 * @Version: 1.0
 */
public interface CodeParser<T> {

    /**
     * html 代码块（兼容 ```` ``` html ````、```` ```html title="x" ```` 等围栏写法）
     */
    Pattern HTML_CODE_PATTERN = closedBlock("html");

    /**
     * html 未闭合代码块：模型输出被 max-tokens 截断时没有结束围栏，用它兜底
     */
    Pattern HTML_UNCLOSED_PATTERN = unclosedBlock("html");

    /**
     * css 代码块
     */
    Pattern CSS_CODE_PATTERN = closedBlock("css");

    /**
     * css 未闭合代码块（截断兜底）
     */
    Pattern CSS_UNCLOSED_PATTERN = unclosedBlock("css");

    /**
     * js 代码块（兼容 js / javascript）
     */
    Pattern JS_CODE_PATTERN = closedBlock("js|javascript");

    /**
     * js 未闭合代码块（截断兜底）
     */
    Pattern JS_UNCLOSED_PATTERN = unclosedBlock("js|javascript");

    /**
     * 任意代码块，用于剥离代码后提取描述
     */
    Pattern ANY_CODE_BLOCK_PATTERN = Pattern.compile("```[\\s\\S]*?```");

    /**
     * 解析代码
     *
     * @param codeContent 模型输出的原始文本
     * @return 结构化结果
     */
    T parseCode(String codeContent);

    /**
     * 提取第一个完整代码块；找不到闭合围栏但存在起始围栏（输出被截断）时，取起始围栏之后的内容
     */
    default String extractCode(String content, Pattern closedPattern, Pattern unclosedPattern) {
        if (content == null) {
            return null;
        }
        Matcher matcher = closedPattern.matcher(content);
        if (matcher.find()) {
            return matcher.group(1).trim();
        }
        Matcher unclosedMatcher = unclosedPattern.matcher(content);
        return unclosedMatcher.find() ? unclosedMatcher.group(1).trim() : null;
    }

    /**
     * 剥离所有代码块后剩余的说明文字
     */
    default String extractDescription(String content) {
        return ANY_CODE_BLOCK_PATTERN.matcher(content).replaceAll("").trim();
    }

    /**
     * 诊断信息：回复长度与各代码块的命中状态，用于区分「只改了局部」和「输出被截断」
     */
    default String describeCodeBlocks(String content) {
        if (content == null) {
            return "回复为空";
        }
        return "长度=" + content.length()
                + "，html=" + blockState(content, HTML_CODE_PATTERN, HTML_UNCLOSED_PATTERN)
                + "，css=" + blockState(content, CSS_CODE_PATTERN, CSS_UNCLOSED_PATTERN)
                + "，js=" + blockState(content, JS_CODE_PATTERN, JS_UNCLOSED_PATTERN);
    }

    /**
     * 完整围栏匹配：语言标识后可跟空格或附加属性，语言标识必须独立成词（避免 html5 之类的误命中）
     */
    private static Pattern closedBlock(String language) {
        return Pattern.compile("```[ \\t]*(?:" + language + ")\\b[^\\n]*\\r?\\n([\\s\\S]*?)```", Pattern.CASE_INSENSITIVE);
    }

    /**
     * 未闭合围栏匹配：只有起始围栏时一直取到文本末尾
     */
    private static Pattern unclosedBlock(String language) {
        return Pattern.compile("```[ \\t]*(?:" + language + ")\\b[^\\n]*\\r?\\n([\\s\\S]*)$", Pattern.CASE_INSENSITIVE);
    }

    /**
     * 单个代码块的状态：完整 / 未闭合(疑似截断) / 缺失
     */
    private static String blockState(String content, Pattern closedPattern, Pattern unclosedPattern) {
        if (closedPattern.matcher(content).find()) {
            return "完整";
        }
        return unclosedPattern.matcher(content).find() ? "未闭合(疑似截断)" : "缺失";
    }
}
