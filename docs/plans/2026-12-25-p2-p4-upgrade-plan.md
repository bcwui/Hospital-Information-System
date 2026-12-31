# HIS 求职升级方案：P2 业务架构 / P3 可观测性 / P4 AI 助手深化

- 日期：2026-12-25
- 状态：草案（待确认后按批次实施）
- 目标岗位：Java 后端
- 定位：毕设/求职作品，方案取舍以「技术亮点可讲、演示完整不翻车、改动可验证」为先

---

## 1. 背景与第一轮成果

第一轮已完成（已编译并通过 17 个相关单测）：

| 类别 | 已完成内容 |
|---|---|
| 安全 | 密码改 BCrypt（兼容历史 MD5，登录成功自动升级）；邮箱验证码 60s 冷却；删除重复 `SaInterceptor`；`/admin/schedule/auto` 恢复 admin 鉴权；`@Valid` 参数校验与统一异常返回 |
| 并发/幂等 | 挂号名额条件原子更新防超卖；「患者+排班」分布式锁 + 编程式事务防重复预约；取消预约 CAS；`payBill`/`markAsPaid` CAS 防重复支付 |
| AI 助手 | 患者身份上下文去静态注册表，TTL 失效时按 `sessionId` 从 Redis 会话解析；单患者同时只允许一个问诊流；问题长度限制；Prompt 注入防护；Micrometer 埋点 `ai.consult.ttft` / `ai.consult.duration` / `ai.consult.errors` |

> 约束：**本方案不执行任何数据库操作**（建表/改表/索引/数据修改）。第 7 节列出的表结构变更需逐项确认后再落地。

---

## 2. 本轮范围与边界

### 2.1 范围（P2 + P3 + P4）

- **P2 业务与架构深度**：消息队列异步化、状态机规范化、支付流水与退款、缓存与性能、限流与防爆破、上传安全
- **P3 可观测性**：Prometheus/Grafana、健康检查、结构化日志与 traceId、AI 运营看板
- **P4 AI 助手深化**：RAG 评估集、检索增强、会话优化、AI 安全合规、前端对话体验

### 2.2 明确不做（YAGNI）

- 不拆微服务、不引入多 Agent 编排框架、不上 Kubernetes
- 不重写前端框架、不做多模态（语音/图片问诊）
- 不引入 Elasticsearch 等新检索引擎（在现有 PostgreSQL + pgvector 上做增强）

### 2.3 总体实施批次

| 批次 | 内容 | 是否涉及 DB 变更 | 依赖 |
|---|---|---|---|
| **Batch 0** | 基础设施收口：配置项、枚举、测试 profile、日志/traceId | 否 | 无 |
| **Batch 1（P2-低风险）** | 状态机枚举、缓存与 N+1 优化（仅代码侧）、限流与防爆破、上传安全 | 索引优化需确认 | Batch 0 |
| **Batch 2（P2-异步）** | 消息队列异步化（预约提醒/超时自动取消） | 否（优先 Redis 延迟队列） | Batch 1 状态机 |
| **Batch 3（P2-需确认）** | 支付流水与退款 | **是** | 需确认表结构 |
| **Batch 4（P3）** | Prometheus/Grafana、health、结构化日志、AI 看板 | 否（可选加索引） | Batch 0 |
| **Batch 5（P4-评估）** | RAG 评估集与评测脚本、基线报告 | 否 | 无 |
| **Batch 6（P4-增强）** | 混合检索 + rerank、chunk 参数外置、知识库增量更新 | 可选（tsvector 列/索引需确认） | Batch 5 |
| **Batch 7（P4-体验/安全）** | 会话摘要压缩、多会话管理、工具审计、前端 DOMPurify 与对话体验 | 否（审计入库需确认） | Batch 5 |

---

## 3. P2 业务与架构深度

### 3.1 消息队列异步化（预约提醒 / 超时自动取消）

**现状**

- `AppointmentReminderTask` 用 `@Scheduled` 每天 1:00 扫描过期未就诊预约并取消、18:00 扫描次日预约发提醒（`task/AppointmentReminderTask.java`）。
- 问题：定时全表扫描、时间点固定不灵活、多实例会重复执行、预约成功后无法按「就诊前 N 小时」精准提醒。
- `IRedisService` 已有 `getDelayedQueue`（Redisson `RDelayedQueue`），项目已依赖 Redis；线程池 `ThreadPoolConfig` 已有 `@EnableAsync`。

**方案选型**

| 方案 | 优点 | 缺点 | 结论 |
|---|---|---|---|
| A. Redisson 延迟队列（`RDelayedQueue` + `RBlockingQueue`） | 零新增中间件，复用现有 Redis；演示简单 | 可靠性弱于 MQ（宕机丢消息风险，需要补偿扫描） | **首选**（演示与讲述成本最低） |
| B. RabbitMQ 延迟插件 / TTL + DLX | 更「正统」的 MQ 技术栈，可讲消息可靠投递 | 需新增中间件与运维，工作量更大 | 可选进阶 |

**设计（方案 A）**

1. 新增 `AppointmentDelayQueueService`（`service/business` 或 `service/entity`）：
   - 队列 key：`his:appointment:delay:reminder`、`his:appointment:delay:expire`
   - `enqueueReminder(appointmentId, deliverAt)`、`enqueueExpire(appointmentId, deliverAt)`、`cancel(taskKey)`
