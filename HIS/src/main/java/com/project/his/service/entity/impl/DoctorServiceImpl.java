package com.project.his.service.entity.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.project.his.domain.po.Doctor;
import com.project.his.mapper.DoctorMapper;
import com.project.his.service.entity.DictionaryCacheService;
import com.project.his.service.entity.IDoctorService;
import com.project.his.utils.IdUtils;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.Serializable;
import java.util.List;

/**
 * <p>
 * 医生信息表 服务实现类
 * </p>
 *
 */
@Service
@RequiredArgsConstructor
public class DoctorServiceImpl extends ServiceImpl<DoctorMapper, Doctor> implements IDoctorService {

    private final DictionaryCacheService dictionaryCache;

    @Override
    public Doctor getById(Serializable id) {
        Long doctorId = IdUtils.asLong(id);
        if (doctorId == null) {
            return super.getById(id);
        }
        return dictionaryCache.getDoctorById(doctorId, () -> super.getById(id));
    }

    @Override
    public List<Doctor> getDoctorsByClinicId(Long clinicId) {
        if (clinicId == null) {
            return null;
        }
        
        LambdaQueryWrapper<Doctor> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(Doctor::getClinicId, clinicId);
        queryWrapper.orderByAsc(Doctor::getName);
        return list(queryWrapper);
    }

    @Override
    public List<Doctor> getDoctorsByName(String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        
        LambdaQueryWrapper<Doctor> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.like(Doctor::getName, name);
        queryWrapper.orderByAsc(Doctor::getClinicId)
                .orderByAsc(Doctor::getName);
        return list(queryWrapper);
    }

    @Override
    public Doctor getDoctorByUserId(Long userId) {
        if (userId == null) {
            return null;
        }
        
        LambdaQueryWrapper<Doctor> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(Doctor::getUserId, userId);
        return getOne(queryWrapper);
    }
}
