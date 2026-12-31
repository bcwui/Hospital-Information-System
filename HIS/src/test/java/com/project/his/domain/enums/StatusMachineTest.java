package com.project.his.domain.enums;

import com.project.his.exception.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StatusMachineTest {

    @Test
    void appointmentStatus_legalTransitions() {
        assertTrue(AppointmentStatus.PENDING.canTransitionTo(AppointmentStatus.VISITED));
        assertTrue(AppointmentStatus.PENDING.canTransitionTo(AppointmentStatus.CANCELLED));
        assertTrue(AppointmentStatus.PENDING.canTransitionTo(AppointmentStatus.NO_SHOW));
        // 幂等：同状态允许
        assertTrue(AppointmentStatus.PENDING.canTransitionTo(AppointmentStatus.PENDING));
    }

    @Test
    void appointmentStatus_terminalStatesRejectTransitions() {
        assertFalse(AppointmentStatus.VISITED.canTransitionTo(AppointmentStatus.CANCELLED));
        assertFalse(AppointmentStatus.CANCELLED.canTransitionTo(AppointmentStatus.PENDING));
        assertFalse(AppointmentStatus.NO_SHOW.canTransitionTo(AppointmentStatus.VISITED));
        assertThrows(BusinessException.class,
                () -> AppointmentStatus.VISITED.assertTransitionTo(AppointmentStatus.CANCELLED));
    }

    @Test
    void appointmentStatus_fromCodeAndDesc() {
        assertEquals(AppointmentStatus.PENDING, AppointmentStatus.fromCode(0));
        assertEquals(AppointmentStatus.VISITED, AppointmentStatus.fromCode(1));
        assertEquals("待就诊", AppointmentStatus.descOf(0));
        assertEquals("未知", AppointmentStatus.descOf(99));
        assertNull(AppointmentStatus.fromCode(null));
    }

    @Test
    void billStatus_transitions() {
        assertTrue(BillStatus.UNPAID.canTransitionTo(BillStatus.PARTIAL));
        assertTrue(BillStatus.UNPAID.canTransitionTo(BillStatus.PAID));
        assertTrue(BillStatus.PARTIAL.canTransitionTo(BillStatus.PAID));
        assertTrue(BillStatus.PAID.canTransitionTo(BillStatus.REFUNDED));
        assertFalse(BillStatus.PAID.canTransitionTo(BillStatus.UNPAID));
        assertFalse(BillStatus.REFUNDED.canTransitionTo(BillStatus.PAID));
        assertThrows(BusinessException.class,
                () -> BillStatus.REFUNDED.assertTransitionTo(BillStatus.PAID));
        assertEquals("已退款", BillStatus.descOf(3));
    }

    @Test
    void prescriptionStatus_transitions() {
        assertTrue(PrescriptionStatus.DRAFT.canTransitionTo(PrescriptionStatus.SUBMITTED));
        assertTrue(PrescriptionStatus.SUBMITTED.canTransitionTo(PrescriptionStatus.DISPENSED));
        assertFalse(PrescriptionStatus.DRAFT.canTransitionTo(PrescriptionStatus.DISPENSED));
        assertFalse(PrescriptionStatus.DISPENSED.canTransitionTo(PrescriptionStatus.SUBMITTED));
        assertThrows(BusinessException.class,
                () -> PrescriptionStatus.DRAFT.assertTransitionTo(PrescriptionStatus.DISPENSED));
        assertEquals("已发药", PrescriptionStatus.descOf(2));
        assertNull(PrescriptionStatus.fromCode(99));
    }
}