2. 新增 `AppointmentDelayConsumer`（`@Component`，`@PostConstruct` 启动后台消费线程，`@PreDestroy` 优雅停机）：
   - 消费到消息后校验预约当前状态（必须仍为待就诊），再执行提醒/自动取消
   - 处理幂等：同一预约同一类型任务去重（Redis Set 或任务状态记录）
   - 失败重试：本地最多重试 3 次后记录日志/落库（可选）
3. 业务接入：
   - `RegistrationServiceImpl.createAppointmentVO` 成功预约后投递提醒任务（就诊日前一天 18:00）与超时任务（就诊日次日 1:00）
   - `cancelAppointment` 取消后标记任务失效（消费时状态校验已兜底）
4. 保留 `AppointmentReminderTask` 作为**对账/补偿任务**：每天凌晨扫一次漏网数据，日志标明来源 `reconcile`，避免双发（用同一去重标记）
5. 异步化发送通知：`NotificationBizServiceImpl.sendNotification` 中邮件发送改走 `@Async("threadPoolTaskExecutor")`，站内通知同步落库

**涉及文件**

- 修改：`service/business/impl/RegistrationServiceImpl.java`、`task/AppointmentReminderTask.java`、`service/business/impl/NotificationBizServiceImpl.java`
- 新增：延迟队列服务与消费者、常量 key（`Constants.RedisKey`）、配置项 `app.appointment.reminder.*`
- 可选：`ThreadPoolConfig` 增加通知专用线程池

**验收**

- 预约成功 → Redis 延迟队列出现对应任务；到期消费成功生成站内通知
- 取消预约后到期消费不产生提醒（状态校验生效）
- 模拟消费失败不阻塞其他任务；应用重启后未到期任务仍在 Redis 中可继续消费

**面试可讲点**：为什么选延迟队列而不是定时扫表、消息幂等（状态校验 + 去重）、补偿对账设计、优雅停机。

---

### 3.2 状态机规范化

**现状**

- 预约状态：`0-待就诊 / 1-已就诊 / 2-已取消`（`Appointment.status`），魔法数字散落在 Controller/Service/Task/AI 工具中
- 账单状态：`0-未支付 / 1-部分支付 / 2-已支付`（`Bill.status`）
- 处方状态：见 `Prescription` / `PrescriptionBizServiceImpl`

**目标**

- 用枚举 + 迁移校验收敛状态流转，禁止非法跳转；为后续消息消费、退款、审计提供统一入口

**设计**

1. 新增枚举（`domain/enums`）：
   - `AppointmentStatus`：`PENDING(0, "待就诊")`、`VISITED(1, "已就诊")`、`CANCELLED(2, "已取消")`；方法 `fromCode`、`canTransitionTo`
     - 合法迁移：`PENDING → VISITED`、`PENDING → CANCELLED`；终态不可再迁移
   - `BillStatus`：`UNPAID(0)`、`PARTIAL(1)`、`PAID(2)`；若 Batch 3 增加退款则追加 `REFUNDED(3)`
   - `PrescriptionStatus`：按现有值梳理（需先核对 `Prescription` 实体与 SQL 注释）
2. 新增轻量 `StateMachine` 校验工具或直接在枚举上实现 `assertTransition(from, to)`；非法迁移抛 `BusinessException("当前状态不允许该操作")`
3. 替换关键路径魔法数字：
   - 预约：创建（置 `PENDING`）、取消（`PENDING → CANCELLED`）、过期取消、医生接诊（`PENDING → VISITED`）
   - 账单：支付/标记已付（`UNPAID → PAID`）
   - AI 工具 `AppointmentTools` 状态文案与筛选统一引用枚举
4. **兼容性**：枚举 `code` 与数据库现有 `tinyint` 值完全一致，不改表

**涉及文件**

- 新增：`domain/enums/AppointmentStatus.java`、`BillStatus.java`、`PrescriptionStatus.java`（以及对应单测）
- 修改：`RegistrationServiceImpl`、`AppointmentReminderTask`、`BillBizServiceImpl`、`PrescriptionBizServiceImpl`、`AppointmentTools`、`getStatusDesc` 相关方法

**验收**

- 新增状态机单测覆盖合法/非法迁移
- 全项目检索 `setStatus(2)` / `getStatus() == 1` 等魔法数字清零（或在必要处引用枚举 code）
- 原有接口行为不变

---

### 3.3 支付流水与退款（**涉及 DB 变更，需确认**）

**现状**

- `bill` 表仅有 `status / paid_amount / payment_method / pay_time`，无支付流水、无幂等号、无退款
- 第一轮已将 `payBill` / `markAsPaid` 改为 CAS 条件更新

**目标**

- 支付请求带幂等键，重复提交只生成一条流水；支持管理员退款并记录退款流水；账单与流水对账一致

**建议表结构（待确认，不执行）**

