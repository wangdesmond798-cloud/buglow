package cn.bugflow.system.service;

import cn.bugflow.framework.auth.LoginUser;
import cn.bugflow.framework.auth.SysUser;
import cn.bugflow.framework.auth.SysUserMapper;
import cn.bugflow.framework.auth.UserContext;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.system.dto.NotifyMessageQuery;
import cn.bugflow.system.dto.NotifySendRequest;
import cn.bugflow.system.dto.NotifyTemplateQuery;
import cn.bugflow.system.entity.NotifyMessage;
import cn.bugflow.system.entity.NotifyTemplate;
import cn.bugflow.system.mapper.NotifyMessageMapper;
import cn.bugflow.system.mapper.NotifyTemplateMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 消息提醒：站内信模板、消息发送、我的消息与已读状态 */
@Service
@RequiredArgsConstructor
public class NotifyService {
    private final NotifyTemplateMapper templateMapper;
    private final NotifyMessageMapper messageMapper;
    private final SysUserMapper userMapper;
    private final ObjectMapper objectMapper;

    // ---------------- 模板管理 ----------------

    public IPage<NotifyTemplate> pageTemplates(NotifyTemplateQuery q) {
        LambdaQueryWrapper<NotifyTemplate> w = Wrappers.<NotifyTemplate>lambdaQuery();
        if (q.getType() != null) {
            w.eq(NotifyTemplate::getType, q.getType());
        }
        if (q.getStatus() != null) {
            w.eq(NotifyTemplate::getStatus, q.getStatus());
        }
        if (StringUtils.hasText(q.getKeyword())) {
            String kw = q.getKeyword().trim();
            w.and(x -> x.like(NotifyTemplate::getName, kw)
                    .or().like(NotifyTemplate::getCode, kw)
                    .or().like(NotifyTemplate::getContent, kw));
        }
        w.orderByDesc(NotifyTemplate::getId);
        return templateMapper.selectPage(new Page<>(q.getPageNum(), q.getPageSize()), w);
    }

    public NotifyTemplate saveTemplate(NotifyTemplate req) {
        requireAdmin();
        if (!StringUtils.hasText(req.getName()) || !StringUtils.hasText(req.getCode())
                || !StringUtils.hasText(req.getContent())) {
            throw new BizException(400, "模板名称、编码和内容必填");
        }
        NotifyTemplate existed = templateMapper.selectOne(Wrappers.<NotifyTemplate>lambdaQuery()
                .eq(NotifyTemplate::getCode, req.getCode().trim())
                .last("limit 1"));
        if (existed != null && !existed.getId().equals(req.getId())) {
            throw new BizException(400, "模板编码已存在");
        }
        NotifyTemplate template = req.getId() == null ? new NotifyTemplate() : templateMapper.selectById(req.getId());
        if (template == null) {
            throw new BizException(404, "模板不存在");
        }
        template.setName(req.getName().trim());
        template.setCode(req.getCode().trim());
        template.setType(req.getType() == null ? 1 : req.getType());
        template.setNickname(StringUtils.hasText(req.getNickname()) ? req.getNickname() : "系统");
        template.setContent(req.getContent());
        template.setStatus(req.getStatus() == null ? 1 : req.getStatus());
        template.setRemark(req.getRemark());
        if (req.getId() == null) {
            templateMapper.insert(template);
        } else {
            templateMapper.updateById(template);
        }
        return template;
    }

    public void deleteTemplate(Long id) {
        requireAdmin();
        templateMapper.deleteById(id);
    }

    // ---------------- 发送与查询 ----------------

    /** 管理端主动发送站内信 */
    public NotifyMessage send(NotifySendRequest req) {
        requireAdmin();
        if (req.getUserId() == null) {
            throw new BizException(400, "接收用户必填");
        }
        if (!StringUtils.hasText(req.getTemplateCode()) && !StringUtils.hasText(req.getContent())) {
            throw new BizException(400, "模板编码或消息内容至少填写一项");
        }
        return sendToUser(req.getUserId(), req.getTemplateCode(), req.getParams(),
                req.getContent(), req.getType() == null ? 1 : req.getType());
    }

    /** 系统内部发送（定时任务/业务事件调用） */
    public NotifyMessage sendToUser(Long userId, String templateCode, Map<String, Object> params,
                                    String fallbackContent, int defaultType) {
        if (userId == null) {
            return null;
        }
        NotifyTemplate template = StringUtils.hasText(templateCode)
                ? templateMapper.selectOne(Wrappers.<NotifyTemplate>lambdaQuery()
                        .eq(NotifyTemplate::getCode, templateCode).last("limit 1"))
                : null;
        String content = template != null && StringUtils.hasText(template.getContent())
                ? render(template.getContent(), params)
                : (StringUtils.hasText(fallbackContent) ? render(fallbackContent, params) : templateCode);
        String code = StringUtils.hasText(templateCode) ? templateCode : "CUSTOM";
        int type = template != null && template.getType() != null ? template.getType() : defaultType;

        NotifyMessage message = new NotifyMessage();
        message.setUserId(userId);
        message.setUserType(1);
        message.setTemplateCode(code);
        message.setTemplateNickname(template != null && StringUtils.hasText(template.getNickname())
                ? template.getNickname() : "系统");
        message.setTemplateContent(content);
        message.setTemplateParams(toJson(params));
        message.setTemplateType(type);
        message.setReadStatus(0);
        message.setCreatedAt(LocalDateTime.now());
        messageMapper.insert(message);
        return message;
    }

