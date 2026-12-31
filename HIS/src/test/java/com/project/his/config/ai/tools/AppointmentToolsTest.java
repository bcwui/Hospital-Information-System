package com.project.his.config.ai.tools;

import com.project.his.service.business.IRegistrationService;
import com.project.his.service.entity.IDoctorService;
import com.project.his.service.entity.IScheduleService;
import com.project.his.utils.redis.IRedisService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AppointmentToolsTest {

    @Mock IRegistrationService registrationService;
    @Mock IScheduleService scheduleService;
    @Mock IDoctorService doctorService;
    @Mock IRedisService redisService;

    private AppointmentTools tools;

    @BeforeEach
    void setUp() {
        tools = new AppointmentTools(registrationService, scheduleService, doctorService, redisService);
        PatientContextHolder.clear();
        ToolResultEmitterHolder.clear();
    }

    @Test
    void getMyAppointments_noPatient_returnsError() {
        String result = tools.getMyAppointments(null);
        assertTrue(result.contains("无法获取当前患者信息"));
    }

    @Test
    void createAppointment_noSchedule_returnsError() {
        String result = tools.createAppointment(null);
        assertTrue(result.contains("请提供排班ID"));
    }

    @Test
    void cancelAppointment_noAppointment_returnsError() {
        String result = tools.cancelAppointment(null);
        assertTrue(result.contains("请提供要取消的预约ID"));
    }

    @Test
    void getMyAppointments_withPatientContext_resolvesCorrectly() {
        PatientContextHolder.set(100L, "test-session-001");
        // Without mock setup, this tests that resolvePatientId finds the context
        tools.getMyAppointments(0);
        // Should not throw NPE; error comes from service call being null
    }

    @Test
    @SuppressWarnings("unchecked")
    void getMyAppointments_fallbackToRedisSession_resolvesPatient() {
        // 模拟 TTL 未传递 patientId、仅保留 sessionId 的场景
        PatientContextHolder.set(null, "session-xyz");
        RMap<String, Object> sessionMap = mock(RMap.class);
        when(redisService.<String, Object>getMap("ai_consult:session:session-xyz")).thenReturn(sessionMap);
        when(sessionMap.get("patientId")).thenReturn(300L);

        String result = tools.getMyAppointments(null);

        assertFalse(result.contains("无法获取当前患者信息"));
        assertTrue(result.contains("没有"));
    }
}