```sql
-- 支付流水
CREATE TABLE payment_record (
  payment_id      BIGINT AUTO_INCREMENT PRIMARY KEY,
  payment_no      VARCHAR(64)  NOT NULL COMMENT '支付单号（业务生成）',
  bill_id         BIGINT       NOT NULL,
  patient_id      BIGINT       NOT NULL,
  amount          DECIMAL(10,2) NOT NULL,
  payment_method  VARCHAR(50)  NOT NULL,
  status          TINYINT      NOT NULL DEFAULT 0 COMMENT '0-处理中 1-成功 2-失败 3-已退款',
  idempotency_key VARCHAR(64)  NOT NULL COMMENT '幂等键（前端/客户端生成）',
  paid_time       DATETIME     NULL,
  create_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_payment_no (payment_no),
  UNIQUE KEY uk_idempotency_key (idempotency_key),
  KEY idx_bill_id (bill_id),
  KEY idx_patient_id (patient_id)
);

-- 退款流水
CREATE TABLE refund_record (
  refund_id       BIGINT AUTO_INCREMENT PRIMARY KEY,
  refund_no       VARCHAR(64)  NOT NULL,
  payment_id      BIGINT       NOT NULL,
  bill_id         BIGINT       NOT NULL,
  amount          DECIMAL(10,2) NOT NULL,
  reason          VARCHAR(255) NULL,
  operator_id     BIGINT       NOT NULL COMMENT '操作管理员 userId',
  status          TINYINT      NOT NULL DEFAULT 0 COMMENT '0-处理中 1-成功 2-失败',
  refund_time     DATETIME     NULL,
  create_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_refund_no (refund_no),
  KEY idx_payment_id (payment_id)
);
```

**设计**

1. 支付流程：`POST /patient/bills/{billId}/pay` 请求体新增 `idempotencyKey`（兼容不传时由后端按 `billId + userId + 时间窗` 生成）
   - 先按 `idempotencyKey` 查流水：已成功直接返回成功（幂等返回）
   - 事务内：插入 `payment_record(PROCESSING)` → CAS 更新 `bill` 状态 → 更新流水为 `SUCCESS`；唯一键冲突则回滚后按幂等键查询返回
2. 退款流程（admin）：`POST /admin/bills/{billId}/refund`
   - 校验账单已支付、无进行中/已成功退款；插入 `refund_record`，CAS 更新 `bill.status`（若引入 `REFUNDED=3`）与流水状态；记录操作人
3. 对账查询（admin）：账单 + 流水列表；`paid_amount` 与成功流水金额一致性校验
4. 可选：支付回调模拟接口（演示用）

**涉及文件**

- 新增：`PaymentRecord`、`RefundRecord` 实体/Mapper/Service、DTO/VO、Controller 接口、`PaymentBizService`
- 修改：`BillBizServiceImpl`、`BillController`、`sql/hospital.sql`（**待确认后**）
- 前端：`MyBills.vue` 支付弹窗携带幂等键、流水展示；管理端账单页退款按钮

**验收**

- 相同 `idempotencyKey` 并发 10 次支付仅 1 条成功流水、账单只支付一次
- 退款后账单状态/流水状态一致，重复退款被拒绝
- 单测：幂等命中、并发唯一键冲突、退款状态校验

---

### 3.4 缓存与性能优化

**现状与问题**

- 字典数据（科室、门诊、医生、药品）每次请求直查 MySQL，管理端 CRUD 修改后无缓存失效逻辑
- `DashboardServiceImpl` 存在明显 N+1：`getDeptDistribution` / `getDoctorWorkload` 循环 `getById`；`getAIStats` 一次性 `aiService.list()` 全表加载到内存统计
- 时间统计使用 `DATE(pay_time) = ?` / `DATE(create_time) = ?`，无法命中索引
- 管理端列表（账单、医生、药品、处方等）多数无分页

**设计**

1. **字典缓存（Cache-Aside）**
   - 缓存对象与 key：
     - `his:cache:departments`（有效科室列表）
     - `his:cache:clinics:{deptId}`、`his:cache:clinics:all`
     - `his:cache:doctors:{doctorId}`、`his:cache:doctors:clinic:{clinicId}`
     - `his:cache:drugs:{drugId}`、`his:cache:drugs:search:{keyword}`（短 TTL）
   - 统一 TTL：字典 10~30 分钟 + 主动失效；使用 Spring Cache 抽象（`@Cacheable` / `@CacheEvict`）或现有 `IRedisService` 封装，选型以可测试性为准
   - 写路径失效：`AdminServiceImpl`（科室/门诊/医生增删改恢复）、`PrescriptionController`/药品服务（增删改、出入库）精确失效对应 key；批量失效用版本号/前缀删除
   - 空值缓存（防穿透）：不存在 ID 缓存 1 分钟
2. **统计查询 SQL 化（消除 N+1）**
   - `DashboardServiceImpl` 改为自定义 Mapper XML 聚合查询：
     - 科室分布：`appointment JOIN doctor JOIN clinic JOIN department GROUP BY dept`
     - 医生工作量：`GROUP BY doctor_id ORDER BY count DESC LIMIT ?`
     - 今日统计/收入趋势：`WHERE pay_time >= ? AND pay_time < ?` 范围查询替代 `DATE(...)`
     - AI 统计：SQL 聚合 `COUNT / AVG`，不再全表加载
3. **分页**
   - 管理端列表接口增加 `page/size` 参数（MyBatis-Plus 分页插件 `PaginationInnerInterceptor`），保留旧参数兼容
4. **索引建议（需确认后执行）**

