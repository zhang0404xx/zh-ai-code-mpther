package com.zh.zhaicodempther.controller;

import com.zh.zhaicodempther.exception.BizException;
import com.zh.zhaicodempther.exception.ErrorCode;
import com.zh.zhaicodempther.model.entity.User;
import com.zh.zhaicodempther.service.AppService;
import com.zh.zhaicodempther.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.codec.ServerSentEvent;
import reactor.core.publisher.Flux;

import java.util.List;

/**
 * SSE 生成接口单元测试：验证流内异常转成 error 事件、正常流仍以 done 结束
 */
@ExtendWith(MockitoExtension.class)
class AppControllerStreamErrorTest {

    private static final Long APP_ID = 900001L;

    private static final String PROMPT = "做个登录页";

    @Mock
    private AppService appService;

    @Mock
    private UserService userService;

    @InjectMocks
    private AppController appController;

    @Test
    void bizErrorInStream_emitsErrorEventWithReason() {
        List<ServerSentEvent<String>> events = collect(Flux.error(
                new BizException(ErrorCode.BUSINESS_ERROR, "本轮回复中没有完整的 html 代码块")));

        Assertions.assertEquals(1, events.size(), "错误应只产生一个 error 事件，且不再追加 done");
        Assertions.assertEquals("error", events.get(0).event());
        Assertions.assertTrue(events.get(0).data().contains("html 代码块"), events.get(0).data());
    }

    @Test
    void unexpectedErrorInStream_emitsGenericMessageWithoutLeakingDetail() {
        List<ServerSentEvent<String>> events = collect(
                Flux.error(new IllegalStateException("secret-token=abc")));

        Assertions.assertEquals(1, events.size());
        Assertions.assertEquals("error", events.get(0).event());
        Assertions.assertTrue(events.get(0).data().contains("生成中断"), events.get(0).data());
        Assertions.assertFalse(events.get(0).data().contains("secret-token"), "第三方异常细节不应透给前端");
    }

    @Test
    void normalStream_keepsDoneEventAtEnd() {
        List<ServerSentEvent<String>> events = collect(Flux.just("片段"));

        Assertions.assertEquals(2, events.size());
        Assertions.assertNull(events.get(0).event(), "普通片段不携带 event 名");
        Assertions.assertEquals("{\"d\":\"片段\"}", events.get(0).data());
        Assertions.assertEquals("done", events.get(1).event());
    }

    private List<ServerSentEvent<String>> collect(Flux<String> contentFlux) {
        // 控制器只把登录用户透传给 AppService，不读字段，因此用空 mock 即可
        User loginUser = Mockito.mock(User.class);
        Mockito.when(userService.getLoginUser(Mockito.any(HttpServletRequest.class))).thenReturn(loginUser);
        Mockito.when(appService.chatToGenCode(Mockito.eq(APP_ID), Mockito.eq(PROMPT), Mockito.same(loginUser)))
                .thenReturn(contentFlux);
        return appController.chatToGenCode(APP_ID, PROMPT, Mockito.mock(HttpServletRequest.class))
                .collectList()
                .block();
    }
}
