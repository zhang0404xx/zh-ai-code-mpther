package com.zh.zhaicodempther.service.impl;

import com.mybatisflex.core.query.QueryWrapper;
import com.zh.zhaicodempther.exception.BizException;
import com.zh.zhaicodempther.exception.ErrorCode;
import com.zh.zhaicodempther.mapper.AppMapper;
import com.zh.zhaicodempther.model.dto.chatHistory.ChatHistoryAppQueryRequest;
import com.zh.zhaicodempther.model.dto.chatHistory.ChatHistoryQueryRequest;
import com.zh.zhaicodempther.model.entity.App;
import com.zh.zhaicodempther.model.entity.ChatHistory;
import com.zh.zhaicodempther.model.entity.User;
import com.zh.zhaicodempther.model.enums.ChatHistoryMessageTypeEnum;
import com.zh.zhaicodempther.model.vo.ChatHistoryPageVo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 对话历史服务隔离测试，不访问真实数据库和模型。 */
@ExtendWith(MockitoExtension.class)
class ChatHistoryServiceImplTest {

    @Spy
    private ChatHistoryServiceImpl service = new ChatHistoryServiceImpl();

    @Mock
    private AppMapper appMapper;

    private final App app = App.builder().id(100L).userId(1L).build();
    private final User owner = User.builder().id(1L).userRole("user").build();
    private final LocalDateTime time = LocalDateTime.of(2026, 12, 1, 12, 0);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "appMapper", appMapper);
    }

    @Test
    void messageTypes_compatibleAndRejectUnknown() {
        assertEquals(ChatHistoryMessageTypeEnum.USER, ChatHistoryMessageTypeEnum.getEnumByValue("user"));
        assertEquals(ChatHistoryMessageTypeEnum.AI, ChatHistoryMessageTypeEnum.getEnumByValue("ai"));
        assertEquals(ChatHistoryMessageTypeEnum.AI_ERROR, ChatHistoryMessageTypeEnum.getEnumByValue("ai_error"));
        assertNull(ChatHistoryMessageTypeEnum.getEnumByValue(null));
        assertNull(ChatHistoryMessageTypeEnum.getEnumByValue("other"));
    }

    @Test
    void saveMessage_locksAppAndPreservesFullContent() {
        when(appMapper.selectOneByQuery(any(QueryWrapper.class))).thenReturn(app);
        doAnswer(invocation -> {
            ChatHistory history = invocation.getArgument(0);
            history.setId(10L);
            return true;
        }).when(service).save(any(ChatHistory.class));
        String content = "<html>中文代码</html>\n".repeat(6000);
        assertEquals(10L, service.addChatMessage(100L, content, ChatHistoryMessageTypeEnum.AI, 1L));
        ArgumentCaptor<ChatHistory> captor = ArgumentCaptor.forClass(ChatHistory.class);
        verify(service).save(captor.capture());
        ChatHistory saved = captor.getValue();
        assertEquals(content, saved.getMessage());
        assertEquals("ai", saved.getMessageType());
        assertEquals(100L, saved.getAppId());
        assertEquals(1L, saved.getUserId());
        ArgumentCaptor<QueryWrapper> lock = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(appMapper).selectOneByQuery(lock.capture());
        assertTrue(lock.getValue().from(App.class).toSQL().contains("FOR UPDATE"));
    }

    @Test
    void invalidMessage_rejectedBeforeDatabase() {
        assertError(ErrorCode.BAD_REQUEST, () -> service.addChatMessage(0L, "消息", ChatHistoryMessageTypeEnum.USER, 1L));
        assertError(ErrorCode.BAD_REQUEST, () -> service.addChatMessage(100L, "消息", ChatHistoryMessageTypeEnum.USER, null));
        assertError(ErrorCode.BAD_REQUEST, () -> service.addChatMessage(100L, "  ", ChatHistoryMessageTypeEnum.USER, 1L));
        assertError(ErrorCode.BAD_REQUEST, () -> service.addChatMessage(100L, "消息", null, 1L));
        verifyNoInteractions(appMapper);
    }

    @Test
    void deletedApp_orFailedInsert_neverReportsSuccess() {
        when(appMapper.selectOneByQuery(any(QueryWrapper.class))).thenReturn(null, app);
        assertError(ErrorCode.DATA_NOT_FOUND,
                () -> service.addChatMessage(100L, "回复", ChatHistoryMessageTypeEnum.AI, 1L));
        verify(service, never()).save(any(ChatHistory.class));
        doReturn(false).when(service).save(any(ChatHistory.class));
        assertError(ErrorCode.INTERNAL_SERVER_ERROR,
                () -> service.addChatMessage(100L, "回复", ChatHistoryMessageTypeEnum.AI, 1L));
    }

    @Test
    void firstBatch_latestTenAscendingAndHasMore() {
        when(appMapper.selectOneById(100L)).thenReturn(app);
        List<ChatHistory> source = descending(21, 11);
        doReturn(source).when(service).list(any(QueryWrapper.class));
        ChatHistoryPageVo page = service.listAppChatHistory(query(null), owner);
        assertEquals(10, page.list().size());
        assertEquals(12L, page.list().getFirst().getId());
        assertEquals(21L, page.list().getLast().getId());
        assertTrue(page.hasMore());
        assertEquals(12L, page.nextCursor());
        assertEquals(21L, source.getFirst().getId(), "不能反转 Mapper 原始结果");
        ArgumentCaptor<QueryWrapper> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(service).list(captor.capture());
        String sql = captor.getValue().from(ChatHistory.class).toSQL();
        assertTrue(sql.contains("`appId` = 100"), sql);
        assertTrue(sql.contains("`createTime` DESC, `id` DESC"), sql);
        assertTrue(sql.contains("LIMIT 11"), sql);
        verify(service, never()).count(any(QueryWrapper.class));
    }

    @Test
    void cursor_sameSecondUsesIdAndNestedAppIsolation() {
        when(appMapper.selectOneById(100L)).thenReturn(app);
        doReturn(history(12L)).when(service).getById(12L);
        doReturn(descending(11, 2)).when(service).list(any(QueryWrapper.class));
        ChatHistoryPageVo page = service.listAppChatHistory(query(12L), owner);
        assertFalse(page.hasMore());
        assertNull(page.nextCursor());
        assertEquals(2L, page.list().getFirst().getId());
        assertEquals(11L, page.list().getLast().getId());
        ArgumentCaptor<QueryWrapper> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(service).list(captor.capture());
        String sql = captor.getValue().from(ChatHistory.class).toSQL();
        assertTrue(sql.contains("`appId` = 100 AND ("), sql);
        assertTrue(sql.contains("`createTime` <"), sql);
        assertTrue(sql.contains(" OR ("), sql);
        assertTrue(sql.contains("`createTime` ="), sql);
        assertTrue(sql.contains("`id` < 12"), sql);
    }

    @Test
    void emptyHistory_returnsEmptyWithoutInitialization() {
        when(appMapper.selectOneById(100L)).thenReturn(app);
        doReturn(List.of()).when(service).list(any(QueryWrapper.class));
        ChatHistoryPageVo page = service.listAppChatHistory(query(null), owner);
        assertTrue(page.list().isEmpty());
        assertFalse(page.hasMore());
        assertNull(page.nextCursor());
        verify(service, never()).save(any(ChatHistory.class));
    }

    @Test
    void onlyOwnerOrAdminCanRead() {
        when(appMapper.selectOneById(100L)).thenReturn(app);
        User other = User.builder().id(2L).userRole("user").build();
        assertError(ErrorCode.FORBIDDEN, () -> service.listAppChatHistory(query(null), other));
        verify(service, never()).list(any(QueryWrapper.class));
        other.setUserRole("admin");
        doReturn(List.of()).when(service).list(any(QueryWrapper.class));
        assertNotNull(service.listAppChatHistory(query(null), other));
        other.setUserRole("unknown");
        assertError(ErrorCode.FORBIDDEN, () -> service.listAppChatHistory(query(null), other));
    }

    @Test
    void invalidRequestOrMissingApp_rejected() {
        assertError(ErrorCode.BAD_REQUEST, () -> service.listAppChatHistory(null, owner));
        ChatHistoryAppQueryRequest invalid = query(null);
        invalid.setAppId(-1L);
        assertError(ErrorCode.BAD_REQUEST, () -> service.listAppChatHistory(invalid, owner));
        assertError(ErrorCode.UNAUTHORIZED, () -> service.listAppChatHistory(query(null), null));
        assertError(ErrorCode.DATA_NOT_FOUND, () -> service.listAppChatHistory(query(null), owner));
        verify(service, never()).list(any(QueryWrapper.class));
    }

    @Test
    void foreignOrMissingCursor_rejected() {
        when(appMapper.selectOneById(100L)).thenReturn(app);
        ChatHistory foreign = history(9L);
        foreign.setAppId(200L);
        doReturn(foreign).when(service).getById(9L);
        doReturn(null).when(service).getById(8L);
        assertError(ErrorCode.BAD_REQUEST, () -> service.listAppChatHistory(query(9L), owner));
        assertError(ErrorCode.BAD_REQUEST, () -> service.listAppChatHistory(query(8L), owner));
        assertError(ErrorCode.BAD_REQUEST, () -> service.listAppChatHistory(query(0L), owner));
        verify(service, never()).list(any(QueryWrapper.class));
    }

    @Test
    void adminQuery_fixedOrderingAndFilters() {
        ChatHistoryQueryRequest query = new ChatHistoryQueryRequest();
        query.setAppId(100L);
        query.setUserId(1L);
        query.setMessageType("ai_error");
        query.setMessage("失败");
        query.setStartTime(time.minusDays(1));
        query.setEndTime(time);
        query.setOrderBy("id asc");
        String sql = service.getQueryWrapper(query).from(ChatHistory.class).toSQL();
        assertTrue(sql.contains("`appId` = 100"), sql);
        assertTrue(sql.contains("`userId` = 1"), sql);
        assertTrue(sql.contains("'ai_error'"), sql);
        assertTrue(sql.contains("LIKE"), sql);
        assertTrue(sql.contains("`createTime` >="), sql);
        assertTrue(sql.contains("`createTime` <="), sql);
        assertTrue(sql.contains("`createTime` DESC, `id` DESC"), sql);
        query.setMessageType("invalid");
        assertError(ErrorCode.BAD_REQUEST, () -> service.getQueryWrapper(query));
        query.setMessageType(null);
        query.setEndTime(time.minusDays(2));
        assertError(ErrorCode.BAD_REQUEST, () -> service.getQueryWrapper(query));
    }

    @Test
    void removeByAppId_zeroRowsIsSuccessAndAppScoped() {
        doReturn(false).when(service).remove(any(QueryWrapper.class));
        assertTrue(service.removeByAppId(100L));
        ArgumentCaptor<QueryWrapper> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(service).remove(captor.capture());
        assertTrue(captor.getValue().from(ChatHistory.class).toSQL().contains("`appId` = 100"));
        assertError(ErrorCode.BAD_REQUEST, () -> service.removeByAppId(null));
    }

    private ChatHistoryAppQueryRequest query(Long beforeId) {
        ChatHistoryAppQueryRequest query = new ChatHistoryAppQueryRequest();
        query.setAppId(100L);
        query.setBeforeId(beforeId);
        return query;
    }

    private ChatHistory history(Long id) {
        return ChatHistory.builder().id(id).appId(100L).userId(1L).message("消息" + id)
                .messageType(id % 2 == 0 ? "user" : "ai").createTime(time).build();
    }

    private List<ChatHistory> descending(long last, long first) {
        return new ArrayList<>(LongStream.iterate(last, id -> id >= first, id -> id - 1)
                .mapToObj(this::history).toList());
    }

    private void assertError(ErrorCode code, Runnable action) {
        assertEquals(code, assertThrows(BizException.class, action::run).getErrorCode());
    }
}
