package com.project.his.service.entity;

import com.project.his.domain.po.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AsyncMailSenderTest {

    @Mock
    private MailService mailService;
    @Mock
    private IUserService userService;

    private AsyncMailSender sender;

    @BeforeEach
    void setUp() {
        sender = new AsyncMailSender(mailService, userService);
        ReflectionTestUtils.setField(sender, "mailEnabled", true);
    }

    @Test
    void sendNotificationMail_sendsWhenEnabledAndEmailPresent() {
        User user = new User();
        user.setId(1L);
        user.setEmail("patient@example.com");
        when(userService.getById(1L)).thenReturn(user);

        sender.sendNotificationMail(1L, "预约提醒", "内容");

        verify(mailService).sendSimpleMail(eq("patient@example.com"), contains("【智慧医院】"), eq("内容"));
    }

    @Test
    void sendNotificationMail_disabled_skips() {
        ReflectionTestUtils.setField(sender, "mailEnabled", false);

        sender.sendNotificationMail(1L, "预约提醒", "内容");

        verifyNoInteractions(userService, mailService);
    }

    @Test
    void sendNotificationMail_blankEmail_skips() {
        User user = new User();
        user.setId(1L);
        user.setEmail("  ");
        when(userService.getById(1L)).thenReturn(user);

        sender.sendNotificationMail(1L, "预约提醒", "内容");

        verify(mailService, never()).sendSimpleMail(anyString(), anyString(), anyString());
    }

    @Test
    void sendNotificationMail_exceptionSwallowed() {
        when(userService.getById(1L)).thenThrow(new RuntimeException("db down"));

        assertDoesNotThrow(() -> sender.sendNotificationMail(1L, "预约提醒", "内容"));
    }
}
