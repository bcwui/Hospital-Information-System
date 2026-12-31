package com.project.his.task;

import com.alibaba.fastjson2.JSON;
import com.project.his.domain.dto.AppointmentDelayTask;
import com.project.his.domain.po.Appointment;
import com.project.his.service.business.IAppointmentReminderBizService;
import com.project.his.service.entity.AppointmentDelayQueueService;
import com.project.his.service.entity.IAppointmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AppointmentDelayConsumerTest {

    private static final String REMINDER_QUEUE = "his:appointment:delay:reminder";
    private static final String EXPIRE_QUEUE = "his:appointment:delay:expire";

    @Mock
    private AppointmentDelayQueueService delayQueueService;
    @Mock
    private IAppointmentService appointmentService;
    @Mock
    private IAppointmentReminderBizService reminderBizService;

    private AppointmentDelayConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new AppointmentDelayConsumer(delayQueueService, appointmentService, reminderBizService);
    }

    private String payload(String type, int retryCount) {
        return JSON.toJSONString(AppointmentDelayTask.builder()
                .taskId("t-1")
                .appointmentId(1L)
                .type(type)
                .retryCount(retryCount)
                .build());
    }

    private Appointment appointment() {
        Appointment a = new Appointment();
        a.setAppointmentId(1L);
        return a;
    }

    @Test
    void handle_reminderTask_delegatesToBizService() {
        Appointment a = appointment();
        when(appointmentService.getById(1L)).thenReturn(a);

        consumer.handle(payload(AppointmentDelayTask.TYPE_REMINDER, 0), REMINDER_QUEUE);

        verify(reminderBizService).sendReminderIfPending(a);
        verify(reminderBizService, never()).cancelOverdueIfPending(any());
    }

    @Test
    void handle_expireTask_delegatesToBizService() {
        Appointment a = appointment();
        when(appointmentService.getById(1L)).thenReturn(a);

        consumer.handle(payload(AppointmentDelayTask.TYPE_EXPIRE, 0), EXPIRE_QUEUE);

        verify(reminderBizService).cancelOverdueIfPending(a);
        verify(reminderBizService, never()).sendReminderIfPending(any());
    }

    @Test
    void handle_invalidOrIncompletePayload_discards() {
        consumer.handle("{not-json", REMINDER_QUEUE);
        consumer.handle("{}", REMINDER_QUEUE);
        consumer.handle(null, REMINDER_QUEUE);

        verifyNoInteractions(appointmentService, reminderBizService, delayQueueService);
    }

    @Test
    void handle_appointmentNotFound_skips() {
        when(appointmentService.getById(1L)).thenReturn(null);

        consumer.handle(payload(AppointmentDelayTask.TYPE_REMINDER, 0), REMINDER_QUEUE);

        verifyNoInteractions(reminderBizService);
    }

    @Test
    void handle_failure_requeuesWithIncrementedRetryCount() {
        Appointment a = appointment();
        when(appointmentService.getById(1L)).thenReturn(a);
        when(reminderBizService.sendReminderIfPending(a)).thenThrow(new RuntimeException("db error"));

        consumer.handle(payload(AppointmentDelayTask.TYPE_REMINDER, 0), REMINDER_QUEUE);

        ArgumentCaptor<AppointmentDelayTask> captor = ArgumentCaptor.forClass(AppointmentDelayTask.class);
        verify(delayQueueService).requeue(eq(REMINDER_QUEUE), captor.capture(), eq(AppointmentDelayConsumer.RETRY_DELAY_MS));
        assertEquals(1, captor.getValue().getRetryCount());
    }

    @Test
    void handle_failureMaxRetry_dropsTask() {
        Appointment a = appointment();
        when(appointmentService.getById(1L)).thenReturn(a);
        when(reminderBizService.sendReminderIfPending(a)).thenThrow(new RuntimeException("db error"));

        consumer.handle(payload(AppointmentDelayTask.TYPE_REMINDER, AppointmentDelayConsumer.MAX_RETRY), REMINDER_QUEUE);

        verify(delayQueueService, never()).requeue(anyString(), any(), anyLong());
    }
}
