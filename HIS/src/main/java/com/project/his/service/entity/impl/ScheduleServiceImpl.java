package com.project.his.service.entity.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.project.his.exception.BusinessException;
import com.project.his.domain.po.Schedule;
import com.project.his.mapper.ScheduleMapper;
import com.project.his.service.entity.IScheduleService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * <p>
 * 医生排班表 服务实现类
 * </p>
 *
 */
@Service
public class ScheduleServiceImpl extends ServiceImpl<ScheduleMapper, Schedule> implements IScheduleService {

    @Override
    public List<Schedule> getSchedulesByDoctorAndDateRange(Long doctorId, LocalDate startDate, LocalDate endDate) {
        if (doctorId == null || startDate == null || endDate == null) {
            return null;
        }
        
        LambdaQueryWrapper<Schedule> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(Schedule::getDoctorId, doctorId)
                .ge(Schedule::getScheduleDate, startDate)
                .le(Schedule::getScheduleDate, endDate)
                .eq(Schedule::getStatus, 1)  // 只查询有效排班
                .orderByAsc(Schedule::getScheduleDate)
                .orderByAsc(Schedule::getTimeSlot);
        
        return list(queryWrapper);
    }

    @Override
    public List<Schedule> getSchedulesByClinicAndDateRange(Long clinicId, LocalDate startDate, LocalDate endDate) {
        if (clinicId == null || startDate == null || endDate == null) {
            return null;
        }
        
        LambdaQueryWrapper<Schedule> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(Schedule::getClinicId, clinicId)
                .ge(Schedule::getScheduleDate, startDate)
                .le(Schedule::getScheduleDate, endDate)
                .eq(Schedule::getStatus, 1)  // 只查询有效排班
                .orderByAsc(Schedule::getScheduleDate)
                .orderByAsc(Schedule::getTimeSlot)
                .orderByAsc(Schedule::getDoctorId);
        
        return list(queryWrapper);
    }

    @Override
    public List<Schedule> getAvailableSchedules(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            return null;
        }
        
        // 先获取所有的排班信息
        LambdaQueryWrapper<Schedule> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.ge(Schedule::getScheduleDate, startDate)
                .le(Schedule::getScheduleDate, endDate)
                .eq(Schedule::getStatus, 1)  // 只查询有效排班
                .orderByAsc(Schedule::getScheduleDate)
                .orderByAsc(Schedule::getTimeSlot)
                .orderByAsc(Schedule::getClinicId)
                .orderByAsc(Schedule::getDoctorId);
        
        List<Schedule> schedules = list(queryWrapper);
        
        // 过滤出有可用名额的排班
        return schedules.stream()
                .filter(schedule -> schedule.getCurrentPatients() < schedule.getMaxPatients())
                .toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean incrementCurrentPatients(Long scheduleId) {
        if (scheduleId == null) {
            throw new BusinessException("排班ID不能为空");
        }

        // 原子条件更新：仅当已预约人数小于最大名额时才 +1，避免并发超卖
        LambdaUpdateWrapper<Schedule> updateWrapper = new LambdaUpdateWrapper<>();
        updateWrapper.eq(Schedule::getScheduleId, scheduleId)
                .eq(Schedule::getStatus, 1)
                .apply("current_patients < max_patients")
                .setSql("current_patients = current_patients + 1");

        if (update(updateWrapper)) {
            return true;
        }

        // 更新失败时区分原因，给出明确提示
        Schedule schedule = getById(scheduleId);
        if (schedule == null) {
            throw new BusinessException("排班不存在");
        }
        if (schedule.getStatus() != 1) {
            throw new BusinessException("该时段已停诊");
        }
        throw new BusinessException("该排班已无可预约名额");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean decrementCurrentPatients(Long scheduleId) {
        if (scheduleId == null) {
            throw new BusinessException("排班ID不能为空");
        }

        // 原子条件更新：仅当已预约人数大于 0 时才 -1，避免并发取消导致人数为负
        LambdaUpdateWrapper<Schedule> updateWrapper = new LambdaUpdateWrapper<>();
        updateWrapper.eq(Schedule::getScheduleId, scheduleId)
                .apply("current_patients > 0")
                .setSql("current_patients = current_patients - 1");

        if (update(updateWrapper)) {
            return true;
        }

        Schedule schedule = getById(scheduleId);
        if (schedule == null) {
            throw new BusinessException("排班不存在");
        }
        throw new BusinessException("该排班当前预约人数已为0");
    }
}
