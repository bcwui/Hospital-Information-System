-- =====================================================================
-- Batch 1（D4）MySQL 索引优化脚本
-- 目标库：hospital（MySQL 8.x）
-- 生成日期：2026-12-25
-- 说明：
--   1. 仅新增二级索引，不修改表结构与数据；执行前请备份。
--   2. 执行前请先用 SHOW INDEX FROM <table> 确认目标索引名不存在。
--   3. 已存在可覆盖索引的项已剔除：
--        - appointment(schedule_id) 已有 idx_appointment_schedule_id
--        - schedule(doctor_id, schedule_date, time_slot) 已有唯一索引
--        - prescription(patient_id) 已有 idx_prescription_patient_id
-- =====================================================================

USE `hospital`;

-- 预约：患者预约列表/重复预约校验（patient_id + status），按日期统计（appointment_date + status）
ALTER TABLE `appointment`
    ADD INDEX `idx_appointment_patient_status` (`patient_id`, `status`),
    ADD INDEX `idx_appointment_date_status` (`appointment_date`, `status`);

-- 账单：患者账单筛选（patient_id + status），收入趋势与状态筛选（status + pay_time 范围查询）
ALTER TABLE `bill`
    ADD INDEX `idx_bill_patient_status` (`patient_id`, `status`),
    ADD INDEX `idx_bill_status_paytime` (`status`, `pay_time`);

-- 通知：未读数量/已读标记（user_id + is_read）
ALTER TABLE `notification`
    ADD INDEX `idx_notification_user_read` (`user_id`, `is_read`);

-- 统计查询补充：今日新增患者（patient.create_time）、今日 AI 会话（ai_consult_record.create_time）
ALTER TABLE `patient`
    ADD INDEX `idx_patient_create_time` (`create_time`);

ALTER TABLE `ai_consult_record`
    ADD INDEX `idx_ai_consult_create_time` (`create_time`);

-- =====================================================================
-- 执行后验证（示例，按实际数据量观察执行计划）：
-- EXPLAIN SELECT * FROM appointment WHERE patient_id = 1 AND status = 0;
-- EXPLAIN SELECT COUNT(*) FROM appointment WHERE appointment_date = CURDATE() AND status = 0;
-- EXPLAIN SELECT COALESCE(SUM(total_amount), 0) FROM bill
--   WHERE status = 2 AND pay_time >= '2026-12-25 00:00:00' AND pay_time < '2026-12-26 00:00:00';
-- EXPLAIN SELECT COUNT(*) FROM notification WHERE user_id = 1 AND is_read = 0;
-- =====================================================================
