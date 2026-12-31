package com.project.his.service.entity;

import com.alibaba.fastjson2.JSON;
import com.project.his.common.Constants;
import com.project.his.config.AppointmentProperties;
import com.project.his.domain.dto.AppointmentDelayTask;
import com.project.his.domain.po.Appointment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RBlockingQueue;
import org.redisson.api.RBucket;
import org.redisson.api.RDelayedQueue;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.Codec;
import org.redisson.client.codec.StringCodec;

import java.time.LocalDate;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AppointmentDelayQueueServiceTest {

    @Mock
    private RedissonClient redissonClient;
    @Mock
    private RBlockingQueue<String> reminderQueue;
    @Mock
    private RBlockingQueue<String> expireQueue;
    @Mock
    private RDelayedQueue<String> reminderDelayedQueue;
    @Mock
    private RDelayedQueue<String> expireDelayedQueue;
    @Mock
    private RBucket<String> cancelBucket;

    private AppointmentProperties properties;
    private AppointmentDelayQueueService service;

    @BeforeEach
    void setUp() {
        properties = new AppointmentProperties();
        service = new AppointmentDelayQueueService(redissonClient, properties);
    }

    private Appointment buildAppointment(LocalDate date) {
        Appointment appointment = new Appointment();
        appointment.setAppointmentId(1L);
        appointment.setPatientId(2L);
        appointment.setDoctorId(3L);
        appointment.setScheduleId(4L);
        appointment.setAppointmentDate(date);
        appointment.setTimeSlot("上午");
        return appointment;
    }

    private void stubQueues() {
        when(redissonClient.<String>getBlockingQueue(eq(Constants.RedisKey.APPOINTMENT_DELAY_REMINDER), any(Codec.class)))
                .thenReturn(reminderQueue);
        when(redissonClient.<String>getBlockingQueue(eq(Constants.RedisKey.APPOINTMENT_DELAY_EXPIRE), any(Codec.class)))
                .thenReturn(expireQueue);
        when(redissonClient.getDelayedQueue(reminderQueue)).thenReturn(reminderDelayedQueue);
        when(redissonClient.getDelayedQueue(expireQueue)).thenReturn(expireDelayedQueue);
    }

    @Test
    void scheduleAppointmentTasks_futureAppointment_enqueuesReminderAndExpire() {
        stubQueues();

        service.scheduleAppointmentTasks(buildAppointment(LocalDate.now().plusDays(3)));

        ArgumentCaptor<String> reminderCaptor = ArgumentCaptor.forClass(String.class);
        verify(reminderDelayedQueue).offer(reminderCaptor.capture(), anyLong(), eq(TimeUnit.MILLISECONDS));
        verify(expireDelayedQueue).offer(anyString(), anyLong(), eq(TimeUnit.MILLISECONDS));

        AppointmentDelayTask task = JSON.parseObject(reminderCaptor.getValue(), AppointmentDelayTask.class);
        assertEquals(AppointmentDelayTask.TYPE_REMINDER, task.getType());
        assertEquals(1L, task.getAppointmentId());
        assertEquals(0, task.getRetryCount());
        assertEquals("上午", task.getTimeSlot());
    }

    @Test
    void scheduleAppointmentTasks_todayAppointment_reminderImmediateAndExpireFuture() {
        stubQueues();

        service.scheduleAppointmentTasks(buildAppointment(LocalDate.now()));

        ArgumentCaptor<String> expireCaptor = ArgumentCaptor.forClass(String.class);
        verify(reminderDelayedQueue).offer(anyString(), anyLong(), eq(TimeUnit.MILLISECONDS));
        verify(expireDelayedQueue).offer(expireCaptor.capture(), anyLong(), eq(TimeUnit.MILLISECONDS));
        AppointmentDelayTask expireTask = JSON.parseObject(expireCaptor.getValue(), AppointmentDelayTask.class);
        assertEquals(AppointmentDelayTask.TYPE_EXPIRE, expireTask.getType());
    }

    @Test
    void scheduleAppointmentTasks_disabled_skipsAll() {
        properties.getReminder().setEnabled(false);

        service.scheduleAppointmentTasks(buildAppointment(LocalDate.now().plusDays(1)));

        verifyNoInteractions(redissonClient);
    }

    @Test
    void scheduleAppointmentTasks_pastAppointment_skipsAll() {
        service.scheduleAppointmentTasks(buildAppointment(LocalDate.now().minusDays(2)));

        verifyNoInteractions(redissonClient);
    }

    @Test
    void scheduleAppointmentTasks_redisFailure_doesNotThrow() {
        when(redissonClient.getBlockingQueue(anyString(), any())).thenThrow(new RuntimeException("redis down"));

        assertDoesNotThrow(() -> service.scheduleAppointmentTasks(buildAppointment(LocalDate.now().plusDays(2))));
    }

    @Test
    void cancelTasks_setsMarkerAndIsCancelledReadsIt() {
        String key = Constants.RedisKey.APPOINTMENT_DELAY_CANCEL + 5L;
        when(redissonClient.<String>getBucket(eq(key), eq(StringCodec.INSTANCE))).thenReturn(cancelBucket);

        service.cancelTasks(5L);
        verify(cancelBucket).set("1", 3L, TimeUnit.DAYS);

        when(cancelBucket.isExists()).thenReturn(true);
        assertTrue(service.isCancelled(5L));
        assertFalse(service.isCancelled(null));
    }

    @Test
    void requeue_offersToDelayedQueue() {
        when(redissonClient.<String>getBlockingQueue(eq(Constants.RedisKey.APPOINTMENT_DELAY_REMINDER), any(Codec.class)))
                .thenReturn(reminderQueue);
        when(redissonClient.getDelayedQueue(reminderQueue)).thenReturn(reminderDelayedQueue);

        service.requeue(Constants.RedisKey.APPOINTMENT_DELAY_REMINDER,
                AppointmentDelayTask.builder().appointmentId(1L).type("REMINDER").retryCount(1).build(), 30_000L);

        verify(reminderDelayedQueue).offer(anyString(), eq(30_000L), eq(TimeUnit.MILLISECONDS));
    }
}
