-- 已有数据库的对话历史模块升级脚本；执行前备份，按原建表脚本结构仅执行一次。
-- 新建库使用 create_table.sql，不重复运行本脚本；本脚本不会由应用自动执行。
use zh_ai_code_mother;

-- AI 完整代码回复可能超过 TEXT 的 64KB 限制。
alter table chat_history
    modify column message mediumtext not null comment '消息',
    modify column messageType varchar(32) not null comment 'user/ai/ai_error',
    drop index idx_createTime,
    add index idx_createTime (isDelete, createTime, id),
    drop index idx_appId_createTime,
    add index idx_appId_createTime (appId, isDelete, createTime, id);