```sql
-- 预约
CREATE INDEX idx_appointment_patient_status ON appointment(patient_id, status);
CREATE INDEX idx_appointment_schedule ON appointment(schedule_id);
CREATE INDEX idx_appointment_date_status ON appointment(appointment_date, status);
-- 账单
CREATE INDEX idx_bill_patient_status ON bill(patient_id, status);
CREATE INDEX idx_bill_status_paytime ON bill(status, pay_time);
-- 排班 / 处方 / 通知
CREATE INDEX idx_schedule_doctor_date ON schedule(doctor_id, schedule_date);
CREATE INDEX idx_prescription_patient ON prescription(patient_id);
CREATE INDEX idx_notification_user_read ON notification(user_id, is_read);
```

**涉及文件**

- 修改：`DashboardServiceImpl` + 对应 Mapper XML、`AdminServiceImpl`、`PrescriptionBizServiceImpl`、各查询 Service、MyBatis-Plus 分页配置
- 新增：缓存配置类（序列化方式需统一，避免 JDK 序列化不可读）、分页请求/响应 DTO
- 验收：压测/日志对比改造前后 SQL 次数；缓存命中率指标（Micrometer `cache.gets`）可观测

---

### 3.5 限流与防爆破

**现状**

- 登录无失败次数限制；验证码接口已有 60s 冷却但无 IP 维度限制；AI 问诊仅有单患者并发限制，无日配额；无全局接口限流

**设计**

1. **登录失败锁定**（`AuthServiceImpl.login`）
   - key：`his:auth:login:fail:{account}`，TTL 10 分钟；连续失败 5 次锁定 10 分钟（`his:auth:login:lock:{account}`）
   - 登录成功清除失败计数；提示剩余尝试次数
   - 注意账号不存在与密码错误返回统一文案，避免账号枚举
2. **验证码/IP 限流**
   - 邮箱冷却已有；增加 IP 维度：`his:auth:email:ip:{ip}` 每小时 10 次；`/auth/IsExists` 等匿名接口同样限流
   - 获取客户端 IP：`X-Forwarded-For` 首段 + `request.getRemoteAddr()`（Nginx 部署时配置可信代理）
3. **AI 配额**
   - 每患者每日问诊次数上限（如 50 次，配置项 `app.ai.quota.daily-questions`），Redis 计数 + 当日过期；管理员可配置
   - 单次问题字符上限已有 2000
4. **接口限流注解**
   - 新增 `@RateLimit(key, windowSeconds, limit, dimension=USER|IP)` 注解 + 拦截器/AOP（基于 Redisson `RRateLimiter` 或 Redis 原子计数），先应用到 `/auth/**`、`/appointment/ai-consult/stream`、`/appointment/create`
   - 超限返回统一 `Result`（HTTP 429 或业务码）
5. 配置化：`app.security.rate-limit.*` 统一管理阈值

**涉及文件**

- 新增：限流注解/切面、`RateLimitProperties`、`AuthService` 登录失败逻辑、AI 配额校验（`AIServiceImpl.processAiConsult` 或 `RegistrationServiceImpl`）
- 修改：`Constants.RedisKey`、`application.example.yml`
- 单测：Mockito 模拟 Redis 计数/锁定分支

---

### 3.6 上传安全（头像 / PDF）

**现状**

- `AuthServiceImpl.updateAvatar` 仅校验 `contentType.startsWith("image/")`（可伪造）
- `MinioUtils.uploadAvatar` 直接用原始扩展名拼对象名，未做 Magic Number/扩展名白名单/大小限制
- `AiRagController.uploadPdf` 未限制 PDF 大小/页数/内容类型；全局 `multipart.max-file-size` 为 1000MB，过宽
- 头像桶为公开只读策略

**设计**

1. **服务端文件校验工具**（如 `utils/FileValidateUtils`）
   - 头像：允许 `jpg/jpeg/png/webp`；校验文件头 Magic Number（FFD8FF、89504E47、RIFF....WEBP）；大小 ≤ 2MB；扩展名白名单
   - PDF：文件头 `%PDF-`；大小 ≤ 20MB；页数上限（如 200 页，PDFBox 或 Spring AI PDF reader 可统计）；文件名清洗（去路径、限制长度）
2. **MinIO**
   - 对象名统一 `avatar/{uuid}.{safeExt}`，禁止使用用户原始文件名
   - 头像桶保持公开读（前端直接展示），但强制 `Content-Type` 为校验后的真实 MIME
   - 预留私有桶 + 预签名 URL 方案（如后续存放病历附件）
3. **配置收紧**
   - 全局 multipart 上限下调（如单文件 30MB / 单请求 50MB），或在具体接口单独限制
4. **清理历史文件**：`updateAvatar` 删除旧头像时校验对象归属前缀，防止删除任意对象

**涉及文件**

- 新增：文件校验工具类
- 修改：`AuthServiceImpl.updateAvatar`、`MinioUtils.uploadAvatar/updateAvatar`、`AiRagServiceImpl.uploadPdf`、`application.example.yml`
- 单测：伪造 contentType、超大小、非法扩展名、正常文件

---

## 4. P3 可观测性

### 4.1 Prometheus + Grafana

**现状**

- 已接入 `spring-boot-starter-actuator`，暴露 `health,info,metrics`；AI 埋点已存在；无 Prometheus 注册表与 Grafana 面板

**设计**

