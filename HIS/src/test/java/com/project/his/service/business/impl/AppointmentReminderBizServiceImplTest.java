package com.project.his.service.business.impl;

import com.project.his.common.Constants;
import com.project.his.domain.enums.AppointmentStatus;
import com.project.his.domain.po.Appointment;
import com.project.his.domain.po.Doctor;
import com.project.his.domain.po.Patient;
import com.project.his.domain.po.User;
import com.project.his.service.business.INotificationBizService;
import com.project.his.service.entity.AppointmentDelayQueueService;
import com.project.his.service.entity.IAppointmentService;
import com.project.his.service.entity.IDoctorService;
import com.project.his.service.entity.IPatientService;
import com.project.his.service.entity.IScheduleService;
import com.project.his.service.entity.IUserService;
import com.project.his.utils.redis.IRedisService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AppointmentReminderBizServiceImplTest {

    @Mock
    private IAppointmentService appointmentService;
    @Mock
    private IPatientService patientService;
    @Mock
    private IDoctorService doctorService;
    @Mock
    private IUserService userService;
    @Mock
    private IScheduleService scheduleService;
    @Mock
    private INotificationBizService notificationBizService;
    @Mock
    private IRedisService redisService;
    @Mock
    private AppointmentDelayQueueService appointmentDelayQueueService;

    private AppointmentReminderBizServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AppointmentReminderBizServiceImpl(appointmentService, patientService, doctorService,
                userService, scheduleService, notificationBizService, redisService, appointmentDelayQueueService);
    }

    private Appointment appointment(long id, LocalDate date, AppointmentStatus status) {
        Appointment a = new Appointment();
        a.setAppointmentId(id);
        a.setPatientId(10L);
        a.setDoctorId(20L);
        a.setScheduleId(30L);
        a.setAppointmentDate(date);
        a.setTimeSlot("上午");
        a.setStatus(status.getCode());
        return a;
    }

    private void stubPatientAndDoctor() {
        Patient patient = new Patient();
        patient.setPatientId(10L);
        patient.setUserId(100L);
        when(patientService.getById(10L)).thenReturn(patient);
        User user = new User();
        user.setId(100L);
        when(userService.getById(100L)).thenReturn(user);
        Doctor doctor = new Doctor();
        doctor.setName("张医生");
        when(doctorService.getById(20L)).thenReturn(doctor);
    }

    @Test
    void sendReminder_success_marksDedupAndSends() {
        Appointment a = appointment(1L, LocalDate.now().plusDays(1), AppointmentStatus.PENDING);
        when(appointmentDelayQueueService.isCancelled(1L)).thenReturn(false);
        when(redisService.setNx(eq(Constants.RedisKey.APPOINTMENT_REMINDER_DEDUP + 1L), eq("1"), anyLong()))
                .thenReturn(true);
        stubPatientAndDoctor();

        boolean sent = service.sendReminderIfPending(a);

        assertTrue(sent);
        verify(notificationBizService).sendAppointmentNotification(eq(100L), eq("预约提醒"), anyString(), eq(1L));
        verify(redisService, never()).remove(anyString());
    }

    @Test
    void sendReminder_duplicate_skips() {
        Appointment a = appointment(1L, LocalDate.now().plusDays(1), AppointmentStatus.PENDING);
        when(appointmentDelayQueueService.isCancelled(1L)).thenReturn(false);
        when(redisService.setNx(anyString(), eq("1"), anyLong())).thenReturn(false);

        assertFalse(service.sendReminderIfPending(a));

        verifyNoInteractions(patientService, notificationBizService);
    }

    @Test
    void sendReminder_cancelledOrNotPending_skips() {
        Appointment cancelled = appointment(2L, LocalDate.now().plusDays(1), AppointmentStatus.PENDING);
        when(appointmentDelayQueueService.isCancelled(2L)).thenReturn(true);
        assertFalse(service.sendReminderIfPending(cancelled));
        verifyNoInteractions(redisService);

        Appointment visited = appointment(3L, LocalDate.now().plusDays(1), AppointmentStatus.VISITED);
        assertFalse(service.sendReminderIfPending(visited));
        verify(appointmentDelayQueueService, never()).isCancelled(3L);
    }

    @Test
    void sendReminder_notificationFailure_releasesDedupMarker() {
        Appointment a = appointment(1L, LocalDate.now().plusDays(1), AppointmentStatus.PENDING);
        when(appointmentDelayQueueService.isCancelled(1L)).thenReturn(false);
        when(redisService.setNx(anyString(), eq("1"), anyLong())).thenReturn(true);
        stubPatientAndDoctor();
        doThrow(new RuntimeException("mail error")).when(notificationBizService)
                .sendAppointmentNotification(anyLong(), anyString(), anyString(), anyLong());

        assertFalse(service.sendReminderIfPending(a));

        verify(redisService).remove(Constants.RedisKey.APPOINTMENT_REMINDER_DEDUP + 1L);
    }

    @Test
    void cancelOverdue_success_updatesScheduleAndNotifies() {
        Appointment a = appointment(1L, LocalDate.now().minusDays(1), AppointmentStatus.PENDING);
        when(appointmentService.update(any())).thenReturn(true);
        when(scheduleService.update(any())).thenReturn(true);
        stubPatientAndDoctor();

        assertTrue(service.cancelOverdueIfPending(a));

        verify(appointmentService).update(any());
        verify(scheduleService).update(any());
        verify(notificationBizService).sendAppointmentNotification(eq(100L), eq("预约已取消"), anyString(), eq(1L));
        verify(appointmentDelayQueueService).cancelTasks(1L);
    }

    @Test
    void cancelOverdue_casFails_skipsScheduleAndNotification() {
        Appointment a = appointment(1L, LocalDate.now().minusDays(1), AppointmentStatus.PENDING);
        when(appointmentService.update(any())).thenReturn(false);

        assertFalse(service.cancelOverdueIfPending(a));

        verifyNoInteractions(scheduleService, notificationBizService);
        verify(appointmentDelayQueueService, never()).cancelTasks(anyLong());
    }

    @Test
    void cancelOverdue_notOverdueOrNotPending_skips() {
        Appointment today = appointment(1L, LocalDate.now(), AppointmentStatus.PENDING);
        assertFalse(service.cancelOverdueIfPending(today));

        Appointment visited = appointment(2L, LocalDate.now().minusDays(1), AppointmentStatus.VISITED);
        assertFalse(service.cancelOverdueIfPending(visited));

        verifyNoInteractions(appointmentService);
    }

    @Test
    void cancelOverdue_notificationFailure_stillReturnsTrue() {
        Appointment a = appointment(1L, LocalDate.now().minusDays(1), AppointmentStatus.PENDING);
        when(appointmentService.update(any())).thenReturn(true);
        when(scheduleService.update(any())).thenReturn(true);
        stubPatientAndDoctor();
        doThrow(new RuntimeException("notify error")).when(notificationBizService)
                .sendAppointmentNotification(anyLong(), anyString(), anyString(), anyLong());

        assertTrue(service.cancelOverdueIfPending(a));

        verify(appointmentDelayQueueService).cancelTasks(1L);
    }
}
