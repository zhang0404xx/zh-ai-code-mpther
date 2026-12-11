package com.zh.zhaicodempther.core.parser;

import com.zh.zhaicodempther.ai.model.HtmlCodeResult;
import com.zh.zhaicodempther.ai.model.MultiFileCodeResult;
import com.zh.zhaicodempther.core.handler.HtmlCodeHandler;
import com.zh.zhaicodempther.core.handler.MultiFileCodeHandler;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * 代码解析单元测试：验证围栏变体兼容、截断兜底与诊断信息
 */
class CodeParserTest {

    private final MultiFileCodeHandler multiFileHandler = new MultiFileCodeHandler();

    private final HtmlCodeHandler htmlHandler = new HtmlCodeHandler();

    @Test
    void multiFile_fenceWithSpaceAndAttributes_parsedAsUsual() {
        String content = "``` html title=\"index.html\"\n<html>首页</html>\n```\n"
                + "``` css\nbody{color:red}\n```\n"
                + "```JS\nlet a = 1;\n```";

        MultiFileCodeResult result = multiFileHandler.parseCode(content);

        Assertions.assertEquals("<html>首页</html>", result.getHtmlCode());
        Assertions.assertEquals("body{color:red}", result.getCssCode());
        Assertions.assertEquals("let a = 1;", result.getJsCode());
    }

    @Test
    void multiFile_crlfFence_parsedAsUsual() {
        MultiFileCodeResult result = multiFileHandler.parseCode("说明\r\n```html\r\n<html>CRLF</html>\r\n```\r\n");

        Assertions.assertEquals("<html>CRLF</html>", result.getHtmlCode());
    }

    @Test
    void multiFile_unclosedHtmlFence_takesRestOfContent() {
        // 输出被 max-tokens 截断：没有结束围栏
        MultiFileCodeResult result = multiFileHandler.parseCode("```html\n<html>被截断的页面");

        Assertions.assertEquals("<html>被截断的页面", result.getHtmlCode());
    }

    @Test
    void multiFile_onlyCssBlock_htmlMissingButDiagnosticsExplainWhy() {
        String content = "只调整了样式：\n```css\nbody{color:red}\n```";
        MultiFileCodeResult result = multiFileHandler.parseCode(content);

        Assertions.assertNull(result.getHtmlCode(), "没有 html 块时不应把 css 当成 html");
        Assertions.assertEquals("body{color:red}", result.getCssCode());

        String diagnostics = multiFileHandler.describeCodeBlocks(content);
        Assertions.assertTrue(diagnostics.contains("长度=" + content.length()), diagnostics);
        Assertions.assertTrue(diagnostics.contains("html=缺失"), diagnostics);
        Assertions.assertTrue(diagnostics.contains("css=完整"), diagnostics);
    }

    @Test
    void multiFile_diagnosticsDistinguishTruncationFromMissingBlock() {
        String diagnostics = multiFileHandler.describeCodeBlocks("```html\n<html>");

        Assertions.assertTrue(diagnostics.contains("html=未闭合(疑似截断)"), diagnostics);
    }

    @Test
    void html_fenceWithSpace_parsedAsCodeBlock() {
        HtmlCodeResult result = htmlHandler.parseCode("``` html\n<html>登录页</html>\n```");

        Assertions.assertEquals("<html>登录页</html>", result.getHtmlCode());
    }

    @Test
    void html_unclosedFence_takesRestOfContent() {
        HtmlCodeResult result = htmlHandler.parseCode("说明\n```html\n<html>截断");

        Assertions.assertEquals("<html>截断", result.getHtmlCode());
    }

    @Test
    void html_noFence_keepsWholeContent() {
        HtmlCodeResult result = htmlHandler.parseCode("<html>直接输出</html>");

        Assertions.assertEquals("<html>直接输出</html>", result.getHtmlCode());
    }
}
