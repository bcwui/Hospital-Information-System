package com.project.his.service.entity.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.project.his.domain.po.Drug;
import com.project.his.mapper.DrugMapper;
import com.project.his.service.entity.DictionaryCacheService;
import com.project.his.service.entity.IDrugService;
import com.project.his.utils.IdUtils;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.Serializable;
import java.util.List;

@Service
@RequiredArgsConstructor
public class DrugServiceImpl extends ServiceImpl<DrugMapper, Drug> implements IDrugService {

    private final DictionaryCacheService dictionaryCache;

    @Override
    public Drug getById(Serializable id) {
        Long drugId = IdUtils.asLong(id);
        if (drugId == null) {
            return super.getById(id);
        }
        return dictionaryCache.getDrugById(drugId, () -> super.getById(id));
    }

    @Override
    public List<Drug> searchByName(String name) {
        if (name == null || name.trim().isEmpty()) {
            return List.of();
        }
        LambdaQueryWrapper<Drug> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.like(Drug::getDrugName, name)
                .eq(Drug::getIsActive, 1)
                .orderByAsc(Drug::getDrugName);
        return list(queryWrapper);
    }

    @Override
    public List<Drug> getActiveDrugs() {
        LambdaQueryWrapper<Drug> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(Drug::getIsActive, 1)
                .orderByAsc(Drug::getDrugName);
        return list(queryWrapper);
    }

}
