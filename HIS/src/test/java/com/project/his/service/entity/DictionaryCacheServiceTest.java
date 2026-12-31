package com.project.his.service.entity;

import com.project.his.domain.po.Department;
import com.project.his.domain.po.Drug;
import com.project.his.utils.redis.IRedisService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DictionaryCacheServiceTest {

    @Mock
    private IRedisService redisService;

    @InjectMocks
    private DictionaryCacheService cacheService;

    @Test
    void getDepartments_cacheHit_returnsParsedListWithoutLoading() {
        String key = "his:cache:departments:active";
        when(redisService.getValue(key))
                .thenReturn("[{\"deptId\":1,\"deptName\":\"内科\",\"isActive\":1}]");
        AtomicInteger loadCount = new AtomicInteger();

        List<Department> result = cacheService.getDepartments(true, () -> {
            loadCount.incrementAndGet();
            return List.of();
        });

        assertEquals(1, result.size());
        assertEquals("内科", result.get(0).getDeptName());
        assertEquals(0, loadCount.get(), "缓存命中不应回源数据库");
    }

    @Test
    void getDepartments_cacheMiss_loadsAndWritesCache() {
        String key = "his:cache:departments:active";
        when(redisService.getValue(key)).thenReturn(null);

        Department dept = new Department();
        dept.setDeptId(2L);
        dept.setDeptName("外科");
        dept.setIsActive(1);

        List<Department> result = cacheService.getDepartments(true, () -> List.of(dept));

        assertEquals(1, result.size());
        verify(redisService).setValue(eq(key), anyString(), eq(30 * 60_000L));
    }

    @Test
    void getDrugById_nullValueCachesNullMarkerToPreventPenetration() {
        String key = "his:cache:drugs:id:999";
        when(redisService.getValue(key)).thenReturn(null);

        Drug result = cacheService.getDrugById(999L, () -> null);

        assertNull(result);
        verify(redisService).setValue(key, "__NULL__", 60_000L);

        // 第二次命中空值缓存，不再回源
        reset(redisService);
        when(redisService.getValue(key)).thenReturn("__NULL__");
        Supplier<Drug> loader = mock(Supplier.class);
        assertNull(cacheService.getDrugById(999L, loader));
        verifyNoInteractions(loader);
    }

    @Test
    void redisFailure_degradesToDatabaseLoader() {
        String key = "his:cache:departments:id:1";
        when(redisService.getValue(key)).thenThrow(new RuntimeException("redis down"));

        Department dept = new Department();
        dept.setDeptId(1L);
        dept.setDeptName("内科");

        Department result = cacheService.getDepartmentById(1L, () -> dept);

        assertNotNull(result);
        assertEquals("内科", result.getDeptName());
        // 写入缓存失败也不影响返回
        verify(redisService).setValue(eq(key), anyString(), anyLong());
    }

    @Test
    void evictMethods_callRedisDelete() {
        cacheService.evictDepartment(5L);
        verify(redisService).remove("his:cache:departments:active");
        verify(redisService).remove("his:cache:departments:all");
        verify(redisService).remove("his:cache:departments:id:5");

        cacheService.evictAllClinics();
        verify(redisService).deleteByPattern("his:cache:clinics:*");

        cacheService.evictDoctors();
        verify(redisService).deleteByPattern("his:cache:doctors:*");

        cacheService.evictDrugs();
        verify(redisService).deleteByPattern("his:cache:drugs:*");

        cacheService.evictDrug(7L);
        verify(redisService).remove("his:cache:drugs:id:7");
    }
}
