package com.lecturewaitlist;

import com.lecturewaitlist.domain.AdminLectureOverviewItem;
import com.lecturewaitlist.domain.AdminLectureOverviewRow;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.service.AdminLectureOverviewService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 4-1 管理端讲座总览服务测试（纯 Mockito 单元测试，不加载 Spring 上下文）。
 * 覆盖：三态边界（{@code now} 早于/等于 startAt、区间内、等于 endAt）、含已结束讲座、
 * 计数映射、空列表；排序由 SQL 保证（见 {@code LectureMapperTest#findAllWithCounts…}），
 * 本测试断言 service 不重排、不过滤。
 */
class AdminLectureOverviewServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");
    private static final Instant START = Instant.parse("2026-12-05T08:00:00Z");
    private static final Instant END = Instant.parse("2026-12-05T10:00:00Z");

    @Test
    void statusIsPublishedBeforeStart() {
        AdminLectureOverviewItem item = single(clockAt(Instant.parse("2026-12-05T07:59:59Z")));

        assertEquals("已发布", item.status());
    }

    @Test
    void statusIsStartedExactlyAtStart() {
        AdminLectureOverviewItem item = single(clockAt(START));

        assertEquals("已开始", item.status());
    }

    @Test
    void statusIsStartedInsideWindow() {
        AdminLectureOverviewItem item = single(clockAt(Instant.parse("2026-12-05T09:00:00Z")));

        assertEquals("已开始", item.status());
    }

    @Test
    void statusIsEndedExactlyAtEnd() {
        AdminLectureOverviewItem item = single(clockAt(END));

        assertEquals("已结束", item.status());
    }

    @Test
    void listIncludesEndedLecturesInMapperOrder() {
        AdminLectureOverviewRow ended = row(3L, "已结束讲座",
                Instant.parse("2026-11-01T08:00:00Z"), Instant.parse("2026-11-01T10:00:00Z"), 10, 0, 0);
        AdminLectureOverviewRow started = row(2L, "已开始讲座",
                Instant.parse("2026-12-01T07:00:00Z"), Instant.parse("2026-12-01T09:00:00Z"), 20, 1, 0);
        AdminLectureOverviewRow published = row(1L, "已发布讲座", START, END, 30, 0, 0);
        LectureMapper lectureMapper = mock(LectureMapper.class);
        when(lectureMapper.findAllWithCounts()).thenReturn(List.of(ended, started, published));

        List<AdminLectureOverviewItem> items = service(lectureMapper, clockAt(NOW)).list();

        // 全部返回（含已结束），保持 Mapper（SQL ORDER BY start_at DESC, id DESC）给出的顺序。
        assertEquals(List.of(3L, 2L, 1L), items.stream().map(AdminLectureOverviewItem::id).toList());
        assertEquals(List.of("已结束", "已开始", "已发布"),
                items.stream().map(AdminLectureOverviewItem::status).toList());
    }

    @Test
    void countsAreMappedFromRow() {
        AdminLectureOverviewRow withCounts = row(1L, "满员讲座", START, END, 2, 2, 3);
        AdminLectureOverviewRow withoutCounts = row(2L, "空讲座", START, END, 10, 0, 0);
        LectureMapper lectureMapper = mock(LectureMapper.class);
        when(lectureMapper.findAllWithCounts()).thenReturn(List.of(withCounts, withoutCounts));

        List<AdminLectureOverviewItem> items = service(lectureMapper, clockAt(NOW)).list();

        assertEquals(2, items.get(0).registeredCount());
        assertEquals(3, items.get(0).waitlistedCount());
        assertEquals(0, items.get(1).registeredCount());
        assertEquals(0, items.get(1).waitlistedCount());
    }

    @Test
    void mapsAllFields() {
        LectureMapper lectureMapper = mock(LectureMapper.class);
        when(lectureMapper.findAllWithCounts())
                .thenReturn(List.of(row(9L, "数据库原理", START, END, 120, 5, 1)));

        AdminLectureOverviewItem item = service(lectureMapper, clockAt(NOW)).list().get(0);

        assertEquals(9L, item.id());
        assertEquals("数据库原理", item.title());
        assertEquals(START, item.startAt());
        assertEquals(END, item.endAt());
        assertEquals(120, item.capacity());
        assertEquals("已发布", item.status());
        assertEquals(5, item.registeredCount());
        assertEquals(1, item.waitlistedCount());
    }

    @Test
    void emptyListWhenNoLectures() {
        LectureMapper lectureMapper = mock(LectureMapper.class);
        when(lectureMapper.findAllWithCounts()).thenReturn(List.of());

        assertTrue(service(lectureMapper, clockAt(NOW)).list().isEmpty());
    }

    private static AdminLectureOverviewItem single(Clock clock) {
        LectureMapper lectureMapper = mock(LectureMapper.class);
        when(lectureMapper.findAllWithCounts()).thenReturn(List.of(row(1L, "讲座", START, END, 10, 0, 0)));
        return service(lectureMapper, clock).list().get(0);
    }

    private static AdminLectureOverviewService service(LectureMapper lectureMapper, Clock clock) {
        return new AdminLectureOverviewService(lectureMapper, clock);
    }

    private static Clock clockAt(Instant instant) {
        return Clock.fixed(instant, ZoneOffset.UTC);
    }

    private static AdminLectureOverviewRow row(Long id, String title, Instant startAt, Instant endAt,
                                               int capacity, int registeredCount, int waitlistedCount) {
        AdminLectureOverviewRow row = new AdminLectureOverviewRow();
        row.setId(id);
        row.setTitle(title);
        row.setStartAt(startAt);
        row.setEndAt(endAt);
        row.setCapacity(capacity);
        row.setRegisteredCount(registeredCount);
        row.setWaitlistedCount(waitlistedCount);
        return row;
    }
}
