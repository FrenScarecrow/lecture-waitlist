package com.lecturewaitlist.domain;

import java.time.Instant;
import java.util.List;

/**
 * 2-5 候补顺序审计响应：某讲座在 {@code at} 时点的候补队列快照。
 * {@code at} = 实际回放时点（请求缺省时取注入 {@link java.time.Clock} 的当前时刻），UTC（规则 7）。
 */
public record WaitlistOrderView(Long lectureId, Instant at, List<WaitlistOrderEntry> entries) {
}
