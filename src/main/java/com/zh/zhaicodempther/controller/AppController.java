package com.zh.zhaicodempther.controller;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.zh.zhaicodempther.annotation.AuthCheck;
import com.zh.zhaicodempther.common.PageResult;
import com.zh.zhaicodempther.common.Result;
import com.zh.zhaicodempther.constant.AppConstant;
import com.zh.zhaicodempther.exception.BizException;
import com.zh.zhaicodempther.exception.ErrorCode;
import com.zh.zhaicodempther.exception.ThrowUtils;
import com.zh.zhaicodempther.model.dto.app.AppAddRequest;
import com.zh.zhaicodempther.model.dto.app.AppAdminUpdateRequest;
import com.zh.zhaicodempther.model.dto.app.AppDeployRequest;
import com.zh.zhaicodempther.model.dto.app.AppQueryRequest;
import com.zh.zhaicodempther.model.dto.app.AppUpdateRequest;
import com.zh.zhaicodempther.model.entity.User;
import com.zh.zhaicodempther.model.enums.UserRoleEnum;
import com.zh.zhaicodempther.model.vo.AppVo;
import com.zh.zhaicodempther.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import com.zh.zhaicodempther.model.entity.App;
import com.zh.zhaicodempther.service.AppService;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 应用 控制层。
 *
 * @author zh
 */
@RestController
@RequestMapping("/app")
public class AppController {

    @Resource
    private AppService appService;

    @Resource
    private UserService userService;

    /**
     * 对话生成应用代码（SSE 流式返回模型输出，仅应用创建者可调用）
     * <p>
     * 每个片段封装为 {@code {"d":"片段"}}，保留片段中的空格与换行；流结束时发送 {@code event:done}。
     * 流开始后的异常不能改写成 JSON Result（响应已锁定 text/event-stream），改为发送 {@code event:error}，
     * data 为 {@code {"message":"失败原因"}}，之后流结束
     *
     * @param appId   应用 ID
     * @param prompt  用户提示词
     * @param request HTTP请求对象
     * @return JSON 封装的模型文本片段
     */
    @GetMapping(value = "/chat/gen/code", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @AuthCheck
    public Flux<ServerSentEvent<String>> chatToGenCode(@RequestParam Long appId,
                                                       @RequestParam String prompt,
                                                       HttpServletRequest request) {
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.BAD_REQUEST, "应用 id 不合法");
        ThrowUtils.throwIf(StrUtil.isBlank(prompt), ErrorCode.BAD_REQUEST, "提示词不能为空");
        User loginUser = userService.getLoginUser(request);
        Flux<String> contentFlux = appService.chatToGenCode(appId, prompt, loginUser);
        return contentFlux
                .map(chunk -> ServerSentEvent.<String>builder()
                        .data(JSONUtil.toJsonStr(Map.of("d", chunk)))
                        .build())
                .concatWith(Mono.just(ServerSentEvent.<String>builder()
                        .event("done")
                        .data("")
                        .build()))
                // 流开始后响应已锁定 text/event-stream，异常无法再写成 JSON Result；
                // 统一转成流内 error 事件，前端据此提示，避免连接被静默切断
                .onErrorResume(error -> Flux.just(ServerSentEvent.<String>builder()
                        .event("error")
                        .data(JSONUtil.toJsonStr(Map.of("message", streamErrorMessage(error))))
                        .build()));
    }

    /**
     * 流内错误文案：业务异常直接透出原因，第三方异常只给通用提示，避免泄露请求或凭据
     */
    private String streamErrorMessage(Throwable error) {
        return error instanceof BizException ? error.getMessage() : "生成中断，请稍后重试";
    }

    /**
     * 部署应用：将生成的静态资源复制到部署目录，仅应用创建者可调用
     *
     * @param appDeployRequest 部署请求，包含应用 ID
     * @param request          HTTP 请求对象，用于获取当前登录用户
     * @return 部署后可访问的 URL
     */
    @Operation(summary = "部署应用", description = "仅应用创建者可部署，复制静态资源并返回访问 URL")
    @PostMapping("/deploy")
    @AuthCheck
    public Result<String> deployApp(@RequestBody AppDeployRequest appDeployRequest, HttpServletRequest request) {
        ThrowUtils.throwIf(appDeployRequest == null || appDeployRequest.getAppId() == null
                || appDeployRequest.getAppId() <= 0, ErrorCode.BAD_REQUEST, "应用 id 不合法");
        User loginUser = userService.getLoginUser(request);
        String deployUrl = appService.deployApp(appDeployRequest.getAppId(), loginUser);
        return Result.ok(deployUrl);
    }

    /**
     * 创建应用（须填写 initPrompt）
     *
     * @param appAddRequest 创建请求
     * @param request       HTTP请求对象
     * @return 新应用的ID
     */
    @PostMapping("add")
    @AuthCheck
    public Result<Long> addApp(@RequestBody AppAddRequest appAddRequest, HttpServletRequest request) {
        ThrowUtils.throwIf(appAddRequest == null, ErrorCode.BAD_REQUEST, "应用信息不能为空");
        User loginUser = userService.getLoginUser(request);
        return Result.ok(appService.createApp(appAddRequest, loginUser));
    }

