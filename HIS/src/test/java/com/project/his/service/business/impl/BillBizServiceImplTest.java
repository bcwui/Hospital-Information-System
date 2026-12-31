package com.project.his.service.business.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.project.his.domain.dto.BillDTO;
import com.project.his.domain.po.Bill;
import com.project.his.exception.BusinessException;
import com.project.his.service.entity.IAppointmentService;
import com.project.his.service.entity.IBillItemService;
import com.project.his.service.entity.IBillService;
import com.project.his.service.entity.IDoctorService;
import com.project.his.service.entity.IDrugService;
import com.project.his.service.entity.IPatientService;
import com.project.his.service.entity.IPrescriptionDetailService;
import com.project.his.service.entity.IPrescriptionService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BillBizServiceImplTest {

    @Mock IBillService billService;
    @Mock IBillItemService billItemService;
    @Mock IPatientService patientService;
    @Mock IPrescriptionService prescriptionService;
    @Mock IPrescriptionDetailService prescriptionDetailService;
    @Mock IDrugService drugService;
    @Mock IAppointmentService appointmentService;
    @Mock IDoctorService doctorService;

    @InjectMocks
    BillBizServiceImpl billBizService;

    @BeforeAll
    static void initTableInfoCache() {
        // LambdaUpdateWrapper 需要实体元数据缓存，单元测试环境手动初始化
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Bill.class);
    }

    private Bill unpaidBill(Long id) {
        Bill bill = new Bill();
        bill.setBillId(id);
        bill.setStatus(0);
        bill.setTotalAmount(new BigDecimal("20.00"));
        return bill;
    }

    @Test
    @SuppressWarnings("unchecked")
    void payBill_alreadyPaid_throwsAndNeverUpdates() {
        Bill bill = unpaidBill(1L);
        bill.setStatus(2);
        when(billService.getById(1L)).thenReturn(bill);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> billBizService.payBill(1L, BillDTO.builder().paymentMethod("微信").build()));
        assertEquals("账单已支付", ex.getMessage());
        verify(billService, never()).update(any(Wrapper.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void payBill_casFailsOnConcurrentPayment_throws() {
        when(billService.getById(2L)).thenReturn(unpaidBill(2L));
        // 模拟并发场景：另一请求已先一步把状态改为已支付，条件更新影响 0 行
        when(billService.update(any(Wrapper.class))).thenReturn(false);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> billBizService.payBill(2L, BillDTO.builder().paymentMethod("微信").build()));
        assertEquals("账单已支付，请勿重复操作", ex.getMessage());
    }

    @Test
    @SuppressWarnings("unchecked")
    void payBill_success() {
        when(billService.getById(3L)).thenReturn(unpaidBill(3L));
        when(billService.update(any(Wrapper.class))).thenReturn(true);

        billBizService.payBill(3L, BillDTO.builder().paymentMethod("微信").build());

        verify(billService).update(any(Wrapper.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void markAsPaid_alreadyPaid_throws() {
        Bill bill = unpaidBill(4L);
        bill.setStatus(2);
        when(billService.getById(4L)).thenReturn(bill);

        assertThrows(BusinessException.class, () -> billBizService.markAsPaid(4L, "现金"));
        verify(billService, never()).update(any(Wrapper.class));
    }
}
