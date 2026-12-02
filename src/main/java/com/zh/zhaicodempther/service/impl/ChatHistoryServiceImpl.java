package com.zh.zhaicodempther.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import com.zh.zhaicodempther.exception.ErrorCode;
import com.zh.zhaicodempther.exception.ThrowUtils;
import com.zh.zhaicodempther.mapper.AppMapper;
import com.zh.zhaicodempther.mapper.ChatHistoryMapper;
import com.zh.zhaicodempther.model.dto.chatHistory.ChatHistoryAppQueryRequest;
import com.zh.zhaicodempther.model.dto.chatHistory.ChatHistoryQueryRequest;
import com.zh.zhaicodempther.model.entity.App;
import com.zh.zhaicodempther.model.entity.ChatHistory;
import com.zh.zhaicodempther.model.entity.User;
import com.zh.zhaicodempther.model.enums.ChatHistoryMessageTypeEnum;
import com.zh.zhaicodempther.model.enums.UserRoleEnum;
import com.zh.zhaicodempther.model.vo.ChatHistoryPageVo;
import com.zh.zhaicodempther.model.vo.ChatHistoryVo;
import com.zh.zhaicodempther.service.ChatHistoryService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 对话历史 服务层实现。
 *
 * @author zh
 */
@Service
public class ChatHistoryServiceImpl extends ServiceImpl<ChatHistoryMapper, ChatHistory> implements ChatHistoryService {

    private static final int HISTORY_PAGE_SIZE = 10;

    @Resource
    private AppMapper appMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public long addChatMessage(Long appId, String message, ChatHistoryMessageTypeEnum messageType, Long userId) {
        checkPositiveId(appId, "应用 id 不合法");
        checkPositiveId(userId, "用户 id 不合法");
        ThrowUtils.throwIf(StrUtil.isBlank(message), ErrorCode.BAD_REQUEST, "消息不能为空");
        ThrowUtils.throwIf(messageType == null, ErrorCode.BAD_REQUEST, "消息类型不能为空");
        // 与应用删除锁定同一行；模型调用不在事务中，避免长时间占用数据库连接。
        App app = appMapper.selectOneByQuery(QueryWrapper.create().eq(App::getId, appId).forUpdate());
        ThrowUtils.throwIf(app == null, ErrorCode.DATA_NOT_FOUND, "应用不存在或已删除");
        ChatHistory history = ChatHistory.builder()
                .appId(appId).userId(userId).message(message).messageType(messageType.getValue()).build();
        ThrowUtils.throwIf(!this.save(history), ErrorCode.INTERNAL_SERVER_ERROR, "保存对话历史失败");
        return history.getId();
    }

    @Override
    public ChatHistoryPageVo listAppChatHistory(ChatHistoryAppQueryRequest query, User loginUser) {
        ThrowUtils.throwIf(query == null, ErrorCode.BAD_REQUEST, "查询参数不能为空");
        checkPositiveId(query.getAppId(), "应用 id 不合法");
        ThrowUtils.throwIf(loginUser == null || loginUser.getId() == null,
                ErrorCode.UNAUTHORIZED, "用户未登录");
        App app = appMapper.selectOneById(query.getAppId());
        ThrowUtils.throwIf(app == null, ErrorCode.DATA_NOT_FOUND, "应用不存在");
        UserRoleEnum role = UserRoleEnum.getEnumByValue(loginUser.getUserRole());
        ThrowUtils.throwIf(role == null || (!loginUser.getId().equals(app.getUserId())
                        && !role.hasPermission(UserRoleEnum.ADMIN)),
                ErrorCode.FORBIDDEN, "仅应用创建者和管理员可查看对话历史");

        QueryWrapper wrapper = QueryWrapper.create().eq(ChatHistory::getAppId, query.getAppId());
        if (query.getBeforeId() != null) {
            checkPositiveId(query.getBeforeId(), "历史游标不合法");
            ChatHistory cursor = this.getById(query.getBeforeId());
            ThrowUtils.throwIf(cursor == null || !query.getAppId().equals(cursor.getAppId()),
                    ErrorCode.BAD_REQUEST, "历史游标不存在或不属于该应用");
            // 时间精度为秒，同一秒内通过 ID 排序；OR 必须括起来，不能绕过 appId 条件。
            wrapper.and(older -> {
                older.lt(ChatHistory::getCreateTime, cursor.getCreateTime()).or(sameTime -> {
                    sameTime.eq(ChatHistory::getCreateTime, cursor.getCreateTime())
                            .lt(ChatHistory::getId, cursor.getId());
                });
            });
        }
        wrapper.orderBy(ChatHistory::getCreateTime, false).orderBy(ChatHistory::getId, false)
                .limit(HISTORY_PAGE_SIZE + 1);
        // 多取一条判断是否还有历史，不执行全量 count。
        List<ChatHistory> records = this.list(wrapper);
        boolean hasMore = records.size() > HISTORY_PAGE_SIZE;
        List<ChatHistory> batch = new ArrayList<>(records.subList(0, Math.min(records.size(), HISTORY_PAGE_SIZE)));
        Long nextCursor = hasMore ? batch.getLast().getId() : null;
        Collections.reverse(batch);
        return new ChatHistoryPageVo(getChatHistoryVoList(batch), hasMore, nextCursor);
    }

