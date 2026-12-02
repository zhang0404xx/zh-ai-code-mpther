package com.zh.zhaicodempther.model.dto.chatHistory;

import com.zh.zhaicodempther.common.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.format.annotation.DateTimeFormat;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 管理员对话历史分页查询，固定按创建时间和 ID 降序，不采用客户端 orderBy。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ChatHistoryQueryRequest extends PageQuery implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;
    private Long appId;
    private Long userId;

    @Schema(description = "消息内容，模糊匹配")
    private String message;

    @Schema(description = "消息类型：user / ai / ai_error")
    private String messageType;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    @Schema(description = "创建时间起点（包含），ISO 8601")
    private LocalDateTime startTime;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    @Schema(description = "创建时间终点（包含），ISO 8601")
    private LocalDateTime endTime;
}
