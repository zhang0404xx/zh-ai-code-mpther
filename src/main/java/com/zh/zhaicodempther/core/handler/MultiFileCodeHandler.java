package com.zh.zhaicodempther.core.handler;

import cn.hutool.core.util.StrUtil;
import com.zh.zhaicodempther.ai.model.MultiFileCodeResult;
import com.zh.zhaicodempther.core.parser.CodeParser;
import com.zh.zhaicodempther.core.saver.CodeFileSaverTemplate;
import com.zh.zhaicodempther.exception.ErrorCode;
import com.zh.zhaicodempther.exception.ThrowUtils;
import com.zh.zhaicodempther.model.enums.CodeGenTypeEnum;
import lombok.extern.slf4j.Slf4j;

/**
 * @Author: zhaohuan
 * @Date: 2023/3/23 16:34
 * @Description: 多文件代码处理器，负责解析与保存（写出 index.html / style.css / script.js）
 * @Version: 1.0
 */
@Slf4j
public class MultiFileCodeHandler extends CodeFileSaverTemplate<MultiFileCodeResult> implements CodeParser<MultiFileCodeResult> {

    /**
     * 解析多文件代码（html / css / js），缺失的代码块对应字段为 null；
     * 没有闭合围栏但存在起始围栏时按截断处理，取起始围栏之后的内容
     */
    @Override
    public MultiFileCodeResult parseCode(String codeContent) {
        MultiFileCodeResult result = new MultiFileCodeResult();
        result.setHtmlCode(extractCode(codeContent, HTML_CODE_PATTERN, HTML_UNCLOSED_PATTERN));
        result.setCssCode(extractCode(codeContent, CSS_CODE_PATTERN, CSS_UNCLOSED_PATTERN));
        result.setJsCode(extractCode(codeContent, JS_CODE_PATTERN, JS_UNCLOSED_PATTERN));
        result.setDescription(extractDescription(codeContent));
        if (StrUtil.isBlank(result.getHtmlCode())) {
            // 增量修改只回局部片段、或输出被 max-tokens 截断时都会走到这里，带上长度与块命中情况便于区分
            log.warn("多文件解析未命中 html 代码块，{}", describeCodeBlocks(codeContent));
        }
        return result;
    }

    /**
     * html 代码为空时不落盘，避免三个文件被整体清空；css / js 缺失仍写空文件
     */
    @Override
    protected void validateInput(MultiFileCodeResult result) {
        super.validateInput(result);
        ThrowUtils.throwIf(StrUtil.isBlank(result.getHtmlCode()), ErrorCode.BUSINESS_ERROR,
                "本轮回复中没有完整的 html 代码块，已有文件未被覆盖；请重试或要求返回完整的 html + css + js 代码块");
    }

    @Override
    protected CodeGenTypeEnum getCodeType() {
        return CodeGenTypeEnum.MULTI_FILE;
    }

    @Override
    protected void saveFiles(MultiFileCodeResult result, String baseDirPath) {
        writeToFile(baseDirPath, "index.html", result.getHtmlCode());
        writeToFile(baseDirPath, "style.css", result.getCssCode());
        writeToFile(baseDirPath, "script.js", result.getJsCode());
    }
}
