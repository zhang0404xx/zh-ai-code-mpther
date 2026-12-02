package com.zh.zhaicodempther.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 对话历史视图，不暴露逻辑删除及内部更新字段。
 */
@Data
public class ChatHistoryVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;
    private String message;

    @Schema(description = "user：用户；ai：AI 成功回复；ai_error：AI 失败或中断")
    private String messageType;

    private Long appId;

    @Schema(description = "本轮发起对话的用户 ID，AI 消息也关联该用户")
    private Long userId;

    private LocalDateTime createTime;
}
