package com.project.his.service.business.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.project.his.common.Constants;
import com.project.his.config.AppSecurityProperties;
import com.project.his.exception.BusinessException;
import com.project.his.exception.RateLimitException;
import com.project.his.domain.dto.UserLoginDTO;
import com.project.his.domain.dto.UserRegisterDTO;
import com.project.his.domain.dto.UserUpdateDTO;
import com.project.his.domain.po.Patient;
import com.project.his.domain.po.User;
import com.project.his.domain.po.Doctor;
import com.project.his.domain.po.Clinic;
import com.project.his.domain.po.Department;
import com.project.his.domain.vo.UserVO;
import com.project.his.service.business.IAuthService;
import com.project.his.service.entity.IPatientService;
import com.project.his.service.entity.IUserService;
import com.project.his.service.entity.LoginAttemptService;
import com.project.his.service.entity.MailService;
import com.project.his.service.entity.IDoctorService;
import com.project.his.service.entity.IClinicService;
import com.project.his.service.entity.IDepartmentService;
import com.project.his.utils.FileValidateUtils;
import com.project.his.utils.PasswordUtils;
import com.project.his.utils.minio.MinioUtils;
import com.project.his.utils.redis.RedissonService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;

/**
 * @description 登录鉴权，用户信息服务类
 * @create 2025-03-31 20:49
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements IAuthService {
    
    private final MailService mailService;
    private final RedissonService redissonService;
    private final IUserService userService;
    private final IPatientService patientService;
    private final IDoctorService doctorService;
    private final IClinicService clinicService;
    private final IDepartmentService departmentService;
    private final MinioUtils minioUtils;
    private final AppSecurityProperties securityProperties;
    private final LoginAttemptService loginAttemptService;
    
    @Override
    public void sendEmailCode(String email, String clientIp) {
        if (StringUtils.isBlank(email)) {
            throw new BusinessException("邮箱不能为空");
        }

        // IP 维度限流：同一 IP 每小时最多发送 N 次验证码
        if (securityProperties.getRateLimit().isEnabled() && StringUtils.isNotBlank(clientIp)) {
            try {
                long ipCount = redissonService.incrWithExpire(
                        Constants.RedisKey.HIS_MAIL_IP_RATE + clientIp, 3600_000L);
                if (ipCount > securityProperties.getRateLimit().getEmailIpPerHour()) {
                    throw new RateLimitException("验证码发送过于频繁，请稍后再试");
                }
            } catch (RateLimitException e) {
                throw e;
            } catch (Exception e) {
                log.warn("验证码 IP 限流检查失败，降级放行: {}", e.getMessage());
            }
        }

        // 同一邮箱 60 秒内只能发送一次验证码，防止邮件轰炸
        String cooldownKey = Constants.RedisKey.HIS_MAIL_COOLDOWN + email;
        if (!redissonService.setNx(cooldownKey, "1", 60_000L)) {
            throw new BusinessException("验证码发送过于频繁，请60秒后再试");
        }
        
        try {
            // 使用MailService发送验证码
            mailService.sendVerificationCode(email);
            log.info("已发送验证码到邮箱：{}", email);
        } catch (Exception e) {
            log.error("发送验证码失败: {}", e.getMessage(), e);
            // 发送失败时释放冷却，允许用户立即重试
            redissonService.remove(cooldownKey);
            throw new BusinessException("发送验证码失败");
        }
    }
    
    @Override
    public boolean checkUserExists(String username, String email) {
        if (StringUtils.isNotBlank(username)) {
            User user = userService.getByUsername(username);
            return user != null;
        }
        
        if (StringUtils.isNotBlank(email)) {
            User user = userService.getByEmail(email);
            return user != null;
        }
        
        return false;
    }
    
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void register(UserRegisterDTO registerDTO) {
        // 验证参数
        if (registerDTO == null) {
            throw new BusinessException("注册信息不能为空");
        }
        
        String username = registerDTO.getUsername();
        String password = registerDTO.getPassword();
        String email = registerDTO.getEmail();
        String verifyCode = registerDTO.getVerifyCode();
        
        if (StringUtils.isBlank(username)) {
            throw new BusinessException("用户名不能为空");
        }
        
        if (StringUtils.isBlank(password)) {
            throw new BusinessException("密码不能为空");
        }
        
        if (StringUtils.isBlank(email)) {
            throw new BusinessException("邮箱不能为空");
        }
        
        if (StringUtils.isBlank(verifyCode)) {
            throw new BusinessException("验证码不能为空");
        }

        // 验证验证码
        String key = Constants.RedisKey.HIS_MAIL_CODE + email;
        String codeInRedis = redissonService.getValue(key);
        
        if (StringUtils.isBlank(codeInRedis)) {
            throw new BusinessException("验证码已过期");
        }
        
        if (!codeInRedis.equals(verifyCode)) {
            throw new BusinessException("验证码错误");
        }
        
        // 删除验证码
        redissonService.remove(key);
        
        // 保存用户信息
        User user = new User();
        user.setUsername(username);
        // 密码使用 BCrypt 哈希（随机盐 + 慢哈希）
        user.setPassword(PasswordUtils.encode(password));
        user.setEmail(email);
        user.setPhone(registerDTO.getPhone());
        user.setRole(0); // 0-患者
        // 设置默认头像
        user.setAvatar(Constants.MinioConstants.DEFAULT_AVATAR_URL);
        user.setCreateTime(LocalDateTime.now());
        user.setUpdateTime(LocalDateTime.now());
        userService.save(user);
        
        // 保存患者信息
        Patient patient = new Patient();
        patient.setUserId(user.getId());
        patient.setName(registerDTO.getName());
        patient.setGender(registerDTO.getGender());
        patient.setAge(registerDTO.getAge());
        patient.setIdCard(registerDTO.getIdCard());
        patient.setRegion(registerDTO.getRegion());
        patient.setAddress(registerDTO.getAddress());
        patient.setCreateTime(LocalDateTime.now());
        patient.setUpdateTime(LocalDateTime.now());
        patientService.save(patient);
        
        log.info("用户注册成功：{}", username);
    }
    
    @Override
    public UserVO login(UserLoginDTO loginDTO) {
        if (loginDTO == null) {
            throw new BusinessException("登录信息不能为空");
        }
        
        String account = loginDTO.getAccount();
        String password = loginDTO.getPassword();
        
        if (StringUtils.isBlank(account)) {
            throw new BusinessException("账号不能为空");
        }
        
        if (StringUtils.isBlank(password)) {
            throw new BusinessException("密码不能为空");
        }

        // 检查账号是否因连续失败被锁定
        loginAttemptService.assertNotLocked(account);
        
        // 查询用户
        User user = null;
        
        // 判断是邮箱还是用户名
        if (account.contains("@")) {
            user = userService.getByEmail(account);
        } else {
            user = userService.getByUsername(account);
        }
        
        if (user == null) {
            // 统一文案，避免账号枚举
            loginAttemptService.recordFailure(account);
            throw new BusinessException("账号或密码错误");
        }
        
        // 验证密码（BCrypt，兼容历史 MD5 哈希）
        if (!PasswordUtils.matches(password, user.getPassword())) {
            loginAttemptService.recordFailure(account);
            throw new BusinessException("账号或密码错误");
        }

        // 登录成功，清除失败计数
        loginAttemptService.recordSuccess(account);

        // 历史 MD5 密码在登录成功后平滑升级为 BCrypt
        if (PasswordUtils.isLegacyHash(user.getPassword())) {
            user.setPassword(PasswordUtils.encode(password));
        }
        
        // 更新最后登录时间
        user.setUpdateTime(LocalDateTime.now());
        userService.updateById(user);
        
        // 记录登录状态
        StpUtil.login(user.getId(), loginDTO.getRememberMe());
        
        // 获取患者信息
        Patient patient = null;
        if (user.getRole() == 0) {
            patient = patientService.getByUserId(user.getId());
        }
        
        // 构建用户信息视图对象
        UserVO userVO = buildUserVO(user, patient);
        
        // 设置token
        userVO.setToken(StpUtil.getTokenValue());
        
        return userVO;
    }
    
    @Override
    public void logout() {
        StpUtil.logout();
    }
    
    @Override
    public UserVO getCurrentUserInfo() {
        if (!StpUtil.isLogin()) {
            throw new BusinessException("用户未登录");
        }
        
        Long userId = StpUtil.getLoginIdAsLong();
        User user = userService.getById(userId);
        
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        
        Patient patient = null;
        if (user.getRole() == 0) {
            patient = patientService.getByUserId(userId);
        }
        
        return buildUserVO(user, patient);
    }
    
    /**
     * 构建用户视图对象
     * @param user 用户对象
     * @param patient 患者对象
     * @return 用户视图对象
     */
    private UserVO buildUserVO(User user, Patient patient) {
        UserVO userVO = new UserVO();

        userVO.setUserId(user.getId());

        if (patient != null) {
            userVO.setPatientId(patient.getPatientId());
            userVO.setName(patient.getName());
            userVO.setGender(patient.getGender());
            userVO.setAge(patient.getAge());
            userVO.setRegion(patient.getRegion());
            userVO.setAddress(patient.getAddress());

            // 身份证号脱敏显示
            if (StringUtils.isNotBlank(patient.getIdCard())) {
                String idCard = patient.getIdCard();
                if (idCard.length() > 10) {
                    userVO.setIdCard(idCard.substring(0, 4) + "********" + idCard.substring(idCard.length() - 4));
                } else {
                    userVO.setIdCard(idCard);
                }
            }
        }

        // 如果是医生角色，则获取医生信息
        if (user.getRole() == 1) {
            Doctor doctor = doctorService.getDoctorByUserId(user.getId());
            if (doctor != null) {
                userVO.setDoctorId(doctor.getDoctorId());
                userVO.setName(doctor.getName());
                userVO.setTitle(doctor.getTitle());
                userVO.setIntroduction(doctor.getIntroduction());
                userVO.setClinicId(doctor.getClinicId());

                // 获取门诊和科室信息
                if (doctor.getClinicId() != null) {
                    Clinic clinic = clinicService.getById(doctor.getClinicId());
                    if (clinic != null) {
                        userVO.setClinicName(clinic.getClinicName());
                        userVO.setDeptId(clinic.getDeptId());

                        // 获取科室名称
                        if (clinic.getDeptId() != null) {
                            Department dept = departmentService.getById(clinic.getDeptId());
                            if (dept != null) {
                                userVO.setDeptName(dept.getDeptName());
                            }
                        }
                    }
                }
            }
        }

        userVO.setUsername(user.getUsername());
        userVO.setEmail(user.getEmail());
        userVO.setPhone(user.getPhone());
        userVO.setAvatar(user.getAvatar());
        userVO.setRole(user.getRole());
        userVO.setCreateTime(user.getCreateTime());
        userVO.setUpdateTime(user.getUpdateTime());

        return userVO;
    }
    
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updatePassword(String oldPassword, String newPassword) {
        // 验证参数
        if (StringUtils.isBlank(oldPassword)) {
            throw new BusinessException("原密码不能为空");
        }
        
        if (StringUtils.isBlank(newPassword)) {
            throw new BusinessException("新密码不能为空");
        }
        
        // 校验是否登录
        if (!StpUtil.isLogin()) {
            throw new BusinessException("用户未登录");
        }
        
        // 获取当前登录用户
        Long userId = StpUtil.getLoginIdAsLong();
        User user = userService.getById(userId);
        
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        
        // 验证原密码是否正确（兼容历史 MD5 哈希）
        if (!PasswordUtils.matches(oldPassword, user.getPassword())) {
            throw new BusinessException("原密码错误");
        }
        
        // 更新密码
        user.setPassword(PasswordUtils.encode(newPassword));
        user.setUpdateTime(LocalDateTime.now());
        userService.updateById(user);
        
        log.info("用户[{}]密码修改成功", user.getUsername());
    }
    
    @Override
    @Transactional(rollbackFor = Exception.class)
    public String updateAvatar(MultipartFile file) {
        // 校验图片（大小、扩展名白名单、Magic Number）
        FileValidateUtils.validateImage(file);
        
        // 校验是否登录
        if (!StpUtil.isLogin()) {
            throw new BusinessException("用户未登录");
        }
        
        // 获取当前登录用户
        Long userId = StpUtil.getLoginIdAsLong();
        User user = userService.getById(userId);
        
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        
        try {
            // 获取旧头像URL
            String oldAvatarUrl = user.getAvatar();
            // 如果是默认头像，则设置为null，不删除默认头像
            if (Constants.MinioConstants.DEFAULT_AVATAR_URL.equals(oldAvatarUrl)) {
                oldAvatarUrl = null;
            }
            
            // 上传新头像到MinIO
            String avatarUrl = minioUtils.updateAvatar(
                    Constants.MinioConstants.USER_AVATAR_BUCKET, 
                    file, 
                    oldAvatarUrl
            );
            
            // 更新用户头像
            user.setAvatar(avatarUrl);
            user.setUpdateTime(LocalDateTime.now());
            userService.updateById(user);
            
            log.info("用户[{}]头像更新成功", user.getUsername());
            return avatarUrl;
        } catch (Exception e) {
            log.error("更新头像失败: {}", e.getMessage(), e);
            throw new BusinessException("更新头像失败: " + e.getMessage());
        }
    }
    
    @Override
    @Transactional(rollbackFor = Exception.class)
    public UserVO updateUserInfo(UserUpdateDTO updateDTO) {
        if (updateDTO == null) {
            throw new BusinessException("更新信息不能为空");
        }
        
        // 校验是否登录
        if (!StpUtil.isLogin()) {
            throw new BusinessException("用户未登录");
        }
        
        Long userId = StpUtil.getLoginIdAsLong();
        
        // 获取用户信息
        User user = userService.getById(userId);
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        
        // 更新用户信息
        if (StringUtils.isNotBlank(updateDTO.getPhone())) {
            user.setPhone(updateDTO.getPhone());
        }
        
        user.setUpdateTime(LocalDateTime.now());
        userService.updateById(user);
        
        // 根据用户角色更新对应信息
        if (user.getRole() == 0) {
            // 患者角色
            updatePatientInfo(userId, updateDTO);
        } else if (user.getRole() == 1) {
            // 医生角色
            updateDoctorInfo(userId, updateDTO);
        }
        
        log.info("用户[{}]信息更新成功", user.getUsername());
        
        // 返回更新后的用户信息
        return getCurrentUserInfo();
    }
    
    /**
     * 更新患者信息
     * @param userId 用户ID
     * @param updateDTO 更新信息
     */
    private void updatePatientInfo(Long userId, UserUpdateDTO updateDTO) {
        // 获取患者信息
        Patient patient = patientService.getByUserId(userId);
        if (patient == null) {
            throw new BusinessException("患者信息不存在");
        }
        
        // 更新患者信息
        if (StringUtils.isNotBlank(updateDTO.getName())) {
            patient.setName(updateDTO.getName());
        }
        
        if (updateDTO.getGender() != null) {
            patient.setGender(updateDTO.getGender());
        }
        
        if (updateDTO.getAge() != null) {
            patient.setAge(updateDTO.getAge());
        }
        
        if (StringUtils.isNotBlank(updateDTO.getIdCard())) {
            // 跳过脱敏值（包含*号），只接受真实身份证号
            String idCard = updateDTO.getIdCard();
            if (!idCard.contains("*")) {
                patient.setIdCard(idCard);
            }
        }
        
        if (StringUtils.isNotBlank(updateDTO.getRegion())) {
            patient.setRegion(updateDTO.getRegion());
        }
        
        if (StringUtils.isNotBlank(updateDTO.getAddress())) {
            patient.setAddress(updateDTO.getAddress());
        }
        
        patient.setUpdateTime(LocalDateTime.now());
        patientService.updateById(patient);
    }
    
    /**
     * 更新医生信息
     * @param userId 用户ID
     * @param updateDTO 更新信息
     */
    private void updateDoctorInfo(Long userId, UserUpdateDTO updateDTO) {
        // 获取医生信息
        Doctor doctor = doctorService.getDoctorByUserId(userId);
        if (doctor == null) {
            throw new BusinessException("医生信息不存在");
        }
        
        // 更新医生信息
        if (StringUtils.isNotBlank(updateDTO.getName())) {
            doctor.setName(updateDTO.getName());
        }
        
        // 其他医生特有信息需要在Doctor类中定义或者扩展UserUpdateDTO
        
        doctor.setUpdateTime(LocalDateTime.now());
        doctorService.updateById(doctor);
    }
}

