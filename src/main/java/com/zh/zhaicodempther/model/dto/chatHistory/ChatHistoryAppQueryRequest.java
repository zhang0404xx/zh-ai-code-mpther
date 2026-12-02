package com.zh.zhaicodempther.model.dto.chatHistory;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 应用对话历史游标查询：每次固定加载最新的 10 条，不使用偏移量分页。
 */
@Data
public class ChatHistoryAppQueryRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "应用 ID，必填")
    private Long appId;

    @Schema(description = "上一批返回的 nextCursor，首次不传；查询该消息之前的记录")
    private Long beforeId;
}