    /**
     * 根据 id 修改自己的应用名称、封面及更新时间
     *
     * @param appUpdateRequest 更新请求
     * @param request          HTTP请求对象
     * @return 更新是否成功
     */
    @PutMapping("update")
    @AuthCheck
    public Result<Boolean> updateApp(@RequestBody AppUpdateRequest appUpdateRequest, HttpServletRequest request) {
        ThrowUtils.throwIf(appUpdateRequest == null || appUpdateRequest.getId() == null || appUpdateRequest.getId() <= 0,
                ErrorCode.BAD_REQUEST, "应用 id 不合法");
        ThrowUtils.throwIf(appUpdateRequest.getAppName() == null && appUpdateRequest.getCover() == null
                && appUpdateRequest.getUpdateTime() == null, ErrorCode.BAD_REQUEST, "至少需要更新一个字段");
        ThrowUtils.throwIf(appUpdateRequest.getAppName() != null && StrUtil.isBlank(appUpdateRequest.getAppName()),
                ErrorCode.BAD_REQUEST, "应用名称不能为空");
        ThrowUtils.throwIf(appUpdateRequest.getCover() != null && appUpdateRequest.getCover().length() > 512,
                ErrorCode.BAD_REQUEST, "封面地址不能超过 512 个字符");
        User loginUser = userService.getLoginUser(request);
        checkOwnApp(appUpdateRequest.getId(), loginUser);
        LocalDateTime now = LocalDateTime.now();
        // 未传名称或封面时保留原值；只上传封面后也可直接更新，不必同时改名。
        App app = App.builder()
                .id(appUpdateRequest.getId())
                .appName(appUpdateRequest.getAppName())
                .cover(appUpdateRequest.getCover())
                .updateTime(appUpdateRequest.getUpdateTime() != null ? appUpdateRequest.getUpdateTime() : now)
                .editTime(now)
                .build();
        boolean result = appService.updateById(app);
        ThrowUtils.throwIf(!result, ErrorCode.INTERNAL_SERVER_ERROR, "更新应用失败");
        return Result.ok(true);
    }

    /**
     * 根据 id 删除自己的应用
     *
     * @param id      应用主键
     * @param request HTTP请求对象
     * @return 删除是否成功
     */
    @DeleteMapping("delete/{id}")
    @AuthCheck
    public Result<Boolean> deleteApp(@PathVariable Long id, HttpServletRequest request) {
        ThrowUtils.throwIf(id == null || id <= 0, ErrorCode.BAD_REQUEST, "应用 id 不合法");
        User loginUser = userService.getLoginUser(request);
        checkOwnApp(id, loginUser);
        boolean result = appService.deleteApp(id);
        ThrowUtils.throwIf(!result, ErrorCode.INTERNAL_SERVER_ERROR, "删除应用失败");
        return Result.ok(true);
    }

    /**
     * 根据 id 查看应用详情
     *
     * @param id 应用主键
     * @return 应用视图（附带创建者信息）
     */
    @GetMapping("get/vo/{id}")
    @AuthCheck
    public Result<AppVo> getAppVoById(@PathVariable Long id) {
        ThrowUtils.throwIf(id == null || id <= 0, ErrorCode.BAD_REQUEST, "应用 id 不合法");
        App app = appService.getById(id);
        ThrowUtils.throwIf(app == null, ErrorCode.DATA_NOT_FOUND, "应用不存在");
        return Result.ok(appService.getAppVo(app));
    }

    /**
     * 分页查询自己的应用列表（支持根据名称查询，每页最多 20 个）
     *
     * @param query   分页参数与应用名称
     * @param request HTTP请求对象
     * @return 应用视图分页结果
     */
    @GetMapping("my/list/page/vo")
    @AuthCheck
    public Result<PageResult<AppVo>> listMyAppVoByPage(@ParameterObject AppQueryRequest query, HttpServletRequest request) {
        ThrowUtils.throwIf(query.getPageSize() > AppConstant.USER_APP_MAX_PAGE_SIZE, ErrorCode.BAD_REQUEST,
                "每页最多查询 " + AppConstant.USER_APP_MAX_PAGE_SIZE + " 个应用");
        User loginUser = userService.getLoginUser(request);
        // 只开放名称查询，其余条件由后端限定为当前用户
        AppQueryRequest condition = new AppQueryRequest();
        condition.setAppName(query.getAppName());
        condition.setUserId(loginUser.getId());
        return Result.ok(pageAppVo(appService.getQueryWrapper(condition), query));
    }

    /**
     * 分页查询精选的应用列表（支持根据名称查询，每页最多 20 个）
     *
     * @param query 分页参数与应用名称
     * @return 应用视图分页结果
     */
    @GetMapping("good/list/page/vo")
    @AuthCheck
    public Result<PageResult<AppVo>> listGoodAppVoByPage(@ParameterObject AppQueryRequest query) {
        ThrowUtils.throwIf(query.getPageSize() > AppConstant.USER_APP_MAX_PAGE_SIZE, ErrorCode.BAD_REQUEST,
                "每页最多查询 " + AppConstant.USER_APP_MAX_PAGE_SIZE + " 个应用");
        // 只开放名称查询，优先级固定为精选
        AppQueryRequest condition = new AppQueryRequest();
        condition.setAppName(query.getAppName());
        condition.setPriority(AppConstant.GOOD_APP_PRIORITY);
        return Result.ok(pageAppVo(appService.getQueryWrapper(condition), query));
    }

