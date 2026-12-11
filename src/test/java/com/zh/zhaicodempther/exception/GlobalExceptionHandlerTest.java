package com.zh.zhaicodempther.exception;

import com.zh.zhaicodempther.common.Result;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * 全局异常处理单元测试：SSE 响应下不再强行写 JSON，避免二次异常
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void committedEventStreamResponse_skipsJsonBody() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setContentType(MediaType.TEXT_EVENT_STREAM_VALUE);
        response.setCommitted(true);

        ResponseEntity<Result<Void>> entity = handler.handleException(new IllegalStateException("模型中断"), response);

        Assertions.assertNull(entity, "已提交的 SSE 响应不应再写 JSON 错误体");
    }

    @Test
    void uncommittedEventStreamResponse_setsStatusWithoutBody() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setContentType(MediaType.TEXT_EVENT_STREAM_VALUE);

        ResponseEntity<Result<Void>> entity = handler.handleException(new IllegalStateException("模型中断"), response);

        Assertions.assertNull(entity);
        Assertions.assertEquals(500, response.getStatus(), "未提交时应把状态码置为 500，仅省略响应体");
    }

    @Test
    void jsonResponse_stillReturnsUnifiedResult() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        ResponseEntity<Result<Void>> entity = handler.handleException(new IllegalStateException("boom"), response);

        Assertions.assertNotNull(entity);
        Assertions.assertNotNull(entity.getBody());
        Assertions.assertEquals(ErrorCode.INTERNAL_SERVER_ERROR.getCode(), entity.getBody().code());
        Assertions.assertEquals(MediaType.APPLICATION_JSON, entity.getHeaders().getContentType());
    }
}
