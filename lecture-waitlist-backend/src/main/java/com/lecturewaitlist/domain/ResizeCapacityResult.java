package com.lecturewaitlist.domain;

/**
 * 3-1 容量调整结果：返回调整后的容量与锁内派生的报名/候补计数（规则 6，不落冗余计数列）。
 * {@code promotedCount} = 扩容按候补顺序补入人数；{@code movedCount} = 缩容移入候补队列的人数。
 */
public record ResizeCapacityResult(
        Long lectureId,
        int previousCapacity,
        int capacity,
        int registeredCount,
        int waitlistedCount,
        int promotedCount,
        int movedCount) {
}
