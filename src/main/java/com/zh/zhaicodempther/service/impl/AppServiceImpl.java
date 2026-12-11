package com.zh.zhaicodempther.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import com.zh.zhaicodempther.constant.AppConstant;
import com.zh.zhaicodempther.core.AiCodeGeneratorFacade;
import com.zh.zhaicodempther.exception.BizException;
import com.zh.zhaicodempther.exception.ErrorCode;
import com.zh.zhaicodempther.exception.ThrowUtils;
import com.zh.zhaicodempther.model.dto.app.AppAddRequest;
import com.zh.zhaicodempther.model.dto.app.AppQueryRequest;
import com.zh.zhaicodempther.model.entity.App;
import com.zh.zhaicodempther.mapper.AppMapper;
import com.zh.zhaicodempther.model.entity.User;
import com.zh.zhaicodempther.model.enums.ChatHistoryMessageTypeEnum;
import com.zh.zhaicodempther.model.enums.CodeGenTypeEnum;
import com.zh.zhaicodempther.model.vo.AppVo;
import com.zh.zhaicodempther.model.vo.UserVo;
import com.zh.zhaicodempther.service.AppService;
import com.zh.zhaicodempther.service.ChatHistoryService;
import com.zh.zhaicodempther.service.UserService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.FileSystemUtils;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * 应用 服务层实现。
 *
 * @author zh
 */
@Slf4j
@Service
public class AppServiceImpl extends ServiceImpl<AppMapper, App>  implements AppService{

    @Resource
    private UserService userService;

    @Resource
    private AiCodeGeneratorFacade aiCodeGeneratorFacade;

    @Resource
    private ChatHistoryService chatHistoryService;

    /**
     * 创建应用
     * @param appAddRequest 创建请求，initPrompt 必填，codeGenType 选填（不传默认多文件）
     * @param loginUser 当前登录用户，作为应用创建者
     * @return 新应用的ID
     */
    @Override
    public long createApp(AppAddRequest appAddRequest, User loginUser) {
        // 1.校验参数
        String initPrompt = appAddRequest.getInitPrompt();
        ThrowUtils.throwIf(StrUtil.isBlank(initPrompt), ErrorCode.BAD_REQUEST, "初始化 prompt 不能为空");
        // 生成类型创建后固定（实例缓存与记忆都按应用区分），在入口校验；不传保持原先的多文件默认
        String codeGenTypeValue = appAddRequest.getCodeGenType();
        CodeGenTypeEnum codeGenType = StrUtil.isBlank(codeGenTypeValue)
                ? CodeGenTypeEnum.MULTI_FILE : CodeGenTypeEnum.getEnumByValue(codeGenTypeValue);
        ThrowUtils.throwIf(codeGenType == null, ErrorCode.BAD_REQUEST, "代码生成类型不合法");
        // 2.构造应用：名称暂取 prompt 前若干字
        App app = App.builder()
                .appName(StrUtil.sub(initPrompt.trim(), 0, AppConstant.DEFAULT_APP_NAME_LENGTH))
                .initPrompt(initPrompt)
                .codeGenType(codeGenType.getValue())
                .priority(AppConstant.DEFAULT_APP_PRIORITY)
                .userId(loginUser.getId())
                .build();
        // 3.保存
        boolean save = this.save(app);
        if (!save) {
            throw new BizException(ErrorCode.INTERNAL_SERVER_ERROR, "创建应用失败");
        }
        return app.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteApp(Long appId) {
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.BAD_REQUEST, "应用 id 不合法");
        // 消息写入也持有同一应用行锁，删除后禁止异步回复重新写入历史。
        App app = this.getOne(QueryWrapper.create().eq(App::getId, appId).forUpdate());
        ThrowUtils.throwIf(app == null, ErrorCode.DATA_NOT_FOUND, "应用不存在");
        ThrowUtils.throwIf(!this.removeById(appId), ErrorCode.INTERNAL_SERVER_ERROR, "删除应用失败");
        ThrowUtils.throwIf(!chatHistoryService.removeByAppId(appId),
                ErrorCode.INTERNAL_SERVER_ERROR, "删除应用对话历史失败");
        return true;
    }

    /**
     * 将应用实体转换为应用视图（附带脱敏后的创建者信息）
     * @param app 应用实体
     * @return 应用视图，app 为 null 时返回 null
     */
    @Override
    public AppVo getAppVo(App app) {
        if (app == null) {
            return null;
        }
        AppVo appVo = new AppVo();
        BeanUtil.copyProperties(app, appVo);
        if (app.getUserId() != null) {
            appVo.setUser(userService.getUserVo(userService.getById(app.getUserId())));
        }
        return appVo;
    }

