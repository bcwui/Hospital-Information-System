package com.project.his.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import com.project.his.annotation.RateLimit;
import com.project.his.common.Result;
import com.project.his.domain.dto.AiConsultRequest;
import com.project.his.domain.dto.ConsultSession;
import com.project.his.domain.po.*;
import com.project.his.domain.query.ScheduleQuery;
import com.project.his.domain.vo.AppointmentVO;
import com.project.his.domain.vo.DoctorVO;
import com.project.his.domain.vo.ScheduleDetailVO;
import com.project.his.domain.vo.ScheduleListVO;
import com.project.his.exception.BusinessException;
import com.project.his.service.business.IRegistrationService;
import cn.dev33.satoken.stp.StpUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * <p>
 * 预约挂号表 前端控制器
 * </p>
 *
 */
@Slf4j
@RestController
@RequestMapping("/appointment")
@RequiredArgsConstructor
public class RegistrationController {
    
    private final IRegistrationService registrationService;
    
    /**
     * 获取科室列表
     * 
     * @param onlyActive 是否只返回有效科室 (可选，默认true)
     * @return 科室列表
     */
    @SaCheckRole(value = {"admin","patient"},mode = SaMode.OR)
    @GetMapping("/departments")
    public Result<List<Department>> getDepartmentList(
            @RequestParam(required = false, defaultValue = "true") boolean onlyActive) {
        log.info("接收到获取科室列表请求, onlyActive: {}", onlyActive);
        try {
            List<Department> departments = registrationService.getDepartmentList(onlyActive);
            return Result.success("获取科室列表成功", departments);
        } catch (BusinessException e) {
            // 业务异常直接抛出（由全局异常处理器处理）
            log.error("获取科室列表业务异常: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("获取科室列表异常", e);
            return Result.error("服务异常，请稍后重试");
        }
    }
    
    /**
     * 获取门诊列表
     * 
     * @param deptId 科室ID (可选)
     * @param onlyActive 是否只返回有效门诊 (可选，默认true)
     * @return 门诊列表
     */
    @SaCheckRole(value = {"admin","patient"},mode = SaMode.OR)
    @GetMapping("/clinics")
    public Result<List<Clinic>> getClinicList(
            @RequestParam(required = false) Long deptId,
            @RequestParam(required = false, defaultValue = "true") boolean onlyActive) {
        log.info("接收到获取门诊列表请求, deptId: {}, onlyActive: {}", deptId, onlyActive);
        try {
            List<Clinic> clinics = registrationService.getClinicList(deptId, onlyActive);
            return Result.success("获取门诊列表成功", clinics);
        } catch (BusinessException e) {
            // 业务异常直接抛出（由全局异常处理器处理）
            log.error("获取门诊列表业务异常: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("获取门诊列表异常", e);
            return Result.error("服务异常，请稍后重试");
        }
    }
    
    /**
     * 通过名称搜索门诊列表
     * 
     * @param name 门诊名称 (模糊匹配)
     * @param onlyActive 是否只返回有效门诊 (可选，默认true)
     * @return 门诊列表
     */
    @SaCheckRole(value = {"admin","patient"},mode = SaMode.OR)
    @GetMapping("/clinics/search")
    public Result<List<Clinic>> searchClinicByName(
            @RequestParam String name,
            @RequestParam(required = false, defaultValue = "true") boolean onlyActive) {
        log.info("接收到通过名称搜索门诊列表请求, name: {}, onlyActive: {}", name, onlyActive);
        try {
            List<Clinic> clinics = registrationService.getClinicsByName(name, onlyActive);
            return Result.success("搜索门诊列表成功", clinics);
        } catch (IllegalArgumentException e) {
            log.error("搜索门诊列表参数错误: {}", e.getMessage());
            return Result.error(e.getMessage());
        } catch (BusinessException e) {
            // 业务异常直接抛出（由全局异常处理器处理）
            log.error("搜索门诊列表业务异常: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("搜索门诊列表异常", e);
            return Result.error("服务异常，请稍后重试");
        }
    }
    
    /**
     * 从 Sa-Token 登录态解析当前患者ID。
     * 患者身份只能从登录态获取，不接受前端传入，消除越权风险。
     */
    private Long resolvePatientIdFromLogin() {
        if (!StpUtil.isLogin()) {
            return null;
        }
        Long userId = StpUtil.getLoginIdAsLong();
        Patient patient = registrationService.getPatientByUserId(userId);
        return patient != null ? patient.getPatientId() : null;
    }

    /**
     * 发起AI问诊并流式返回内容
     *
     * 使用简化的 SSE 协议，直接输出模型的分段内容。
     *
     * @param request 问诊请求
     * @return SSE 流
     */
    @RateLimit(key = "ai:consult", limit = 10, windowSeconds = 60, dimension = RateLimit.Dimension.USER,
            message = "问诊请求过于频繁，请稍后再试")
    @SaCheckRole("patient")
    @PostMapping(value = "/ai-consult/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<Flux<String>> streamAiConsult(@Valid @RequestBody AiConsultRequest request) {
        Long patientId = resolvePatientIdFromLogin();
        log.info("接收到AI问诊流式请求, patientId: {}, sessionId: {}", patientId, request.getSessionId());
        try {
            Flux<String> stream = registrationService.streamAiConsult(patientId,
                    request.getSessionId(), request.getQuestion());
            HttpHeaders headers = new HttpHeaders();
            if (request.getSessionId() != null && !request.getSessionId().isEmpty()) {
                headers.add("X-Session-Id", request.getSessionId());
            }
            return ResponseEntity.ok()
                    .headers(headers)
                    .contentType(MediaType.TEXT_EVENT_STREAM)
                    .body(stream);
        } catch (IllegalArgumentException e) {
            log.error("AI问诊流式请求参数错误: {}", e.getMessage());
            throw e;
        } catch (BusinessException e) {
            // 业务异常直接抛出（由全局异常处理器处理）
            log.error("AI问诊流式请求业务异常: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("AI问诊流式请求异常", e);
            throw new RuntimeException("服务异常，请稍后重试");
        }
    }

    /**
     * 获取患者最近的AI问诊会话
     *
     * 从数据库获取患者最近的会话记录，用于恢复对话。
     * 患者ID从登录态自动获取，不接受前端传入。
     *
     * @return 会话详情，包含完整对话历史
     */
    @SaCheckRole("patient")
    @GetMapping("/ai-consult/latest")
    public Result<ConsultSession> getLatestAiConsultSession() {
        Long patientId = resolvePatientIdFromLogin();
        log.info("接收到获取患者最近AI问诊会话请求, patientId: {}", patientId);
        try {
            ConsultSession session = registrationService.getLatestAiConsultSession(patientId);
            return Result.success("获取会话记录成功", session);
        } catch (IllegalArgumentException e) {
            log.error("获取患者最近AI问诊会话参数错误: {}", e.getMessage());
            return Result.error(e.getMessage());
        } catch (BusinessException e) {
            log.error("获取患者最近AI问诊会话业务异常: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("获取患者最近AI问诊会话异常", e);
            return Result.error("服务异常，请稍后重试");
        }
    }

    /**
     * 获取患者的所有AI问诊会话列表
     *
     * 患者ID从登录态自动获取，不接受前端传入。
     *
     * @return 会话摘要列表
     */
    @SaCheckRole("patient")
    @GetMapping("/ai-consult/sessions")
    public Result<java.util.List<java.util.Map<String, Object>>> listAiConsultSessions() {
        Long patientId = resolvePatientIdFromLogin();
        log.info("接收到获取AI问诊会话列表请求, patientId: {}", patientId);
        try {
            java.util.List<java.util.Map<String, Object>> sessions = registrationService.listAiConsultSessions(patientId);
            return Result.success("获取会话列表成功", sessions);
        } catch (Exception e) {
            log.error("获取AI问诊会话列表异常", e);
            return Result.error("服务异常，请稍后重试");
        }
    }

    /**
     * 获取AI问诊历史会话
     * 
     * 获取历史会话详情，包括所有对话内容
     * 优先从Redis获取活跃会话，若Redis中不存在则从数据库获取已结束会话
     * 
     * @param sessionId 会话ID
     * @return 会话详情
     */
    @SaCheckRole("patient")
    @GetMapping("/ai-consult/history")
    public Result<ConsultSession> getAiConsultHistory(
            @RequestParam String sessionId) {
        Long currentPatientId = resolvePatientIdFromLogin();
        log.info("接收到获取AI问诊历史会话请求, sessionId: {}", sessionId);
        try {
            ConsultSession session = registrationService.getAiConsultHistory(sessionId);
            if (session == null) {
                return Result.error("未找到相关会话记录");
            }
            if (currentPatientId == null) {
                return Result.error("无法获取当前患者信息");
            }
            if (!Objects.equals(currentPatientId, session.getPatientId())) {
                log.warn("患者 {} 试图访问不属于自己的会话 {}", currentPatientId, sessionId);
                return Result.error("无权访问此会话");
            }
            return Result.success("获取会话记录成功", session);
        } catch (IllegalArgumentException e) {
            log.error("获取AI问诊历史会话参数错误: {}", e.getMessage());
            return Result.error(e.getMessage());
        } catch (BusinessException e) {
            // 业务异常直接抛出（由全局异常处理器处理）
            log.error("获取AI问诊历史会话业务异常: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("获取AI问诊历史会话异常", e);
            return Result.error("服务异常，请稍后重试");
        }
    }
    
    /**
     * 获取医生列表
     * 
     * @param deptId 科室ID (可选)
     * @param name 医生姓名 (可选，模糊匹配)
     * @param clinicId 门诊ID (可选)
     * @return 医生列表
     */
    @SaCheckRole(value = {"admin","patient"},mode = SaMode.OR)
    @GetMapping("/doctors")
    public Result<List<DoctorVO>> getDoctorList(
            @RequestParam(required = false) Long deptId,
            @RequestParam(required = false) String name,
            @RequestParam(required = false) Long clinicId) {
        log.info("接收到获取医生列表请求, deptId: {}, name: {}, clinicId: {}", deptId, name, clinicId);
        try {
            List<DoctorVO> doctorVOs = registrationService.getDoctorListVO(deptId, name, clinicId);
            return Result.success("获取医生列表成功", doctorVOs);
        } catch (BusinessException e) {
            // 业务异常直接抛出（由全局异常处理器处理）
            log.error("获取医生列表业务异常: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("获取医生列表异常", e);
            return Result.error("服务异常，请稍后重试");
        }
    }
    
    /**
     * 获取医生详情
     * 
     * @param doctorId 医生ID
     * @return 医生详情
     */
    @SaCheckRole(value = {"admin","patient"},mode = SaMode.OR)
    @GetMapping("/doctors/{doctorId}")
    public Result<DoctorVO> getDoctorDetail(@PathVariable Long doctorId) {
        log.info("接收到获取医生详情请求, doctorId: {}", doctorId);
        try {
            DoctorVO vo = registrationService.getDoctorDetailVO(doctorId);
            return Result.success("获取医生详情成功", vo);
        } catch (IllegalArgumentException e) {
            log.error("获取医生详情参数错误: {}", e.getMessage());
            return Result.error(e.getMessage());
        } catch (BusinessException e) {
            // 业务异常直接抛出（由全局异常处理器处理）
            log.error("获取医生详情业务异常: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("获取医生详情异常", e);
            return Result.error("服务异常，请稍后重试");
        }
    }
    
    /**
     * 获取可用排班列表 - 简化版本，用于列表展示
     * 
     * @param query 查询参数，包含以下可选条件：
     *              - deptId（科室ID，可选）
     *              - clinicId（门诊ID，可选）  
     *              - doctorId（医生ID，可选）
     *              - title（医生职称，可选，用于筛选特定职称的医生）
     *              - startDate（开始日期，可选，默认为当天）
     *              - endDate（结束日期，可选，默认为开始日期后7天）
     * @return 排班列表，包含医生基本信息和可预约状态
     */
    @SaCheckRole(value = {"admin","patient"},mode = SaMode.OR)
    @PostMapping("/schedules")
    public Result<List<ScheduleListVO>> getScheduleList(@RequestBody ScheduleQuery query) {
        log.info("接收到获取排班列表请求, 查询条件: {}", query);
        try {
            List<ScheduleListVO> scheduleVOs = registrationService.getScheduleListVO(query);
            return Result.success("获取排班列表成功", scheduleVOs);
        } catch (BusinessException e) {
            // 业务异常直接抛出（由全局异常处理器处理）
            log.error("获取排班列表业务异常: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("获取排班列表异常", e);
            return Result.error("服务异常，请稍后重试");
        }
    }
    
    /**
     * 获取排班详情 - 详细版本，用于预约页面
     * 
     * @param scheduleId 排班ID
     * @return 排班详情，包含医生、科室、门诊和预约相关的完整信息
     */
    @SaCheckRole(value = {"admin","patient"},mode = SaMode.OR)
    @GetMapping("/schedules/{scheduleId}")
    public Result<ScheduleDetailVO> getScheduleDetail(@PathVariable Long scheduleId) {
        log.info("接收到获取排班详情请求, scheduleId: {}", scheduleId);
        try {
            // 获取当前登录用户ID，如果有的话
            Long patientId = null;
            // 使用Sa-Token获取用户ID
            if (StpUtil.isLogin()) {
                Long userId = StpUtil.getLoginIdAsLong();
                // 根据用户ID查询患者信息
                Patient patient = registrationService.getPatientByUserId(userId);
                if (patient != null) {
                    patientId = patient.getPatientId();
                }
            }
            
            ScheduleDetailVO detailVO = registrationService.getScheduleDetail(scheduleId, patientId);
            return Result.success("获取排班详情成功", detailVO);
        } catch (IllegalArgumentException e) {
            log.error("获取排班详情参数错误: {}", e.getMessage());
            return Result.error(e.getMessage());
        } catch (BusinessException e) {
            // 业务异常直接抛出（由全局异常处理器处理）
            log.error("获取排班详情业务异常: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("获取排班详情异常", e);
            return Result.error("服务异常，请稍后重试");
        }
    }
    
    /**
     * 获取医生排班 - 简化版本，用于列表展示
     * 
     * @param query 查询参数，包含以下可选条件：
     *              - doctorId（医生ID，必填）
     *              - title（医生职称，可选，用于筛选特定职称的医生）
     *              - startDate（开始日期，可选，默认为当天）
     *              - endDate（结束日期，可选，默认为开始日期后7天）
     * @return 排班列表，包含医生基本信息和可预约状态
     */
    @SaCheckRole(value = {"admin","patient"},mode = SaMode.OR)
    @PostMapping("/doctor-schedules")
    public Result<List<ScheduleListVO>> getDoctorSchedules(@RequestBody ScheduleQuery query) {
        if (query == null || query.getDoctorId() == null) {
            return Result.error("医生ID不能为空");
        }
        
        log.info("接收到获取医生排班请求, 查询条件: {}", query);
        try {
            // 设置默认值：开始日期默认今天，结束日期默认为开始日期后7天
            if (query.getStartDate() == null) {
                query.setStartDate(LocalDate.now());
            }
            
            if (query.getEndDate() == null) {
                query.setEndDate(query.getStartDate().plusDays(6)); // 一周
            }
            
            List<ScheduleListVO> scheduleVOs = registrationService.getScheduleListVO(query);
            return Result.success("获取医生排班成功", scheduleVOs);
        } catch (IllegalArgumentException e) {
            log.error("获取医生排班参数错误: {}", e.getMessage());
            return Result.error(e.getMessage());
        } catch (BusinessException e) {
            // 业务异常直接抛出（由全局异常处理器处理）
            log.error("获取医生排班业务异常: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("获取医生排班异常", e);
            return Result.error("服务异常，请稍后重试");
        }
    }
    
    /**
     * 创建预约挂号
     * 
     * @param patientId 患者ID
     * @param scheduleId 排班ID
     * @param isRevisit 是否为复诊(0-初诊,1-复诊)
     * @return 预约记录
     */
    @RateLimit(key = "appointment:create", limit = 5, windowSeconds = 60, dimension = RateLimit.Dimension.USER,
            message = "预约请求过于频繁，请稍后再试")
    @SaCheckRole("patient")
    @PostMapping("/create")
    public Result<AppointmentVO> createAppointment(
            @RequestParam Long patientId,
            @RequestParam Long scheduleId,
            @RequestParam(required = false, defaultValue = "0") Integer isRevisit) {
        log.info("接收到创建预约挂号请求, patientId: {}, scheduleId: {}, isRevisit: {}", patientId, scheduleId, isRevisit);
        try {
            AppointmentVO vo = registrationService.createAppointmentVO(patientId, scheduleId, isRevisit);
            return Result.success("预约挂号成功", vo);
        } catch (IllegalArgumentException e) {
            log.error("创建预约挂号参数错误: {}", e.getMessage());
            return Result.error(e.getMessage());
        } catch (BusinessException e) {
            // 业务异常直接抛出（由全局异常处理器处理）
            log.error("创建预约挂号业务异常: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("创建预约挂号异常", e);
            return Result.error("服务异常，请稍后重试");
        }
    }
    
    /**
     * 取消预约挂号
     * 
     * @param appointmentId 预约ID
     * @param patientId 患者ID
     * @return 取消结果
     */
    @SaCheckRole("patient")
    @PostMapping("/cancel")
    public Result<Boolean> cancelAppointment(
            @RequestParam Long appointmentId,
            @RequestParam Long patientId) {
        log.info("接收到取消预约挂号请求, appointmentId: {}, patientId: {}", appointmentId, patientId);
        try {
            boolean result = registrationService.cancelAppointment(appointmentId, patientId);
            return Result.success(result ? "取消预约成功" : "取消预约失败", result);
        } catch (IllegalArgumentException e) {
            log.error("取消预约挂号参数错误: {}", e.getMessage());
            return Result.error(e.getMessage());
        } catch (BusinessException e) {
            // 业务异常直接抛出（由全局异常处理器处理）
            log.error("取消预约挂号业务异常: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("取消预约挂号异常", e);
            return Result.error("服务异常，请稍后重试");
        }
    }
    
    /**
     * 获取患者的预约记录
     * 
     * @param patientId 患者ID
     * @param status 预约状态 (可选)
     * @return 预约记录列表
     */
    @SaCheckRole("patient")
    @GetMapping("/patient/{patientId}")
    public Result<List<AppointmentVO>> getPatientAppointments(
            @PathVariable Long patientId,
            @RequestParam(required = false) Integer status) {
        log.info("接收到获取患者预约记录请求, patientId: {}, status: {}", patientId, status);
        try {
            List<AppointmentVO> appointmentVOs = registrationService.getPatientAppointmentVOs(patientId, status);
            return Result.success("获取预约记录成功", appointmentVOs);
        } catch (IllegalArgumentException e) {
            log.error("获取患者预约记录参数错误: {}", e.getMessage());
            return Result.error(e.getMessage());
        } catch (BusinessException e) {
            // 业务异常直接抛出（由全局异常处理器处理）
            log.error("获取患者预约记录业务异常: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("获取患者预约记录异常", e);
            return Result.error("服务异常，请稍后重试");
        }
    }
    
    /**
     * 获取医生的预约记录
     * 
     * @param doctorId 医生ID
     * @param date 指定日期 (可选)
     * @param status 预约状态 (可选)
     * @return 预约记录列表
     */
    @SaCheckRole("doctor")
    @GetMapping("/doctor/{doctorId}")
    public Result<List<AppointmentVO>> getDoctorAppointments(
            @PathVariable Long doctorId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate date,
            @RequestParam(required = false) Integer status) {
        log.info("接收到获取医生预约记录请求, doctorId: {}, date: {}, status: {}", doctorId, date, status);
        try {
            List<AppointmentVO> appointmentVOs = registrationService.getDoctorAppointmentVOs(doctorId, date, status);
            return Result.success("获取预约记录成功", appointmentVOs);
        } catch (IllegalArgumentException e) {
            log.error("获取医生预约记录参数错误: {}", e.getMessage());
            return Result.error(e.getMessage());
        } catch (BusinessException e) {
            // 业务异常直接抛出（由全局异常处理器处理）
            log.error("获取医生预约记录业务异常: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("获取医生预约记录异常", e);
            return Result.error("服务异常，请稍后重试");
        }
    }
    
    /**
     * 医生查看挂号记录详情
     * 
     * 获取挂号记录的详细信息，包括患者信息、医生信息、科室和门诊信息
     * 同时返回是否有关联的AI问诊会话ID
     * 
     * @param appointmentId 挂号记录ID
     * @param doctorId 医生ID，用于权限验证
     * @return 挂号记录详情
     */
    @SaCheckRole("doctor")
    @GetMapping("/doctor/{doctorId}/appointment/{appointmentId}")
    public Result<AppointmentVO> getAppointmentDetail(
            @PathVariable Long doctorId,
            @PathVariable Long appointmentId) {
        log.info("接收到医生查看挂号记录详情请求, doctorId: {}, appointmentId: {}", doctorId, appointmentId);
        try {
            AppointmentVO vo = registrationService.getAppointmentDetail(appointmentId, doctorId);
            return Result.success("获取挂号记录详情成功", vo);
        } catch (BusinessException e) {
            // 业务异常直接抛出（由全局异常处理器处理）
            log.error("获取挂号记录详情业务异常: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("获取挂号记录详情异常", e);
            return Result.error("服务异常，请稍后重试");
        }
    }
}