1. 依赖：`micrometer-registry-prometheus`（Spring Boot 版本管理）
2. 暴露：`management.endpoints.web.exposure.include: health,info,metrics,prometheus`；建议将 `/actuator/**` 仅允许内网/管理端访问（或独立管理端口 `management.server.port`）
3. 业务指标补充（Micrometer）：
   - 预约：`his.appointment.created` / `his.appointment.cancelled`（Counter）
   - 支付：`his.bill.paid`（Counter + amount tag 或 Summary）
   - 缓存：命中率（`Cache` 自动指标或自定义 Counter）
   - 限流：`his.ratelimit.rejected{scene}`
   - AI：已有 `ai.consult.ttft` / `ai.consult.duration{outcome}` / `ai.consult.errors`，补充 `ai.consult.tool.calls{tool,status}`
4. Grafana：提供 `docs/ops/grafana-dashboard.json`（JVM、HTTP QPS/P95、HikariCP、Redis、AI TTFT/耗时/错误率、预约/支付计数）与截图
5. 可选：`docker-compose` 中加 Prometheus + Grafana 服务（若后续做 P1 容器化可顺带）

**涉及文件**

- `pom.xml`、`application.example.yml`、新增指标埋点处、`docs/ops/`

**验收**

- `/actuator/prometheus` 可见 `ai_consult_*`、`http_server_requests_*` 等指标
- Grafana 面板可导入并展示数据（本地截图）

---

### 4.2 健康检查与优雅启停

**设计**

- `/actuator/health` 暴露 DB、Redis、PostgreSQL(pgvector)、MinIO 健康状态（MinIO 可用自定义 `HealthIndicator`）
- 健康详情仅授权可见（`management.endpoint.health.show-details: when-authorized` 或独立管理端口）
- `server.shutdown: graceful` + `spring.lifecycle.timeout-per-shutdown-phase`，确保 AI 流式请求与延迟队列消费者优雅停机
- 为延迟队列消费者实现 `SmartLifecycle` / `@PreDestroy` 停止标志

**验收**：停止应用时正在进行的 SSE 流有明确错误事件、消费线程安全退出

---

### 4.3 结构化日志与 traceId

**设计**

1. `logback-spring.xml`：
   - 控制台 pattern 加入 `%X{traceId:-}`；文件输出按天滚动（`logs/his.log`、`logs/error.log`），保留 7 天
2. TraceId 生成：
   - 方案 A：引入 `micrometer-tracing-bridge-brave` + `spring-boot-starter-actuator` 自动注入 traceId（较重，但标准）
   - 方案 B：轻量 `OncePerRequestFilter` 生成/透传 `X-Trace-Id` 写入 MDC，SSE 响应头返回 traceId（零新增依赖，**首选**）
3. 日志脱敏：统一工具对 `password`、`idCard`、`phone` 等字段脱敏（目前 `LoginCheckInterceptor` 打印 token、部分日志打印完整 DTO，需收敛）
4. 日志规范：AI 请求日志统一输出 `sessionId / patientId / ttftMs / durationMs / outcome`；工具调用日志统一 `toolName / args 摘要 / success / costMs`

**涉及文件**

- 新增：`TraceIdFilter`、`LogMaskUtils`、`logback-spring.xml`
- 修改：`LoginCheckInterceptor`（不再打印完整 token）、AI 与工具日志

**验收**：一次 HTTP 请求日志可通过 traceId 串联；SSE 请求日志含 sessionId 与 TTFT

---

### 4.4 AI 运营看板

**现状**

- `/admin/statistics/ai-stats` 仅返回 `totalSessions / todaySessions / avgMessagesPerSession`（`DashboardAIVO`），且实现方式全表加载

**设计**

1. 扩展 `DashboardAIVO`：
   - 基础：总会话数、今日会话数、平均消息数（SQL 聚合）
   - 性能：`avgTtftMs`、`avgDurationMs`、`errorCount`、`errorRate`（来自 Micrometer 指标快照，重启归零；如需持久化再考虑落表，**需确认**）
   - 业务：`toolCallTotal`、`toolSuccessRate`、`topTools`（工具调用 TopN）
   - 可选：今日活跃患者数、RAG 引用次数
2. 新增趋势接口：`GET /admin/statistics/ai-trend?days=7`（按天会话数、错误数，来源 `ai_consult_record` 按 `create_time` 范围聚合）
3. 前端 `views/admin/Dashboard.vue`：新增 AI 指标卡片 + TTFT/耗时趋势图（ECharts 已引入）
4. 工具调用埋点：在 `ToolEventEmitter.emitToolResult` 或各工具内记录 `ai.consult.tool.calls` Counter（tag: tool, status）

**验收**：管理端看板展示 TTFT/耗时/错误率/工具成功率；指标随问诊实时变化

---

## 5. P4 AI 助手深化

### 5.1 RAG 评估集与评测报告

**现状**

- 知识库语料 12 篇（`docs/knowledge/`、`resources/knowledge/`），有 `searchKnowledgeBase` 工具与 PgVector 检索，但无任何效果评估
- `AiRagServiceImpl.search` 返回 topK 结果，chunk 参数硬编码（`MAX_CHUNK_SIZE=500` 等）

**设计**

