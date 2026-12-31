package com.project.his.mapper;

import com.project.his.domain.vo.DashboardDeptVO;
import com.project.his.domain.vo.DashboardDoctorWorkloadVO;
import com.project.his.domain.vo.DashboardTrendVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 管理端统计查询 Mapper（SQL 聚合，避免全表加载与 N+1 查询）
 */
@Mapper
public interface StatisticsMapper {

    /**
     * 统计某日待就诊预约数
     */
    long countPendingAppointmentsByDate(@Param("date") LocalDate date);

    /**
     * 统计时间范围内已支付账单金额合计（pay_time 范围查询可走索引）
     */
    BigDecimal sumPaidAmountBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    /**
     * 统计时间范围内新增患者数
     */
    long countPatientsCreatedBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    /**
     * 统计时间范围内 AI 问诊会话数
     */
    long countAiSessionsBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    /**
     * AI 问诊会话总数
     */
    long countAiSessions();

    /**
     * 平均每次会话消息条数（基于 conversation JSON 数组长度）
     */
    double avgAiMessages();

    /**
     * 按天统计预约量
     */
    List<DashboardTrendVO> countAppointmentsTrend(@Param("startDate") LocalDate startDate,
                                                 @Param("endDate") LocalDate endDate);

    /**
     * 按天统计已支付收入
     */
    List<DashboardTrendVO> sumRevenueTrend(@Param("start") LocalDateTime start,
                                           @Param("end") LocalDateTime end);

    /**
     * 按科室统计预约量（Top 分布）
     */
    List<DashboardDeptVO> countAppointmentsByDept(@Param("startDate") LocalDate startDate);

    /**
     * 按医生统计工作量（Top N）
     */
    List<DashboardDoctorWorkloadVO> countDoctorWorkload(@Param("startDate") LocalDate startDate,
                                                        @Param("limit") int limit);
}
