package cn.bugflow.system.controller;

import cn.bugflow.framework.common.R;
import cn.bugflow.system.dto.NotifyMessageQuery;
import cn.bugflow.system.dto.NotifySendRequest;
import cn.bugflow.system.dto.NotifyTemplateQuery;
import cn.bugflow.system.entity.NotifyMessage;
import cn.bugflow.system.entity.NotifyTemplate;
import cn.bugflow.system.service.NotifyService;
import com.baomidou.mybatisplus.core.metadata.IPage;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/notify")
@RequiredArgsConstructor
public class NotifyController {
    private final NotifyService notifyService;

    @GetMapping("/templates")
    public R<IPage<NotifyTemplate>> templates(NotifyTemplateQuery q) {
        return R.ok(notifyService.pageTemplates(q));
    }

    @PostMapping("/templates")
    public R<NotifyTemplate> saveTemplate(@RequestBody NotifyTemplate req) {
        return R.ok(notifyService.saveTemplate(req));
    }

    @PutMapping("/templates/{id}")
    public R<NotifyTemplate> updateTemplate(@PathVariable Long id, @RequestBody NotifyTemplate req) {
        req.setId(id);
        return R.ok(notifyService.saveTemplate(req));
    }

    @DeleteMapping("/templates/{id}")
    public R<Void> deleteTemplate(@PathVariable Long id) {
        notifyService.deleteTemplate(id);
        return R.ok();
    }

    @PostMapping("/send")
    public R<NotifyMessage> send(@RequestBody NotifySendRequest req) {
        return R.ok(notifyService.send(req));
    }

    @GetMapping("/messages")
    public R<IPage<NotifyMessage>> messages(NotifyMessageQuery q) {
        return R.ok(notifyService.pageMessages(q));
    }

    @GetMapping("/my")
    public R<IPage<NotifyMessage>> myMessages(NotifyMessageQuery q) {
        return R.ok(notifyService.pageMyMessages(q));
    }

    @GetMapping("/my/unread-count")
    public R<Long> unreadCount() {
        return R.ok(notifyService.unreadCount());
    }

    @GetMapping("/my/latest")
    public R<List<NotifyMessage>> latest(@RequestParam(defaultValue = "10") int size) {
        return R.ok(notifyService.latest(size));
    }

    @PutMapping("/my/read")
    public R<Void> markRead(@RequestBody List<Long> ids) {
        notifyService.markRead(ids);
        return R.ok();
    }

    @PutMapping("/my/read-all")
    public R<Void> markAllRead() {
        notifyService.markAllRead();
        return R.ok();
    }
}
