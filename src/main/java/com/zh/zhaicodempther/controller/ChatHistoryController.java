package com.zh.zhaicodempther.controller;

import com.mybatisflex.core.paginate.Page;
import com.zh.zhaicodempther.annotation.AuthCheck;
import com.zh.zhaicodempther.common.PageResult;
import com.zh.zhaicodempther.common.Result;
import com.zh.zhaicodempther.exception.ErrorCode;
import com.zh.zhaicodempther.exception.ThrowUtils;
import com.zh.zhaicodempther.model.dto.chatHistory.ChatHistoryAppQueryRequest;
import com.zh.zhaicodempther.model.dto.chatHistory.ChatHistoryQueryRequest;
import com.zh.zhaicodempther.model.entity.ChatHistory;
import com.zh.zhaicodempther.model.entity.User;
import com.zh.zhaicodempther.model.enums.UserRoleEnum;
import com.zh.zhaicodempther.model.vo.ChatHistoryPageVo;
import com.zh.zhaicodempther.model.vo.ChatHistoryVo;
import com.zh.zhaicodempther.service.ChatHistoryService;
import com.zh.zhaicodempther.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 对话历史 控制层。
 *
 * @author zh
 */
@RestController
@RequestMapping("/chatHistory")
@Tag(name = "对话历史")
public class ChatHistoryController {

    @Resource
    private ChatHistoryService chatHistoryService;

    @Resource
    private UserService userService;

    /**
     * 加载应用历史，首次只传 appId，更多历史传上一批 nextCursor 作为 beforeId。
     * 查询只读取历史，不会触发初始化提示词或调用模型。
     */
    @Operation(summary = "加载应用对话历史", description = "仅创建者或管理员；固定最新 10 条，支持向前加载")
    @GetMapping("app/list/page/vo")
    @AuthCheck
    public Result<ChatHistoryPageVo> listAppChatHistory(@ParameterObject ChatHistoryAppQueryRequest query,
                                                       HttpServletRequest request) {
        User loginUser = userService.getLoginUser(request);
        return Result.ok(chatHistoryService.listAppChatHistory(query, loginUser));
    }

    /**
     * 管理员跨应用内容监管，支持应用、用户、类型、内容和时间范围筛选。
     */
    @Operation(summary = "【管理员】分页查询对话历史", description = "所有应用，固定按创建时间和 ID 降序")
    @GetMapping("admin/list/page/vo")
    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    public Result<PageResult<ChatHistoryVo>> listChatHistoryByPageByAdmin(
            @ParameterObject ChatHistoryQueryRequest query, HttpServletRequest request) {
        User loginUser = userService.getLoginUser(request);
        // 方法体再次校验，保证非 AOP 调用也不会越权读取所有应用历史。
        UserRoleEnum role = UserRoleEnum.getEnumByValue(loginUser.getUserRole());
        ThrowUtils.throwIf(role == null || !role.hasPermission(UserRoleEnum.ADMIN), ErrorCode.FORBIDDEN);
        Page<ChatHistory> page = chatHistoryService.page(Page.of(query.getPageNum(), query.getPageSize()),
                chatHistoryService.getQueryWrapper(query));
        return Result.ok(PageResult.of(chatHistoryService.getChatHistoryVoList(page.getRecords()),
                page.getTotalRow(), query));
    }

}
