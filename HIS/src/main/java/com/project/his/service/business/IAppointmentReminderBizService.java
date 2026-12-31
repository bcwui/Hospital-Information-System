package com.project.his.service.business;

import com.project.his.domain.po.Appointment;

/**
 * 预约提醒与超时取消业务处理（供延迟队列消费者与定时对账任务共用）
 */
public interface IAppointmentReminderBizService {

    /**
     * 发送就诊前提醒（幂等去重、仅待就诊状态、已取消/已过期跳过）
     *
     * @return 是否实际发送
     */
    boolean sendReminderIfPending(Appointment appointment);

    /**
     * 超时未就诊自动取消（CAS 幂等更新、释放排班名额、通知患者）
     *
     * @return 是否实际取消
     */
    boolean cancelOverdueIfPending(Appointment appointment);
}