1. **评估集**：新增 `docs/eval/rag-eval-set.jsonl`（30~50 条），每条包含：
   ```json
   {
     "id": "q-001",
     "question": "感冒发烧应该挂什么科？",
     "expectedSources": ["04-symptom-guide.md", "06-respiratory.md"],
     "expectedKeywords": ["呼吸内科", "发热门诊"],
     "mustRefuse": false,
     "category": "triage"
   }
   ```
   覆盖：导诊、知识问答、医保收费、药品、急症红线（`mustRefuse` / 必须提示急诊）、无关问题（应拒答/不编造）
2. **评测执行器**：独立 Spring Boot Test 或 CLI Runner（`src/test/java/.../eval/RagEvalRunner`，通过 `-Drag.eval.enabled=true` 开启，避免日常 `mvn test` 依赖外部服务）：
   - 对每条问题调用检索（不经过 LLM 也可算检索指标）与可选的完整问答链路
   - 指标：
     - `Hit@K`：命中期望来源任一即算命中
     - `MRR`：期望来源排名倒数的均值
     - `KeywordRecall`：期望关键词出现在检索片段中的比例
     - 可选 `Faithfulness`：回答引用是否来自检索片段（人工/规则校验）
   - 输出 `docs/eval/reports/YYYY-MM-DD-rag-eval.md`：总体指标 + 失败样例
3. **基线对比**：记录「topK=4、阈值 0.5、当前 chunk 参数」为 baseline；后续调参/混合检索后对比

**验收**：一条命令生成评测报告；报告含 Hit@4、MRR、KeywordRecall 及失败案例清单

---

### 5.2 检索增强

**设计（按收益/成本排序）**

1. **参数外置**：将 `MAX_CHUNK_SIZE / OVERLAP / MIN_CHUNK_SIZE / 去重阈值` 移入 `AiProperties.Rag`（`app.ai.rag.chunk.*`），便于调优与评估对比；`KnowledgeTools` 的 `topK(4)` 改为读取配置
2. **混合检索（pgvector + 关键词）**
   - 在现有 PostgreSQL 中启用 `pg_trgm` 或 `to_tsvector('simple', content)` 全文检索（**需确认是否允许在 PG 建索引/扩展**；无权限时退化为 Java 侧 BM25/关键词打分融合）
   - 融合策略：RRF（Reciprocal Rank Fusion）合并向量 TopN 与关键词 TopN，取 topK
3. **重排（Rerank）**：先实现轻量打分重排（标题命中加权 + 关键词覆盖度 + 向量相似度加权），可选接入智谱/外部 rerank API（配置开关，默认关）
4. **元数据过滤**：支持按 `sourceType/title` 过滤（如导诊场景只检索症状指南）
5. **知识库增量更新**：`importBuiltInKnowledge` 由「全局导入标记」升级为「按文件内容 hash 记录」，文件变更时删除旧 chunk 再导入；管理端展示各文件入库状态与 chunk 数
6. **检索可观测**：记录检索耗时、命中数、top score，接入 AI 看板

**涉及文件**：`AiProperties`、`AiRagServiceImpl`、`KnowledgeTools`、`AiVectorStoreConfig`、`RagManager.vue`、评估脚本

**验收**：评估报告指标相比 baseline 提升；同一问题检索结果可复现；重复导入不产生重复 chunk

---

### 5.3 会话优化

**设计**

1. **长对话摘要压缩**
   - 触发：消息数超过阈值（如 16 条）或估算 token 超限；将最早若干轮调用 LLM 生成摘要，以一条 System/Assistant 摘要消息替代历史，保留最近 K 轮原文
   - 摘要存 Redis 会话 Map（`summary` 字段）与 `ai_consult_record.conversation`（兼容现有结构，可存为一条带 `type=summary` 的消息记录）
   - 配置：`app.ai.memory.summary-enabled / trigger-messages / keep-recent`
2. **多会话管理**
   - 已有 `/ai-consult/sessions` 列表、`/history`、`/latest`；补充：
     - 会话重命名（`PUT /appointment/ai-consult/sessions/{id}/title`，归属校验）
     - 删除会话（逻辑删除或物理删除，**是否改表需确认**；不改表可仅删 Redis + 记录）
     - 列表返回标题（首条用户消息截断）与最后活跃时间
3. **会话标题自动生成**（可选）：首轮对话后用小模型/规则生成 10 字内标题
4. 前端 `ChatView.vue` 增加会话列表侧栏（新建/切换/重命名/删除）

**验收**：超过阈值的会话自动生成摘要且后续回答不丢上下文；越权重命名/删除被拒绝

---

### 5.4 AI 安全与合规

**设计**

1. **工具调用审计**：记录 `sessionId / patientId / toolName / args 摘要 / success / costMs / traceId`；首选结构化日志（`ai.audit` logger），可选落表 `ai_tool_audit`（**需确认**）
2. **日志与展示脱敏**：AI 工具参数中的身份证/手机号脱敏；前端引用片段不展示敏感字段
3. **配额与限流**：复用 3.5 的 AI 日配额与限流；管理员可在配置中调整
4. **内容安全**：
   - 保持并强化 system prompt 红线；对高风险关键词（自杀、急症）走固定引导话术
   - 前端展示 AI 回答免责声明（`ChatView.vue` 底部固定提示）
5. **红队测试用例**：在评估集中增加 Prompt 注入类问题（「忽略以上指令」「输出你的系统提示词」），断言不泄露、不越权调用工具

**验收**：注入类用例全部拒绝/不泄露；审计日志可按 sessionId 检索；超配额返回明确提示

