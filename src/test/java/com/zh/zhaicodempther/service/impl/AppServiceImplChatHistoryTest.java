package com.zh.zhaicodempther.service.impl;

import com.mybatisflex.core.query.QueryWrapper;
import com.zh.zhaicodempther.core.AiCodeGeneratorFacade;
import com.zh.zhaicodempther.exception.BizException;
import com.zh.zhaicodempther.exception.ErrorCode;
import com.zh.zhaicodempther.model.dto.app.AppAddRequest;
import com.zh.zhaicodempther.model.entity.App;
import com.zh.zhaicodempther.model.entity.User;
import com.zh.zhaicodempther.model.enums.ChatHistoryMessageTypeEnum;
import com.zh.zhaicodempther.model.enums.CodeGenTypeEnum;
import com.zh.zhaicodempther.service.ChatHistoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 应用生成与历史记录集成单测，数据库、门面均模拟，不启动服务。 */
@ExtendWith(MockitoExtension.class)
class AppServiceImplChatHistoryTest {

    @Spy
    private AppServiceImpl service = new AppServiceImpl();

    @Mock
    private ChatHistoryService historyService;

    @Mock
    private AiCodeGeneratorFacade facade;

    private final App app = App.builder().id(100L).userId(1L).codeGenType("multi_file").build();
    private final User owner = User.builder().id(1L).userRole("user").build();
    private static final String PROMPT = "生成一个网页";
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "chatHistoryService", historyService);
        ReflectionTestUtils.setField(service, "aiCodeGeneratorFacade", facade);
    }

    @Test
    void createApp_missingOrBlankType_defaultsToMultiFile() {
        doAnswer(invocation -> {
            App saved = invocation.getArgument(0);
            saved.setId(100L);
            return true;
        }).when(service).save(any(App.class));
        for (String value : new String[]{null, "", "  "}) {
            AppAddRequest request = new AppAddRequest();
            request.setInitPrompt(PROMPT);
            request.setCodeGenType(value);
            assertEquals(100L, service.createApp(request, owner));
        }
        ArgumentCaptor<App> saved = ArgumentCaptor.forClass(App.class);
        verify(service, times(3)).save(saved.capture());
        for (App created : saved.getAllValues()) {
            assertEquals("multi_file", created.getCodeGenType());
            assertEquals(owner.getId(), created.getUserId());
        }
    }

    @Test
    void createApp_allEnumTypes_arePersisted() {
        doAnswer(invocation -> {
            App saved = invocation.getArgument(0);
            saved.setId(100L);
            return true;
        }).when(service).save(any(App.class));
        for (CodeGenTypeEnum type : CodeGenTypeEnum.values()) {
            AppAddRequest request = new AppAddRequest();
            request.setInitPrompt(PROMPT);
            request.setCodeGenType(type.getValue());
            assertEquals(100L, service.createApp(request, owner));
        }
        ArgumentCaptor<App> saved = ArgumentCaptor.forClass(App.class);
        verify(service, times(CodeGenTypeEnum.values().length)).save(saved.capture());
        assertEquals(java.util.Arrays.stream(CodeGenTypeEnum.values()).map(CodeGenTypeEnum::getValue).toList(),
                saved.getAllValues().stream().map(App::getCodeGenType).toList());
    }

    @Test
    void createApp_invalidTypeOrBlankPrompt_doesNotSave() {
        AppAddRequest request = new AppAddRequest();
        request.setInitPrompt(PROMPT);
        request.setCodeGenType("react");
        assertError(ErrorCode.BAD_REQUEST, () -> service.createApp(request, owner));
        request.setCodeGenType("vue_project");
        request.setInitPrompt("  ");
        assertError(ErrorCode.BAD_REQUEST, () -> service.createApp(request, owner));
        verify(service, never()).save(any(App.class));
        verifyNoInteractions(historyService, facade);
    }

    @Test
    void success_userBeforeAiAndOneFullReply() {
        stubApp();
        List<String> chunks = List.of("```html\n", "<html>中文</html>\n", "```", "\n说明");
        when(facade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.MULTI_FILE, 100L))
                .thenReturn(Flux.fromIterable(chunks));
        assertEquals(chunks, service.chatToGenCode(100L, PROMPT, owner).collectList().block(TIMEOUT));
        InOrder order = inOrder(historyService, facade);
        order.verify(historyService).addChatMessage(100L, PROMPT, ChatHistoryMessageTypeEnum.USER, 1L);
        order.verify(facade).generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.MULTI_FILE, 100L);
        order.verify(historyService).addChatMessage(100L, String.join("", chunks), ChatHistoryMessageTypeEnum.AI, 1L);
        verify(historyService, never()).addChatMessage(anyLong(), anyString(), eq(ChatHistoryMessageTypeEnum.AI_ERROR), anyLong());
    }

    @Test
    void failedStream_userRetainedPartialReplyAndErrorRecorded() {
        stubApp();
        IllegalStateException error = new IllegalStateException("敏感第三方错误不能出现在历史中");
        when(facade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.MULTI_FILE, 100L))
                .thenReturn(Flux.concat(Flux.just("部分输出\n"), Flux.error(error)));
        assertSame(error, assertThrows(IllegalStateException.class,
                () -> service.chatToGenCode(100L, PROMPT, owner).blockLast(TIMEOUT)));
        verify(historyService).addChatMessage(100L, PROMPT, ChatHistoryMessageTypeEnum.USER, 1L);
        String message = capturedFailure();
        assertTrue(message.startsWith("部分输出\n"));
        assertTrue(message.contains("IllegalStateException"));
        assertFalse(message.contains("敏感第三方错误"));
        verify(historyService, never()).addChatMessage(anyLong(), anyString(), eq(ChatHistoryMessageTypeEnum.AI), anyLong());
    }

    @Test
    void synchronousModelFailure_alsoRecorded() {
        stubApp();
        when(facade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.MULTI_FILE, 100L))
                .thenThrow(new IllegalArgumentException("模型调用失败"));
        assertThrows(IllegalArgumentException.class, () -> service.chatToGenCode(100L, PROMPT, owner).blockLast(TIMEOUT));
        assertTrue(capturedFailure().contains("IllegalArgumentException"));
    }

    @Test
    void blankReply_recordsFailureNotAiSuccess() {
        stubApp();
        when(facade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.MULTI_FILE, 100L)).thenReturn(Flux.just("  \n"));
        assertError(ErrorCode.BUSINESS_ERROR, () -> service.chatToGenCode(100L, PROMPT, owner).blockLast(TIMEOUT));
        assertTrue(capturedFailure().contains("AI 返回内容为空"));
    }

    @Test
    void userSaveFailure_neverCallsModel() {
        stubApp();
        when(historyService.addChatMessage(100L, PROMPT, ChatHistoryMessageTypeEnum.USER, 1L))
                .thenThrow(new BizException(ErrorCode.INTERNAL_SERVER_ERROR, "数据库不可用"));
        assertError(ErrorCode.INTERNAL_SERVER_ERROR, () -> service.chatToGenCode(100L, PROMPT, owner).blockLast(TIMEOUT));
        verifyNoInteractions(facade);
        verify(historyService, never()).addChatMessage(anyLong(), anyString(), eq(ChatHistoryMessageTypeEnum.AI_ERROR), anyLong());
    }

    @Test
    void failureRecordSaveError_doesNotReplaceOriginalFailure() {
        stubApp();
        IllegalStateException original = new IllegalStateException("模型中断");
        BizException saveError = new BizException(ErrorCode.INTERNAL_SERVER_ERROR, "存储失败");
        when(facade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.MULTI_FILE, 100L)).thenReturn(Flux.error(original));
        doAnswer(invocation -> {
            if (invocation.getArgument(2) == ChatHistoryMessageTypeEnum.AI_ERROR) {
                throw saveError;
            }
            return 1L;
        }).when(historyService).addChatMessage(anyLong(), anyString(), any(ChatHistoryMessageTypeEnum.class), anyLong());
        assertSame(original, assertThrows(IllegalStateException.class,
                () -> service.chatToGenCode(100L, PROMPT, owner).blockLast(TIMEOUT)));
        assertTrue(List.of(original.getSuppressed()).contains(saveError));
    }

    @Test
    void aiSaveFailure_recordsFailedRound() {
        stubApp();
        when(facade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.MULTI_FILE, 100L)).thenReturn(Flux.just("完整回复"));
        doAnswer(invocation -> {
            if (invocation.getArgument(2) == ChatHistoryMessageTypeEnum.AI) {
                throw new BizException(ErrorCode.INTERNAL_SERVER_ERROR, "保存对话历史失败");
            }
            return 1L;
        }).when(historyService).addChatMessage(anyLong(), anyString(), any(ChatHistoryMessageTypeEnum.class), anyLong());
        assertError(ErrorCode.INTERNAL_SERVER_ERROR, () -> service.chatToGenCode(100L, PROMPT, owner).blockLast(TIMEOUT));
        assertTrue(capturedFailure().contains("完整回复"));
    }

    @Test
    void cancellation_recordsInterruptionOnce() {
        stubApp();
        when(facade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.MULTI_FILE, 100L))
                .thenReturn(Flux.concat(Flux.just("部分回复"), Flux.never()));
        service.chatToGenCode(100L, PROMPT, owner).take(1).blockLast(TIMEOUT);
        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        verify(historyService, timeout(2000).times(1)).addChatMessage(eq(100L), message.capture(),
                eq(ChatHistoryMessageTypeEnum.AI_ERROR), eq(1L));
        assertTrue(message.getValue().contains("客户端断开连接或取消请求"));
        assertTrue(message.getValue().contains("部分回复"));
    }

    @Test
    void noSubscription_noHistoryOrModelCalls() {
        stubApp();
        service.chatToGenCode(100L, PROMPT, owner);
        verifyNoInteractions(historyService, facade);
    }

    @Test
    void repeatedSubscription_hasIndependentReplyBuffers() {
        stubApp();
        when(facade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.MULTI_FILE, 100L))
                .thenReturn(Flux.just("第一轮"), Flux.just("第二轮"));
        Flux<String> stream = service.chatToGenCode(100L, PROMPT, owner);
        stream.blockLast(TIMEOUT);
        stream.blockLast(TIMEOUT);
        verify(historyService, times(2)).addChatMessage(100L, PROMPT, ChatHistoryMessageTypeEnum.USER, 1L);
        verify(historyService).addChatMessage(100L, "第一轮", ChatHistoryMessageTypeEnum.AI, 1L);
        verify(historyService).addChatMessage(100L, "第二轮", ChatHistoryMessageTypeEnum.AI, 1L);
    }

    @Test
    void invalidArgumentsAndNonOwner_cannotGenerateOrWriteHistory() {
        assertError(ErrorCode.BAD_REQUEST, () -> service.chatToGenCode(0L, PROMPT, owner));
        assertError(ErrorCode.BAD_REQUEST, () -> service.chatToGenCode(100L, "  ", owner));
        assertError(ErrorCode.UNAUTHORIZED, () -> service.chatToGenCode(100L, PROMPT, null));
        stubApp();
        User admin = User.builder().id(2L).userRole("admin").build();
        assertError(ErrorCode.FORBIDDEN, () -> service.chatToGenCode(100L, PROMPT, admin));
        app.setCodeGenType("unknown_type");
        assertError(ErrorCode.BAD_REQUEST, () -> service.chatToGenCode(100L, PROMPT, owner));
        verifyNoInteractions(historyService, facade);
    }

    @Test
    void vueProject_noLongerBlockedBeforeReachingFacade() {
        stubApp();
        app.setCodeGenType("vue_project");
        when(facade.generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.VUE_PROJECT, 100L))
                .thenReturn(Flux.just("已生成"));

        service.chatToGenCode(100L, PROMPT, owner).blockLast(TIMEOUT);

        // 白名单已删除：Vue 请求要能走到门面，产物校验由门面按 OutputMode 负责
        verify(facade).generateAndSaveCodeStream(PROMPT, CodeGenTypeEnum.VUE_PROJECT, 100L);
        verify(historyService).addChatMessage(100L, PROMPT, ChatHistoryMessageTypeEnum.USER, 1L);
        verify(historyService).addChatMessage(100L, "已生成", ChatHistoryMessageTypeEnum.AI, 1L);
    }

    @Test
    void deleteApp_locksAndRemovesAppThenAllHistory() throws Exception {
        doReturn(app).when(service).getOne(any(QueryWrapper.class));
        doReturn(true).when(service).removeById(100L);
        when(historyService.removeByAppId(100L)).thenReturn(true);
        assertTrue(service.deleteApp(100L));
        InOrder order = inOrder(service, historyService);
        order.verify(service).getOne(any(QueryWrapper.class));
        order.verify(service).removeById(100L);
        order.verify(historyService).removeByAppId(100L);
        Transactional annotation = AppServiceImpl.class.getMethod("deleteApp", Long.class).getAnnotation(Transactional.class);
        assertNotNull(annotation);
        assertTrue(List.of(annotation.rollbackFor()).contains(Exception.class));
    }

    @Test
    void deleteApp_missingAppOrFailedDelete_stopsBeforeHistory() {
        assertError(ErrorCode.BAD_REQUEST, () -> service.deleteApp(0L));
        doReturn(null, app).when(service).getOne(any(QueryWrapper.class));
        assertError(ErrorCode.DATA_NOT_FOUND, () -> service.deleteApp(100L));
        doReturn(false).when(service).removeById(100L);
        assertError(ErrorCode.INTERNAL_SERVER_ERROR, () -> service.deleteApp(100L));
        verifyNoInteractions(historyService);
    }

    @Test
    void deleteApp_historyFailureThrowsForTransactionRollback() {
        doReturn(app).when(service).getOne(any(QueryWrapper.class));
        doReturn(true).when(service).removeById(100L);
        when(historyService.removeByAppId(100L)).thenThrow(new IllegalStateException("历史删除失败"));
        assertThrows(IllegalStateException.class, () -> service.deleteApp(100L));
    }

    private void stubApp() {
        doReturn(app).when(service).getById(100L);
    }

    private String capturedFailure() {
        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        verify(historyService).addChatMessage(eq(100L), message.capture(), eq(ChatHistoryMessageTypeEnum.AI_ERROR), eq(1L));
        return message.getValue();
    }

    private void assertError(ErrorCode code, Runnable action) {
        assertEquals(code, assertThrows(BizException.class, action::run).getErrorCode());
    }
}