    // endregion

    // region 管理员接口

    /**
     * 【管理员】根据 id 删除任意应用
     *
     * @param id 应用主键
     * @return 删除是否成功
     */
    @DeleteMapping("admin/delete/{id}")
    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    public Result<Boolean> deleteAppByAdmin(@PathVariable Long id) {
        ThrowUtils.throwIf(id == null || id <= 0, ErrorCode.BAD_REQUEST, "应用 id 不合法");
        ThrowUtils.throwIf(appService.getById(id) == null, ErrorCode.DATA_NOT_FOUND, "应用不存在");
        boolean result = appService.deleteApp(id);
        ThrowUtils.throwIf(!result, ErrorCode.INTERNAL_SERVER_ERROR, "删除应用失败");
        return Result.ok(true);
    }

    /**
     * 【管理员】根据 id 更新任意应用（支持更新应用名称、应用封面、优先级）
     *
     * @param appAdminUpdateRequest 更新请求
     * @return 更新是否成功
     */
    @PutMapping("admin/update")
    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    public Result<Boolean> updateAppByAdmin(@RequestBody AppAdminUpdateRequest appAdminUpdateRequest) {
        ThrowUtils.throwIf(appAdminUpdateRequest == null || appAdminUpdateRequest.getId() == null || appAdminUpdateRequest.getId() <= 0,
                ErrorCode.BAD_REQUEST, "应用 id 不合法");
        ThrowUtils.throwIf(appAdminUpdateRequest.getAppName() == null && appAdminUpdateRequest.getCover() == null
                && appAdminUpdateRequest.getPriority() == null, ErrorCode.BAD_REQUEST, "至少需要更新一个字段");
        ThrowUtils.throwIf(appAdminUpdateRequest.getAppName() != null && StrUtil.isBlank(appAdminUpdateRequest.getAppName()),
                ErrorCode.BAD_REQUEST, "应用名称不能为空");
        ThrowUtils.throwIf(appService.getById(appAdminUpdateRequest.getId()) == null, ErrorCode.DATA_NOT_FOUND, "应用不存在");
        // 为 null 的字段不参与更新
        App app = App.builder()
                .id(appAdminUpdateRequest.getId())
                .appName(appAdminUpdateRequest.getAppName())
                .cover(appAdminUpdateRequest.getCover())
                .priority(appAdminUpdateRequest.getPriority())
                .editTime(LocalDateTime.now())
                .build();
        boolean result = appService.updateById(app);
        ThrowUtils.throwIf(!result, ErrorCode.INTERNAL_SERVER_ERROR, "更新应用失败");
        return Result.ok(true);
    }

    /**
     * 【管理员】分页查询应用列表（支持根据除时间外的任何字段查询，每页数量不受 20 条限制）
     *
     * @param query 分页参数与查询条件
     * @return 应用视图分页结果
     */
    @GetMapping("admin/list/page/vo")
    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    public Result<PageResult<AppVo>> listAppVoByPageByAdmin(@ParameterObject AppQueryRequest query) {
        return Result.ok(pageAppVo(appService.getQueryWrapper(query), query));
    }

    /**
     * 【管理员】根据 id 查看应用详情
     *
     * @param id 应用主键
     * @return 应用视图（附带创建者信息）
     */
    @GetMapping("admin/get/vo/{id}")
    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    public Result<AppVo> getAppVoByIdByAdmin(@PathVariable Long id) {
        ThrowUtils.throwIf(id == null || id <= 0, ErrorCode.BAD_REQUEST, "应用 id 不合法");
        App app = appService.getById(id);
        ThrowUtils.throwIf(app == null, ErrorCode.DATA_NOT_FOUND, "应用不存在");
        return Result.ok(appService.getAppVo(app));
    }

    // endregion

    /**
     * 校验应用存在且属于当前登录用户
     */
    private void checkOwnApp(Long id, User loginUser) {
        App oldApp = appService.getById(id);
        ThrowUtils.throwIf(oldApp == null, ErrorCode.DATA_NOT_FOUND, "应用不存在");
        ThrowUtils.throwIf(!loginUser.getId().equals(oldApp.getUserId()), ErrorCode.FORBIDDEN, "只能操作自己的应用");
    }

    /**
     * 按查询条件分页并转换为应用视图
     */
    private PageResult<AppVo> pageAppVo(QueryWrapper queryWrapper, AppQueryRequest query) {
        Page<App> appPage = appService.page(Page.of(query.getPageNum(), query.getPageSize()), queryWrapper);
        List<AppVo> appVoList = appService.getAppVoList(appPage.getRecords());
        return PageResult.of(appVoList, appPage.getTotalRow(), query);
    }
}
