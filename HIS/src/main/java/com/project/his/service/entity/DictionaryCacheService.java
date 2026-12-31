package com.project.his.service.entity;

import com.alibaba.fastjson2.JSON;
import com.project.his.common.Constants;
import com.project.his.domain.po.Clinic;
import com.project.his.domain.po.Department;
import com.project.his.domain.po.Doctor;
import com.project.his.domain.po.Drug;
import com.project.his.utils.redis.IRedisService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.function.Supplier;

/**
 * 字典数据缓存（Cache-Aside）：
 * 科室 / 门诊 / 医生 / 药品等读多写少的数据优先读 Redis，未命中回源数据库并回填；
 * 缓存异常时自动降级为直查数据库，不影响主流程。
 * <p>
 * 写路径（管理端 CRUD、药品出入库、开处方扣库存等）需显式调用对应 evict 方法保证一致性。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DictionaryCacheService {

    private final IRedisService redisService;

    /** 科室列表缓存 30 分钟 */
    private static final long TTL_DEPARTMENTS_MS = 30 * 60_000L;
    /** 门诊列表缓存 30 分钟 */
    private static final long TTL_CLINICS_MS = 30 * 60_000L;
    /** 医生缓存 15 分钟 */
    private static final long TTL_DOCTORS_MS = 15 * 60_000L;
    /** 药品缓存 5 分钟（库存变化较频繁） */
    private static final long TTL_DRUGS_MS = 5 * 60_000L;
    /** 空值缓存 1 分钟（防穿透） */
    private static final long TTL_NULL_MS = 60_000L;

    private static final String NULL_MARKER = "__NULL__";

    // ==================== 读取（Cache-Aside） ====================

    public List<Department> getDepartments(boolean onlyActive, Supplier<List<Department>> loader) {
        String key = Constants.RedisKey.CACHE_DEPARTMENTS + (onlyActive ? ":active" : ":all");
        return getList(key, Department.class, TTL_DEPARTMENTS_MS, loader);
    }

    public Department getDepartmentById(Long deptId, Supplier<Department> loader) {
        return getObject(Constants.RedisKey.CACHE_DEPARTMENTS + ":id:" + deptId, Department.class, TTL_DEPARTMENTS_MS, loader);
    }

    public List<Clinic> getClinicsByDept(Long deptId, boolean onlyActive, Supplier<List<Clinic>> loader) {
        String key = Constants.RedisKey.CACHE_CLINICS + deptId + (onlyActive ? ":active" : ":all");
        return getList(key, Clinic.class, TTL_CLINICS_MS, loader);
    }

    public Clinic getClinicById(Long clinicId, Supplier<Clinic> loader) {
        return getObject(Constants.RedisKey.CACHE_CLINICS + "id:" + clinicId, Clinic.class, TTL_CLINICS_MS, loader);
    }

    public Doctor getDoctorById(Long doctorId, Supplier<Doctor> loader) {
        return getObject(Constants.RedisKey.CACHE_DOCTORS + "id:" + doctorId, Doctor.class, TTL_DOCTORS_MS, loader);
    }

    public Drug getDrugById(Long drugId, Supplier<Drug> loader) {
        return getObject(Constants.RedisKey.CACHE_DRUGS + "id:" + drugId, Drug.class, TTL_DRUGS_MS, loader);
    }

    // ==================== 失效（写路径调用） ====================

    public void evictDepartments() {
        removeQuietly(Constants.RedisKey.CACHE_DEPARTMENTS + ":active");
        removeQuietly(Constants.RedisKey.CACHE_DEPARTMENTS + ":all");
    }

    public void evictDepartment(Long deptId) {
        evictDepartments();
        if (deptId != null) {
            removeQuietly(Constants.RedisKey.CACHE_DEPARTMENTS + ":id:" + deptId);
        }
    }

    public void evictAllClinics() {
        deleteByPatternQuietly(Constants.RedisKey.CACHE_CLINICS + "*");
    }

    public void evictDoctors() {
        deleteByPatternQuietly(Constants.RedisKey.CACHE_DOCTORS + "*");
    }

    public void evictDrugs() {
        deleteByPatternQuietly(Constants.RedisKey.CACHE_DRUGS + "*");
    }

    public void evictDrug(Long drugId) {
        if (drugId != null) {
            removeQuietly(Constants.RedisKey.CACHE_DRUGS + "id:" + drugId);
        }
    }

    // ==================== 内部实现 ====================

    private <T> T getObject(String key, Class<T> type, long ttlMillis, Supplier<T> loader) {
        String cached = readQuietly(key);
        if (cached != null) {
            if (NULL_MARKER.equals(cached)) {
                return null;
            }
            try {
                return JSON.parseObject(cached, type);
            } catch (Exception e) {
                log.warn("缓存反序列化失败，回源数据库, key={}: {}", key, e.getMessage());
            }
        }
        T value = loader.get();
        if (value == null) {
            writeQuietly(key, NULL_MARKER, TTL_NULL_MS);
        } else {
            writeQuietly(key, JSON.toJSONString(value), ttlMillis);
        }
        return value;
    }

    private <T> List<T> getList(String key, Class<T> elementType, long ttlMillis, Supplier<List<T>> loader) {
        String cached = readQuietly(key);
        if (cached != null) {
            if (NULL_MARKER.equals(cached)) {
                return null;
            }
            try {
                List<T> parsed = JSON.parseArray(cached, elementType);
                return parsed == null ? List.of() : parsed;
            } catch (Exception e) {
                log.warn("缓存反序列化失败，回源数据库, key={}: {}", key, e.getMessage());
            }
        }
        List<T> value = loader.get();
        if (value == null) {
            writeQuietly(key, NULL_MARKER, TTL_NULL_MS);
        } else {
            writeQuietly(key, JSON.toJSONString(value), ttlMillis);
        }
        return value;
    }

    private String readQuietly(String key) {
        try {
            Object value = redisService.getValue(key);
            return value == null ? null : String.valueOf(value);
        } catch (Exception e) {
            log.warn("读取缓存失败，降级直查数据库, key={}: {}", key, e.getMessage());
            return null;
        }
    }

    private void writeQuietly(String key, String value, long ttlMillis) {
        try {
            redisService.setValue(key, value, ttlMillis);
        } catch (Exception e) {
            log.warn("写入缓存失败, key={}: {}", key, e.getMessage());
        }
    }

    private void removeQuietly(String key) {
        try {
            redisService.remove(key);
        } catch (Exception e) {
            log.warn("删除缓存失败, key={}: {}", key, e.getMessage());
        }
    }

    private void deleteByPatternQuietly(String pattern) {
        try {
            redisService.deleteByPattern(pattern);
        } catch (Exception e) {
            log.warn("按前缀删除缓存失败, pattern={}: {}", pattern, e.getMessage());
        }
    }
}
