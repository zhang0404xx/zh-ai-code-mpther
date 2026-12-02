package com.zh.zhaicodempther.controller;

import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.zh.zhaicodempther.aop.AuthCheckAspect;
import com.zh.zhaicodempther.exception.BizException;
import com.zh.zhaicodempther.exception.ErrorCode;
import com.zh.zhaicodempther.exception.GlobalExceptionHandler;
import com.zh.zhaicodempther.mapper.AppMapper;
import com.zh.zhaicodempther.model.entity.App;
import com.zh.zhaicodempther.model.entity.ChatHistory;
import com.zh.zhaicodempther.model.entity.User;
import com.zh.zhaicodempther.service.AppService;
import com.zh.zhaicodempther.service.UserService;
import com.zh.zhaicodempther.service.impl.ChatHistoryServiceImpl;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** MockMvc 加真实权限切面；数据库模拟，不启动服务或调用模型。 */
@ExtendWith(MockitoExtension.class)
class ChatHistoryControllerTest {

    @Spy
    private ChatHistoryServiceImpl historyService = new ChatHistoryServiceImpl();

    @Mock
    private UserService userService;
    @Mock
    private AppService appService;
    @Mock
    private AppMapper appMapper;

    private MockMvc mvc;
    private final User user = User.builder().id(1L).userRole("user").build();
    private final App app = App.builder().id(100L).userId(1L).build();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(historyService, "appMapper", appMapper);
        ChatHistoryController historyController = new ChatHistoryController();
        ReflectionTestUtils.setField(historyController, "chatHistoryService", historyService);
        ReflectionTestUtils.setField(historyController, "userService", userService);
        AppController appController = new AppController();
        ReflectionTestUtils.setField(appController, "appService", appService);
        ReflectionTestUtils.setField(appController, "userService", userService);
        mvc = MockMvcBuilders.standaloneSetup(proxy(historyController), proxy(appController))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void anonymous_cannotReadEitherEndpoint() throws Exception {
        when(userService.getLoginUser(any(HttpServletRequest.class)))
                .thenThrow(new BizException(ErrorCode.UNAUTHORIZED));
        for (String path : new String[]{"/chatHistory/app/list/page/vo?appId=100", "/chatHistory/admin/list/page/vo"}) {
            mvc.perform(get(path)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(40100));
        }
        verifyNoInteractions(appMapper);
        verify(historyService, never()).list(any(QueryWrapper.class));
    }

    @Test
    void owner_loadsHistoryWithoutInternalFields() throws Exception {
        login();
        when(appMapper.selectOneById(100L)).thenReturn(app);
        doReturn(List.of(history())).when(historyService).list(any(QueryWrapper.class));
        mvc.perform(get("/chatHistory/app/list/page/vo").param("appId", "100"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.list[0].messageType").value("ai_error"))
                .andExpect(jsonPath("$.data.list[0].appId").value(100))
                .andExpect(jsonPath("$.data.list[0].isDelete").doesNotExist())
                .andExpect(jsonPath("$.data.list[0].updateTime").doesNotExist())
                .andExpect(jsonPath("$.data.hasMore").value(false))
                .andExpect(jsonPath("$.data.nextCursor").isEmpty());
    }

    @Test
    void otherUser_cannotReadAppOrAdminHistory() throws Exception {
        login();
        user.setId(2L);
        when(appMapper.selectOneById(100L)).thenReturn(app);
        mvc.perform(get("/chatHistory/app/list/page/vo").param("appId", "100"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40300));
        mvc.perform(get("/chatHistory/admin/list/page/vo"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40300));
        verify(historyService, never()).list(any(QueryWrapper.class));
        verify(historyService, never()).page(any(Page.class), any(QueryWrapper.class));
    }

    @Test
    void admin_pagesAllAppsWithDefaultPageSize() throws Exception {
        login();
        user.setUserRole("admin");
        Page<ChatHistory> page = Page.of(1, 10);
        page.setTotalRow(1);
        page.setRecords(List.of(history()));
        doReturn(page).when(historyService).page(any(Page.class), any(QueryWrapper.class));
        mvc.perform(get("/chatHistory/admin/list/page/vo").param("messageType", "ai_error")
                        .param("startTime", "2026-12-01T00:00:00"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.pageNum").value(1))
                .andExpect(jsonPath("$.data.pageSize").value(10))
                .andExpect(jsonPath("$.data.list[0].messageType").value("ai_error"));
    }

    @Test
    void invalidQuery_returnsUnifiedError() throws Exception {
        login();
        for (String id : new String[]{"", "0", "-1", "abc"}) {
            mvc.perform(get("/chatHistory/app/list/page/vo").param("appId", id))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40000));
        }
        user.setUserRole("admin");
        mvc.perform(get("/chatHistory/admin/list/page/vo").param("messageType", "system"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40000));
    }

    @Test
    void legacyUnprotectedCrud_noLongerMapped() throws Exception {
        mvc.perform(get("/chatHistory/list")).andExpect(result -> assertNull(result.getHandler()));
        mvc.perform(get("/chatHistory/page")).andExpect(result -> assertNull(result.getHandler()));
        mvc.perform(get("/chatHistory/getInfo/1")).andExpect(result -> assertNull(result.getHandler()));
        mvc.perform(post("/chatHistory/save").contentType("application/json").content("{}"))
                .andExpect(result -> assertNull(result.getHandler()));
        mvc.perform(put("/chatHistory/update").contentType("application/json").content("{}"))
                .andExpect(result -> assertNull(result.getHandler()));
        mvc.perform(delete("/chatHistory/remove/1")).andExpect(result -> assertNull(result.getHandler()));
        verifyNoInteractions(userService);
    }

    @Test
    void bothAppDeletionEndpoints_useCascadeService() throws Exception {
        login();
        when(appService.getById(100L)).thenReturn(app);
        when(appService.deleteApp(100L)).thenReturn(true);
        mvc.perform(delete("/app/delete/100")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(true));
        user.setId(2L);
        user.setUserRole("admin");
        mvc.perform(delete("/app/admin/delete/100")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(true));
        verify(appService, times(2)).deleteApp(100L);
        verify(appService, never()).removeById(any());
    }

    @Test
    void nonOwnerDeletion_isDeniedBeforeCascade() throws Exception {
        login();
        user.setId(2L);
        when(appService.getById(100L)).thenReturn(app);
        mvc.perform(delete("/app/delete/100")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40300));
        verify(appService, never()).deleteApp(any());
    }

    private void login() {
        when(userService.getLoginUser(any(HttpServletRequest.class))).thenReturn(user);
    }

    private Object proxy(Object controller) {
        AspectJProxyFactory factory = new AspectJProxyFactory(controller);
        factory.setProxyTargetClass(true);
        factory.addAspect(new AuthCheckAspect(userService));
        return factory.getProxy();
    }

    private ChatHistory history() {
        return ChatHistory.builder().id(10L).appId(100L).userId(1L).message("AI 回复失败")
                .messageType("ai_error").isDelete(0).createTime(LocalDateTime.of(2026, 12, 1, 12, 0)).build();
    }
}