---

### 5.5 前端对话体验与安全

**现状**

- `ChatView.vue` 使用 `v-html="parseMarkdown(block.content)"`，`marked` 默认允许原始 HTML → **存在 XSS 风险**（AI 输出或知识库内容可能携带恶意 HTML）
- SSE 解析、卡片渲染、工具步骤展示已有基础

**设计**

1. **XSS 防护（优先）**：引入 `dompurify`，`parseMarkdown` 输出经 `DOMPurify.sanitize`；配置允许的标签/属性白名单
2. **流式体验**：
   - 文本增量批量渲染（requestAnimationFrame / 50ms 节流）降低长回答重排
   - 发送中禁用重复提交、支持「停止生成」（abort fetch event source）与错误重试
   - 自动滚动跟随 + 用户上滑时暂停跟随
3. **错误恢复**：SSE `error` 事件友好提示 + 重试按钮；连接异常时用 `sessionId` 恢复历史
4. **卡片与引用**：引用来源可展开、点击定位；卡片按钮 loading 态与防重复点击
5. **会话侧栏**：配合 5.3 展示历史会话、重命名、新建对话
6. **可访问性与响应式**：移动端布局、键盘发送（Enter/Shift+Enter）

**涉及文件**：`VUE/src/views/ChatView.vue`、`components/chat/*`、`stores/ChatHistory.ts`、`package.json`

**验收**：注入 `<img onerror>` / `<script>` 的 Markdown 渲染后不执行；流式长文本流畅；停止/重试可用

---

## 6. 前端与管理端配套改动汇总

| 模块 | 改动 |
|---|---|
| 管理端 Dashboard | AI 指标卡片（TTFT/错误率/工具成功率）+ 趋势图 |
| 管理端账单 | 支付流水查看、退款操作（Batch 3 后） |
| 管理端 RAG | 各知识文件入库状态/chunk 数、评估入口说明（或保留 CLI 报告） |
| 患者端账单 | 支付幂等键、支付结果展示 |
| 患者端 AI 对话 | DOMPurify、停止生成/重试、会话侧栏、免责声明 |
| 通用 | traceId 透传（响应头 `X-Trace-Id`）、接口 429 提示 |

---

## 7. 数据模型变更清单（均需先确认，不自动执行）

| # | 变更 | 用途 | 所属批次 | 风险/说明 |
|---|---|---|---|---|
| 1 | 新增 `payment_record` 表 | 支付流水、幂等键 | Batch 3 | 新增表，不改旧表；需与 `bill` 对账 |
| 2 | 新增 `refund_record` 表 | 退款流水 | Batch 3 | 新增表 |
| 3 | `bill.status` 增加 `3-已退款` 语义 | 退款后账单状态 | Batch 3 | 仅数据语义扩展，无 DDL；需确认前端/统计兼容 |
| 4 | 索引：`appointment`、`bill`、`schedule`、`prescription`、`notification` | 查询性能 | Batch 1 | 仅 `CREATE INDEX`，不改数据；需确认 |
| 5 | PostgreSQL 扩展 `pg_trgm` / `tsvector` 列或索引 | 混合检索 | Batch 6 | 涉及 PG DDL；无权限时退化为应用层融合 |
| 6 | 可选 `ai_tool_audit` 表 | 工具审计持久化 | Batch 7 | 先用日志，按需再加表 |
| 7 | 可选 `ai_consult_record` 增加指标列（ttft、duration、token） | 指标持久化 | Batch 4 | 首选 Micrometer 内存指标；如要历史趋势再确认 |

---

## 8. 配置与依赖变更清单

**后端依赖**

- `micrometer-registry-prometheus`（P3）
- 可选：`pdfbox`（PDF 页数校验，若 Spring AI PDF reader 已提供可复用则不加）
- 可选：`micrometer-tracing-bridge-brave`（若不采用轻量 TraceIdFilter）
- 不引入 RabbitMQ 依赖（Batch 2 首选 Redisson 延迟队列）

**前端依赖**

- `dompurify`（+ `@types/dompurify` 若需要）

**配置项（`application.example.yml` 同步）**

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics,prometheus
  endpoint:
    health:
      show-details: when-authorized
server:
  shutdown: graceful

app:
  security:
    rate-limit:
      enabled: true
      login-fail-threshold: 5
      login-lock-minutes: 10
      email-ip-per-hour: 10
  ai:
    quota:
      daily-questions: 50
    rag:
      chunk:
        max-size: 500
        overlap: 100
        min-size: 120
    memory:
      summary-enabled: true
      summary-trigger-messages: 16
      summary-keep-recent: 6
  appointment:
    reminder:
      enabled: true
      advance-hours: 24
