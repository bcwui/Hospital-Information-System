package com.project.his.service.entity.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.project.his.domain.po.Department;
import com.project.his.mapper.DepartmentMapper;
import com.project.his.service.entity.DictionaryCacheService;
import com.project.his.service.entity.IDepartmentService;
import com.project.his.utils.IdUtils;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.Serializable;
import java.util.List;

/**
 * <p>
 * 医院科室表 服务实现类
 * </p>
 *
 */
@Service
@RequiredArgsConstructor
public class DepartmentServiceImpl extends ServiceImpl<DepartmentMapper, Department> implements IDepartmentService {

    private final DictionaryCacheService dictionaryCache;

    @Override
    public List<Department> getDepartmentList(boolean onlyActive) {
        return dictionaryCache.getDepartments(onlyActive, () -> {
            LambdaQueryWrapper<Department> queryWrapper = new LambdaQueryWrapper<>();

            // 如果只查询有效科室，则添加条件
            if (onlyActive) {
                queryWrapper.eq(Department::getIsActive, 1);
            }

            // 按科室ID和科室名称排序
            queryWrapper.orderByAsc(Department::getDeptId)
                    .orderByAsc(Department::getDeptName);

            return list(queryWrapper);
        });
    }

    @Override
    public Department getById(Serializable id) {
        Long deptId = IdUtils.asLong(id);
        if (deptId == null) {
            return super.getById(id);
        }
        return dictionaryCache.getDepartmentById(deptId, () -> super.getById(id));
    }

    @Override
    public String getDepartmentName(Long deptId) {
        if (deptId == null) {
            return null;
        }
        
        Department department = getById(deptId);
        return department != null ? department.getDeptName() : null;
    }
}