    /** 给所有启用账号发送同一条提醒，供定时任务使用 */
    public int sendToAllActiveUsers(String templateCode, Map<String, Object> params,
                                    String fallbackContent, int defaultType) {
        List<SysUser> users = userMapper.selectList(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getEnabled, 1));
        if (users == null || users.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (SysUser user : users) {
            if (sendToUser(user.getId(), templateCode, params, fallbackContent, defaultType) != null) {
                count++;
            }
        }
        return count;
    }

    public IPage<NotifyMessage> pageMessages(NotifyMessageQuery q) {
        requireAdmin();
        return messageMapper.selectPage(new Page<>(q.getPageNum(), q.getPageSize()), messageWrapper(q, null));
    }

    public IPage<NotifyMessage> pageMyMessages(NotifyMessageQuery q) {
        return messageMapper.selectPage(new Page<>(q.getPageNum(), q.getPageSize()),
                messageWrapper(q, currentUser().getId()));
    }

    public long unreadCount() {
        return messageMapper.selectCount(Wrappers.<NotifyMessage>lambdaQuery()
                .eq(NotifyMessage::getUserId, currentUser().getId())
                .eq(NotifyMessage::getReadStatus, 0));
    }

    public List<NotifyMessage> latest(int size) {
        int limit = Math.max(1, Math.min(size, 50));
        return messageMapper.selectList(Wrappers.<NotifyMessage>lambdaQuery()
                .eq(NotifyMessage::getUserId, currentUser().getId())
                .orderByDesc(NotifyMessage::getId)
                .last("limit " + limit));
    }

    @Transactional(rollbackFor = Exception.class)
    public void markRead(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        Long userId = currentUser().getId();
        messageMapper.update(new NotifyMessage(), Wrappers.<NotifyMessage>lambdaUpdate()
                .in(NotifyMessage::getId, ids)
                .eq(NotifyMessage::getUserId, userId)
                .set(NotifyMessage::getReadStatus, 1)
                .set(NotifyMessage::getReadTime, LocalDateTime.now()));
    }

    @Transactional(rollbackFor = Exception.class)
    public void markAllRead() {
        messageMapper.update(new NotifyMessage(), Wrappers.<NotifyMessage>lambdaUpdate()
                .eq(NotifyMessage::getUserId, currentUser().getId())
                .eq(NotifyMessage::getReadStatus, 0)
                .set(NotifyMessage::getReadStatus, 1)
                .set(NotifyMessage::getReadTime, LocalDateTime.now()));
    }

    // ---------------- 内部方法 ----------------

    private LambdaQueryWrapper<NotifyMessage> messageWrapper(NotifyMessageQuery q, Long forceUserId) {
        LambdaQueryWrapper<NotifyMessage> w = Wrappers.<NotifyMessage>lambdaQuery();
        Long userId = forceUserId != null ? forceUserId : q.getUserId();
        if (userId != null) {
            w.eq(NotifyMessage::getUserId, userId);
        }
        if (q.getReadStatus() != null) {
            w.eq(NotifyMessage::getReadStatus, q.getReadStatus());
        }
        if (StringUtils.hasText(q.getTemplateCode())) {
            w.eq(NotifyMessage::getTemplateCode, q.getTemplateCode().trim());
        }
        if (StringUtils.hasText(q.getKeyword())) {
            String kw = q.getKeyword().trim();
            w.and(x -> x.like(NotifyMessage::getTemplateContent, kw)
                    .or().like(NotifyMessage::getTemplateCode, kw)
                    .or().like(NotifyMessage::getTemplateNickname, kw));
        }
        if (StringUtils.hasText(q.getCreatedDateFrom())) {
            w.ge(NotifyMessage::getCreatedAt, LocalDate.parse(q.getCreatedDateFrom()).atStartOfDay());
        }
        if (StringUtils.hasText(q.getCreatedDateTo())) {
            w.le(NotifyMessage::getCreatedAt, LocalDate.parse(q.getCreatedDateTo()).atTime(23, 59, 59));
        }
        w.orderByDesc(NotifyMessage::getId);
        return w;
    }

    private String render(String content, Map<String, Object> params) {
        if (content == null) {
            return "";
        }
        if (params == null || params.isEmpty()) {
            return content;
        }
        String result = content;
        for (Map.Entry<String, Object> entry : params.entrySet()) {
            result = result.replace("${" + entry.getKey() + "}",
                    entry.getValue() == null ? "" : String.valueOf(entry.getValue()));
        }
        return result;
    }

    private String toJson(Map<String, Object> params) {
        try {
            return objectMapper.writeValueAsString(params == null ? Collections.emptyMap() : params);
        } catch (Exception e) {
            return "{}";
        }
    }

    private LoginUser currentUser() {
        LoginUser user = UserContext.get();
        if (user == null) {
            throw new BizException(401, "未登录或登录已过期");
        }
        return user;
    }

    private void requireAdmin() {
        if (!"admin".equals(currentUser().getRole())) {
            throw new BizException(403, "需要管理员权限");
        }
    }
}
