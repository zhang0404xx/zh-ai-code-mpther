package com.zh.zhaicodempther.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 应用历史游标分页结果；批内按时间升序排列，可直接在聊天窗口前插。
 *
 * @param list       当前批消息，最多 10 条
 * @param hasMore    是否还有更早消息
 * @param nextCursor 下一次请求的 beforeId，没有更多记录时为 null
 */
@Schema(description = "应用对话历史游标分页结果")
public record ChatHistoryPageVo(List<ChatHistoryVo> list, boolean hasMore, Long nextCursor) {

    public ChatHistoryPageVo {
        list = list == null ? List.of() : List.copyOf(list);
    }
}