    @Override
    public QueryWrapper getQueryWrapper(ChatHistoryQueryRequest query) {
        ThrowUtils.throwIf(query == null, ErrorCode.BAD_REQUEST, "查询参数不能为空");
        if (query.getId() != null) {
            checkPositiveId(query.getId(), "历史 id 不合法");
        }
        if (query.getAppId() != null) {
            checkPositiveId(query.getAppId(), "应用 id 不合法");
        }
        if (query.getUserId() != null) {
            checkPositiveId(query.getUserId(), "用户 id 不合法");
        }
        ThrowUtils.throwIf(StrUtil.isNotBlank(query.getMessageType())
                        && ChatHistoryMessageTypeEnum.getEnumByValue(query.getMessageType()) == null,
                ErrorCode.BAD_REQUEST, "消息类型不合法");
        ThrowUtils.throwIf(query.getStartTime() != null && query.getEndTime() != null
                        && query.getStartTime().isAfter(query.getEndTime()),
                ErrorCode.BAD_REQUEST, "开始时间不能晚于结束时间");
        return QueryWrapper.create()
                .eq(ChatHistory::getId, query.getId(), query.getId() != null)
                .eq(ChatHistory::getAppId, query.getAppId(), query.getAppId() != null)
                .eq(ChatHistory::getUserId, query.getUserId(), query.getUserId() != null)
                .like(ChatHistory::getMessage, query.getMessage(), StrUtil.isNotBlank(query.getMessage()))
                .eq(ChatHistory::getMessageType, query.getMessageType(), StrUtil.isNotBlank(query.getMessageType()))
                .ge(ChatHistory::getCreateTime, query.getStartTime(), query.getStartTime() != null)
                .le(ChatHistory::getCreateTime, query.getEndTime(), query.getEndTime() != null)
                .orderBy(ChatHistory::getCreateTime, false).orderBy(ChatHistory::getId, false);
    }

    @Override
    public List<ChatHistoryVo> getChatHistoryVoList(List<ChatHistory> records) {
        if (CollUtil.isEmpty(records)) {
            return List.of();
        }
        return records.stream().map(history -> {
            ChatHistoryVo vo = new ChatHistoryVo();
            BeanUtil.copyProperties(history, vo);
            return vo;
        }).toList();
    }

    @Override
    public boolean removeByAppId(Long appId) {
        checkPositiveId(appId, "应用 id 不合法");
        // 0 条是合法情况；数据库异常自然抛出，由应用删除事务回滚。
        this.remove(QueryWrapper.create().eq(ChatHistory::getAppId, appId));
        return true;
    }

    private void checkPositiveId(Long id, String message) {
        ThrowUtils.throwIf(id == null || id <= 0, ErrorCode.BAD_REQUEST, message);
    }
}
