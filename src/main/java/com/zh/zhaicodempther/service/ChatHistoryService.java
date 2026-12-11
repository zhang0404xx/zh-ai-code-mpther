package com.zh.zhaicodempther.service;

import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.core.service.IService;
import com.zh.zhaicodempther.model.dto.chatHistory.ChatHistoryAppQueryRequest;
import com.zh.zhaicodempther.model.dto.chatHistory.ChatHistoryQueryRequest;
import com.zh.zhaicodempther.model.entity.ChatHistory;
import com.zh.zhaicodempther.model.entity.User;
import com.zh.zhaicodempther.model.enums.ChatHistoryMessageTypeEnum;
import com.zh.zhaicodempther.model.vo.ChatHistoryPageVo;
import com.zh.zhaicodempther.model.vo.ChatHistoryVo;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;

import java.util.List;

/**
 * 对话历史 服务层。
 *
 * @author zh
 */
public interface ChatHistoryService extends IService<ChatHistory> {

    /** 保存消息，独立短事务校验应用存在并与应用删除互斥。 */
    long addChatMessage(Long appId, String message, ChatHistoryMessageTypeEnum messageType, Long userId);

    /** 仅应用创建者或管理员可加载该应用最新 10 条及更早消息。 */
    ChatHistoryPageVo listAppChatHistory(ChatHistoryAppQueryRequest query, User loginUser);

    /** 管理员查询条件，固定按创建时间、ID 降序。 */
    QueryWrapper getQueryWrapper(ChatHistoryQueryRequest query);

    /** 转换为视图，不暴露逻辑删除字段。 */
    List<ChatHistoryVo> getChatHistoryVoList(List<ChatHistory> records);

    /** 关联逻辑删除，须在持有应用行锁的应用删除事务内调用；无历史也视为成功。 */
    boolean removeByAppId(Long appId);

    /**
     * 从 MySQL 加载该应用最近的对话历史并灌入记忆窗口。
     * 当前用户消息已入库，因此跳过最新一条；加载前会清空记忆，失败只记日志、返回 0，不影响主流程。
     *
     * @param appId     应用 id，同时作为记忆 id
     * @param chatMemory 目标记忆窗口
     * @param maxCount  最多加载的历史条数（不含被跳过的当前用户消息）
     * @return 实际加载进记忆的条数
     */
    int loadChatHistoryToMemory(long appId, MessageWindowChatMemory chatMemory, int maxCount);
}
