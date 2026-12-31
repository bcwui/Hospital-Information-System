package com.project.his.service.business.impl;

import com.project.his.domain.vo.DashboardAIVO;
import com.project.his.domain.vo.DashboardDeptVO;
import com.project.his.domain.vo.DashboardDoctorWorkloadVO;
import com.project.his.domain.vo.DashboardTodayVO;
import com.project.his.domain.vo.DashboardTrendVO;
import com.project.his.mapper.StatisticsMapper;
import com.project.his.service.business.IDashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 管理端统计服务：所有统计均通过 SQL 聚合查询完成，
 * 避免循环 getById 造成的 N+1 查询，并使用时间范围条件替代 DATE() 函数以便命中索引。
 */
@Service
@RequiredArgsConstructor
public class DashboardServiceImpl implements IDashboardService {

    private final StatisticsMapper statisticsMapper;

    @Override
    public DashboardTodayVO getTodayStats() {
        LocalDate today = LocalDate.now();
        LocalDateTime start = today.atStartOfDay();
        LocalDateTime end = today.plusDays(1).atStartOfDay();

        BigDecimal revenue = statisticsMapper.sumPaidAmountBetween(start, end);

        return DashboardTodayVO.builder()
                .appointmentCount(statisticsMapper.countPendingAppointmentsByDate(today))
                .revenue(revenue != null ? revenue : BigDecimal.ZERO)
                .newPatients(statisticsMapper.countPatientsCreatedBetween(start, end))
                .aiConsultCount(statisticsMapper.countAiSessionsBetween(start, end))
                .build();
    }

    @Override
    public List<DashboardTrendVO> getAppointmentTrend(int days) {
        int safeDays = Math.max(days, 1);
        LocalDate today = LocalDate.now();
        LocalDate startDate = today.minusDays(safeDays - 1L);

        Map<String, Long> countByDate = statisticsMapper.countAppointmentsTrend(startDate, today).stream()
                .collect(Collectors.toMap(DashboardTrendVO::getDate, DashboardTrendVO::getCount, Long::sum));

        List<DashboardTrendVO> result = new ArrayList<>(safeDays);
        for (int i = safeDays - 1; i >= 0; i--) {
            String date = today.minusDays(i).toString();
            result.add(DashboardTrendVO.builder()
                    .date(date)
                    .count(countByDate.getOrDefault(date, 0L))
                    .build());
        }
        return result;
    }

    @Override
    public List<DashboardTrendVO> getRevenueTrend(int days) {
        int safeDays = Math.max(days, 1);
        LocalDate today = LocalDate.now();
        LocalDateTime start = today.minusDays(safeDays - 1L).atStartOfDay();
        LocalDateTime end = today.plusDays(1).atStartOfDay();

        Map<String, BigDecimal> amountByDate = statisticsMapper.sumRevenueTrend(start, end).stream()
                .collect(Collectors.toMap(
                        DashboardTrendVO::getDate,
                        vo -> vo.getAmount() == null ? BigDecimal.ZERO : vo.getAmount(),
                        BigDecimal::add));

        List<DashboardTrendVO> result = new ArrayList<>(safeDays);
        for (int i = safeDays - 1; i >= 0; i--) {
            String date = today.minusDays(i).toString();
            result.add(DashboardTrendVO.builder()
                    .date(date)
                    .count(0)
                    .amount(amountByDate.getOrDefault(date, BigDecimal.ZERO))
                    .build());
        }
        return result;
    }

    @Override
    public List<DashboardDeptVO> getDeptDistribution(int days) {
        LocalDate startDate = LocalDate.now().minusDays(Math.max(days, 1));
        return statisticsMapper.countAppointmentsByDept(startDate);
    }

    @Override
    public List<DashboardDoctorWorkloadVO> getDoctorWorkload(int days, int limit) {
        LocalDate startDate = LocalDate.now().minusDays(Math.max(days, 1));
        return statisticsMapper.countDoctorWorkload(startDate, Math.max(limit, 1));
    }

    @Override
    public DashboardAIVO getAIStats() {
        LocalDate today = LocalDate.now();
        LocalDateTime start = today.atStartOfDay();
        LocalDateTime end = today.plusDays(1).atStartOfDay();

        double avgMessages = statisticsMapper.avgAiMessages();

        return DashboardAIVO.builder()
                .totalSessions(statisticsMapper.countAiSessions())
                .todaySessions(statisticsMapper.countAiSessionsBetween(start, end))
                .avgMessagesPerSession(Math.round(avgMessages * 10.0) / 10.0)
                .build();
    }
}
