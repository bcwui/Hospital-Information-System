package com.project.his.service.entity;

import com.project.his.domain.po.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 异步邮件发送：站内通知同步落库，邮件通过线程池异步发送，避免阻塞主流程
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AsyncMailSender {

    private final MailService mailService;
    private final IUserService userService;

    @Value("${app.mail.enabled:false}")
    private boolean mailEnabled;

    @Async("threadPoolTaskExecutor")
    public void sendNotificationMail(Long userId, String title, String content) {
        if (!mailEnabled) {
            return;
        }
        try {
            User user = userService.getById(userId);
            if (user != null && user.getEmail() != null && !user.getEmail().isBlank()) {
                mailService.sendSimpleMail(user.getEmail(), "【智慧医院】" + title, content);
            }
        } catch (Exception e) {
            log.warn("异步邮件发送失败（站内通知已保存）: userId={}, error={}", userId, e.getMessage());
        }
    }
}
