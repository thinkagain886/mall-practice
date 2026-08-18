package com.mall.common.result;

import lombok.Getter;

import java.util.List;

@Getter
public class PageResult<T> {
    private final long total;
    private final long current;
    private final long size;
    private final List<T> records;

    public PageResult(long total, long current, long size, List<T> records) {
        this.total = total;
        this.current = current;
        this.size = size;
        this.records = records;
    }
}