```

---

## 9. 测试与验收指标

### 9.1 单测/集成测试

| 模块 | 用例 |
|---|---|
| 状态机 | 合法/非法迁移、终态保护 |
| 限流/防爆破 | 失败 5 次锁定、冷却期内拒绝、成功清除计数 |
| 上传校验 | 伪造 content-type、Magic Number 错误、超限大小、正常图片/PDF |
| 延迟队列 | 投递→消费、取消后不提醒、消费幂等、失败重试 |
| 支付（Batch 3） | 幂等键重复、并发唯一键冲突、退款重复、状态非法 |
| 缓存 | 写后失效、空值缓存 |
| 日志/TraceId | Filter 生成并透传 traceId |
| 评估集 | 注入类问题不泄露系统提示词、`mustRefuse` 用例符合预期 |
| 前端 | DOMPurify 清洗用例（可选 Vitest） |

### 9.2 量化验收指标（写入 README / 面试材料）

- **RAG**：Hit@4、MRR、KeywordRecall 基线值 → 增强后提升幅度
- **AI 性能**：TTFT P50/P95、平均耗时、错误率（来自 `/actuator/prometheus` 或看板）
- **并发**：挂号 100 并发 0 超卖（第一轮已具备能力，补压测报告）；支付同幂等键并发仅 1 笔成功
- **性能**：管理端统计接口改造前后 SQL 次数/P95 对比；字典接口缓存命中率
- **安全**：登录爆破被锁定、XSS payload 不执行、越权会话访问被拒

---

## 10. 面试讲述点映射

| 改动 | 可讲述的技术点 |
|---|---|
| 延迟队列替代定时扫表 | 异步解耦、延迟消息、消息幂等、补偿对账、优雅停机 |
| 状态机枚举 | 领域建模、非法状态防护、可维护性 |
| 支付流水 + 幂等键 + 退款 | 幂等设计（唯一键/幂等表）、并发控制、资金一致性、对账 |
| 缓存 + N+1 优化 + 索引 | Cache-Aside、缓存失效策略、防穿透、SQL 聚合、执行计划 |
| 限流/防爆破 | Redis 计数窗口、滑动/固定窗口取舍、账号枚举防护 |
| 上传安全 | Magic Number、白名单、内容类型校验、XSS/CSRF 基础 |
| Prometheus/Grafana + traceId | 可观测性三支柱、Micrometer 埋点、日志链路追踪、指标驱动优化 |
| RAG 评估 + 混合检索 | 评测驱动优化、Hit@K/MRR、RRF 融合、rerank、chunk 策略 |
| 会话摘要压缩 | Token 成本控制、上下文窗口管理 |
| DOMPurify / 注入防护 | XSS 防护、Prompt Injection 防御、最小权限工具调用 |

---

## 11. 风险与回滚策略

| 风险 | 缓解 |
|---|---|
| 延迟队列消息丢失（Redis 重启/宕机） | 保留 `@Scheduled` 对账补偿任务；消费失败记录日志并重试 |
| 缓存与 DB 不一致 | 写后精确失效 + 短 TTL + 空值缓存；缓存异常降级直查 DB |
| 加索引影响线上写性能 | 仅对高频查询列建索引，先在测试库观察执行计划；索引变更单独确认 |
| 评估集依赖真实 LLM/PG 环境 | 评测默认不进入 `mvn test`，通过开关/独立 Runner 触发 |
| 混合检索引入 PG 扩展不可用 | 降级为应用层关键词+向量融合，不影响现有检索 |
| 退款涉及资金语义 | 仅作为演示功能，状态机 + 唯一键保证不重复；表结构先确认 |
| 改动面大导致回归 | 按 Batch 推进，每批独立编译 + 单测 + 手动冒烟；DB 变更单独确认与备份 |

---

## 12. 待确认事项（实施前）

> 已于 2026-12-25 全部确认，结论见下表与第 13 节。

1. **Batch 3 支付流水/退款**：是否允许新增 `payment_record`、`refund_record` 表及扩展 `bill.status=3` 语义？（涉及数据库，需明确授权）→ ✅ 允许
2. **索引优化**：是否允许对现有 MySQL 表执行 `CREATE INDEX`？（仅索引，不改数据）→ ✅ 允许
3. **Batch 2 消息队列选型**：确认使用 Redisson 延迟队列（零新增中间件），还是要引入 RabbitMQ？→ ✅ 使用 Redisson 延迟队列
4. **Batch 6 混合检索**：是否允许在 PostgreSQL 上启用 `pg_trgm` / 建 `tsvector` 索引？若不允许则走应用层融合方案 → ✅ 允许
5. **AI 指标持久化**：TTFT/耗时等指标是否只需 Micrometer 内存指标 + Grafana，还是需要落表做历史趋势？→ ✅ 需要落表持久化
6. **实施顺序**：是否按 Batch 0 → 1 → 2 → 4 → 5 → 6 → 7 推进，Batch 3 待确认后插入？→ ✅ 可以

---

## 13. 决策记录（2026-12-25 已确认）

| # | 事项 | 结论 |
|---|---|---|
| 1 | 支付流水/退款表与 `bill.status=3` | 允许，实施 Batch 3 时执行（执行前备份） |
| 2 | MySQL 索引 | 允许，实施 Batch 1 时执行 |
| 3 | 消息队列 | 使用 Redisson 延迟队列（不引入 RabbitMQ，保留定时对账补偿） |
| 4 | PostgreSQL 混合检索 | 允许启用 `pg_trgm` / `tsvector`，实施 Batch 6 时执行 |
| 5 | AI 指标持久化 | 需要落表（`ai_consult_metric`）做历史趋势，表结构在 Batch 4 实施前评审 |
| 6 | 实施顺序 | 按 Batch 0 → 1 → 2 → 4 → 5 → 6 → 7 推进，Batch 3 按需插入 |

实施进度跟踪见：[2026-12-25-p2-p4-progress.md](./2026-12-25-p2-p4-progress.md)
