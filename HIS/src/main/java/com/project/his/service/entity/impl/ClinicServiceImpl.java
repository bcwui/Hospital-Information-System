package com.project.his.service.entity.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.project.his.domain.po.Clinic;
import com.project.his.mapper.ClinicMapper;
import com.project.his.service.entity.DictionaryCacheService;
import com.project.his.service.entity.IClinicService;
import com.project.his.utils.IdUtils;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.Serializable;
import java.util.List;

/**
 * <p>
 * 门诊表 服务实现类
 * </p>
 *
 */
@Service
@RequiredArgsConstructor
public class ClinicServiceImpl extends ServiceImpl<ClinicMapper, Clinic> implements IClinicService {

    private final DictionaryCacheService dictionaryCache;

    @Override
    public List<Clinic> getClinicsByDeptId(Long deptId, boolean onlyActive) {
        if (deptId == null) {
            return null;
        }

        return dictionaryCache.getClinicsByDept(deptId, onlyActive, () -> {
            LambdaQueryWrapper<Clinic> queryWrapper = new LambdaQueryWrapper<>();
            queryWrapper.eq(Clinic::getDeptId, deptId);

            // 如果只查询有效门诊，则添加条件
            if (onlyActive) {
                queryWrapper.eq(Clinic::getIsActive, 1);
            }

            // 排序
            queryWrapper.orderByAsc(Clinic::getClinicName);

            return list(queryWrapper);
        });
    }

    @Override
    public Clinic getById(Serializable id) {
        Long clinicId = IdUtils.asLong(id);
        if (clinicId == null) {
            return super.getById(id);
        }
        return dictionaryCache.getClinicById(clinicId, () -> super.getById(id));
    }

    @Override
    public List<Clinic> getClinicsByName(String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        
        LambdaQueryWrapper<Clinic> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.like(Clinic::getClinicName, name);
        
        // 默认只查询有效门诊
        queryWrapper.eq(Clinic::getIsActive, 1);
        
        // 排序
        queryWrapper.orderByAsc(Clinic::getDeptId)
                .orderByAsc(Clinic::getClinicName);
        
        return list(queryWrapper);
    }

    @Override
    public String getClinicName(Long clinicId) {
        if (clinicId == null) {
            return null;
        }
        
        Clinic clinic = getById(clinicId);
        return clinic != null ? clinic.getClinicName() : null;
    }
}