    /**
     * 批量将应用实体转换为应用视图，创建者信息批量查询避免 N+1
     * @param appList 应用实体列表
     * @return 应用视图列表，入参为空时返回空列表
     */
    @Override
    public List<AppVo> getAppVoList(List<App> appList) {
        if (CollUtil.isEmpty(appList)) {
            return List.of();
        }
        // 1.一次查出所有创建者
        Set<Long> userIds = appList.stream().map(App::getUserId).collect(Collectors.toSet());
        Map<Long, UserVo> userVoMap = userService.listByIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, userService::getUserVo, (a, b) -> a));
        // 2.组装视图
        return appList.stream().map(app -> {
            AppVo appVo = new AppVo();
            BeanUtil.copyProperties(app, appVo);
            appVo.setUser(userVoMap.get(app.getUserId()));
            return appVo;
        }).toList();
    }

    /**
     * 根据查询请求构造查询条件（不含时间字段），默认按创建时间倒序
     * @param appQueryRequest 查询请求
     * @return 查询条件
     */
    @Override
    public QueryWrapper getQueryWrapper(AppQueryRequest appQueryRequest) {
        ThrowUtils.throwIf(appQueryRequest == null, ErrorCode.BAD_REQUEST, "查询参数不能为空");
        // 列名一律使用方法引用，走实体 @Column 映射（表列名为驼峰）
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq(App::getId, appQueryRequest.getId(), appQueryRequest.getId() != null)
                .like(App::getAppName, appQueryRequest.getAppName(), StrUtil.isNotBlank(appQueryRequest.getAppName()))
                .like(App::getCover, appQueryRequest.getCover(), StrUtil.isNotBlank(appQueryRequest.getCover()))
                .like(App::getInitPrompt, appQueryRequest.getInitPrompt(), StrUtil.isNotBlank(appQueryRequest.getInitPrompt()))
                .eq(App::getCodeGenType, appQueryRequest.getCodeGenType(), StrUtil.isNotBlank(appQueryRequest.getCodeGenType()))
                .eq(App::getDeployKey, appQueryRequest.getDeployKey(), StrUtil.isNotBlank(appQueryRequest.getDeployKey()))
                .eq(App::getPriority, appQueryRequest.getPriority(), appQueryRequest.getPriority() != null)
                .eq(App::getUserId, appQueryRequest.getUserId(), appQueryRequest.getUserId() != null)
                .orderBy(App::getCreateTime, false);
        return queryWrapper;
    }

    @Override
    public Flux<String> chatToGenCode(Long appId, String prompt, User loginUser) {
        // 1.校验应用 ID、提示词和登录身份
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.BAD_REQUEST, "应用 id 不合法");
        ThrowUtils.throwIf(StrUtil.isBlank(prompt), ErrorCode.BAD_REQUEST, "提示词不能为空");
        ThrowUtils.throwIf(loginUser == null || loginUser.getId() == null, ErrorCode.UNAUTHORIZED, "用户未登录");

        // 2.查询应用信息
        App app = this.getById(appId);
        ThrowUtils.throwIf(app == null, ErrorCode.DATA_NOT_FOUND, "应用不存在");

        // 3.仅应用创建者可以对话生成代码
        ThrowUtils.throwIf(!loginUser.getId().equals(app.getUserId()), ErrorCode.FORBIDDEN, "只能操作自己的应用");

        // 4.将应用保存的生成类型转换为枚举；不合法的 value 在这里就会被拦下。
        // 不再维护「支持哪些类型」的白名单：支持性由枚举的 OutputMode + 门面里对枚举穷尽的 switch 在编译期保证，
        // 新增类型只改枚举与提示词，不需要回到这里补条件（旧白名单会让 Vue 请求在进 AI 链路前就被 400 拒掉）
        CodeGenTypeEnum codeGenType = CodeGenTypeEnum.getEnumByValue(app.getCodeGenType());
        ThrowUtils.throwIf(codeGenType == null, ErrorCode.BAD_REQUEST, "应用的代码生成类型不合法");

        // 5.订阅时先提交用户消息；每次订阅独立拼接，AI 失败不能回滚已保存的用户消息。
        return Flux.defer(() -> {
            chatHistoryService.addChatMessage(appId, prompt, ChatHistoryMessageTypeEnum.USER, loginUser.getId());
            StringBuffer response = new StringBuffer();
            AtomicBoolean terminal = new AtomicBoolean();
            return Flux.defer(() -> aiCodeGeneratorFacade.generateAndSaveCodeStream(prompt, codeGenType, appId))
                    // JDBC 是阻塞调用，完成 / 错误回调移到 boundedElastic，不能占用模型网络线程。
                    .publishOn(Schedulers.boundedElastic())
                    .doOnNext(response::append)
                    .doOnComplete(() -> {
                        ThrowUtils.throwIf(StrUtil.isBlank(response), ErrorCode.BUSINESS_ERROR, "AI 返回内容为空");
                        chatHistoryService.addChatMessage(appId, response.toString(),
                                ChatHistoryMessageTypeEnum.AI, loginUser.getId());
                        terminal.set(true);
                    })
                    .doOnError(error -> {
                        if (terminal.compareAndSet(false, true)) {
                            saveFailedChat(appId, loginUser.getId(), response.toString(), error);
                        }
                    })
                    .doOnCancel(() -> {
                        if (terminal.compareAndSet(false, true)) {
                            saveFailedChat(appId, loginUser.getId(), response.toString(), null);
                        }
                    });
        }).subscribeOn(Schedulers.boundedElastic());
    }

    /** 失败历史保留已收到的片段；原始第三方错误只进日志，避免泄露请求或凭据。 */
    private void saveFailedChat(Long appId, Long userId, String partialResponse, Throwable error) {
        String reason = error == null ? "客户端断开连接或取消请求"
                : error instanceof BizException ? error.getMessage()
                : "模型调用异常（" + error.getClass().getSimpleName() + "），请稍后重试";
        String message = (StrUtil.isBlank(partialResponse) ? "" : partialResponse + "\n\n")
                + "【AI 回复失败或中断：" + reason + "】";
        if (error != null) {
            log.error("应用 {} 对话生成失败", appId, error);
        }
        try {
            chatHistoryService.addChatMessage(appId, message, ChatHistoryMessageTypeEnum.AI_ERROR, userId);
        } catch (Exception saveError) {
            // 数据库不可用或应用已删除时无法写入；保留原始流异常，不以记录失败覆盖它。
            log.error("应用 {} 失败对话历史保存失败", appId, saveError);
            if (error != null && saveError != error) {
                error.addSuppressed(saveError);
            }
        }
    }

    @Override
    public String deployApp(Long appId, User loginUser) {
        //  1.校验应用 ID 和登录身份
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.BAD_REQUEST, "应用 id 不合法");
        ThrowUtils.throwIf(loginUser == null || loginUser.getId() == null, ErrorCode.UNAUTHORIZED, "用户未登录");

        //  2.查询应用信息
        App app = this.getById(appId);
        ThrowUtils.throwIf(app == null, ErrorCode.DATA_NOT_FOUND, "应用不存在");

        //  3.仅应用创建者可以部署应用
        ThrowUtils.throwIf(!loginUser.getId().equals(app.getUserId()), ErrorCode.FORBIDDEN, "只能部署自己的应用");

        //  4.检查是否已有deployKey 如果没有生成6位deployKey(字母 + 数字)
        String deployKey = app.getDeployKey();
        if (StrUtil.isBlank(deployKey)) {
            // 同时检查数据库和目录，避免随机标识碰撞覆盖其他应用；最多尝试 10 次
            for (int attempt = 0; attempt < 10; attempt++) {
                String candidate = RandomUtil.randomString(6);
                if (!Files.exists(Paths.get(AppConstant.CODE_DEPLOY_ROOT_DIR, candidate))
                        && this.count(QueryWrapper.create().eq(App::getDeployKey, candidate)) == 0) {
                    deployKey = candidate;
                    break;
                }
            }
            ThrowUtils.throwIf(StrUtil.isBlank(deployKey), ErrorCode.INTERNAL_SERVER_ERROR, "生成部署标识失败，请重试");
        }
        ThrowUtils.throwIf(!deployKey.matches("[a-zA-Z0-9]{6}"), ErrorCode.BAD_REQUEST, "应用的部署标识不合法");

        //  5.获取代码生成类型 获取代码原始路径
        CodeGenTypeEnum codeGenType = CodeGenTypeEnum.getEnumByValue(app.getCodeGenType());
        ThrowUtils.throwIf(codeGenType == null, ErrorCode.BAD_REQUEST, "应用的代码生成类型不合法");
        Path sourceDir = Paths.get(AppConstant.CODE_OUTPUT_ROOT_DIR, codeGenType.getValue() + "_" + appId);

        //  6.检查路径是否存在文件
        ThrowUtils.throwIf(!Files.isDirectory(sourceDir) || !Files.isRegularFile(sourceDir.resolve("index.html")),
                ErrorCode.OPERATION_NOT_ALLOWED, "应用代码尚未生成或缺少 index.html，请先生成代码");

        //  7.工具模式（如 Vue 工程）产出的是需要构建的源码，静态复制会得到白页，本入口暂不支持
        ThrowUtils.throwIf(codeGenType.getMode() == CodeGenTypeEnum.OutputMode.TOOL,
                ErrorCode.OPERATION_NOT_ALLOWED, "该生成类型的产物需要构建后才能访问，暂未支持直接部署");

        //  8.复制文件到指定目录
        Path deployDir = Paths.get(AppConstant.CODE_DEPLOY_ROOT_DIR, deployKey);
        try {
            // 复制目录内容（含子目录），重复部署覆盖同名文件，不增加一层原目录名
            FileSystemUtils.copyRecursively(sourceDir, deployDir);
        } catch (IOException e) {
            throw new BizException(ErrorCode.INTERNAL_SERVER_ERROR, "复制应用代码失败", e);
        }

        //  9.更新数据库
        App updateApp = App.builder()
                .id(appId)
                .deployKey(deployKey)
                .deployedTime(LocalDateTime.now())
                .build();
        ThrowUtils.throwIf(!this.updateById(updateApp), ErrorCode.INTERNAL_SERVER_ERROR, "更新应用部署信息失败");

        //  10.返回可访问的 URL 地址
        return AppConstant.CODE_DEPLOY_HOST + "/" + deployKey + "/";
    }
}
