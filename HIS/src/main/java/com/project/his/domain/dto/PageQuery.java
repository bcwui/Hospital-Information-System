package com.project.his.domain.dto;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

/**
 * 通用分页查询参数
 */
@Data
public class PageQuery {

    /**
     * 页码（从 1 开始）
     */
    @Min(value = 1, message = "页码最小为1")
    private long pageNum = 1;

    /**
     * 每页条数
     */
    @Min(value = 1, message = "每页条数最小为1")
    @Max(value = 100, message = "每页条数最大为100")
    private long pageSize = 10;

    /**
     * 转换为 MyBatis-Plus 分页对象（对非法分页参数做兜底收敛）
     */
    public <T> Page<T> toPage() {
        long safePageNum = Math.max(pageNum, 1);
        long safePageSize = Math.min(Math.max(pageSize, 1), 100);
        return new Page<>(safePageNum, safePageSize);
    }
}
