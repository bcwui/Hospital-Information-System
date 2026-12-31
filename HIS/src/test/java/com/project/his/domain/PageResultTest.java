package com.project.his.domain;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.project.his.domain.dto.PageQuery;
import com.project.his.domain.vo.PageResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PageResultTest {

    @Test
    void pageQuery_toPage() {
        PageQuery query = new PageQuery();
        query.setPageNum(2);
        query.setPageSize(20);

        Page<String> page = query.toPage();

        assertEquals(2, page.getCurrent());
        assertEquals(20, page.getSize());
    }

    @Test
    void pageResult_ofPage() {
        Page<String> page = new Page<>(1, 10);
        page.setTotal(25);
        page.setRecords(List.of("a", "b"));

        PageResult<String> result = PageResult.of(page);

        assertEquals(2, result.getRecords().size());
        assertEquals(25, result.getTotal());
        assertEquals(1, result.getPageNum());
        assertEquals(10, result.getPageSize());
        assertEquals(3, result.getPages());
    }

    @Test
    void pageResult_ofListCalculatesPages() {
        PageResult<String> result = PageResult.of(List.of("a"), 21, 1, 10);
        assertEquals(3, result.getPages());

        PageResult<String> nullPage = PageResult.of(null);
        assertTrue(nullPage.getRecords().isEmpty());
        assertEquals(0, nullPage.getTotal());
    }
}
