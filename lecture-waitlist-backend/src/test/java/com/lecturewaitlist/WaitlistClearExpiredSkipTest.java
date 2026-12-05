package com.lecturewaitlist;

import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.WaitlistEntry;
import com.lecturewaitlist.mapper.AuditLogMapper;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.mapper.NotificationMapper;
import com.lecturewaitlist.mapper.RegistrationMapper;
import com.lecturewaitlist.mapper.UserMapper;
import com.lecturewaitlist.mapper.WaitlistMapper;
import com.lecturewaitlist.service.LectureService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 2-4 {@code clearExpiredWaitlist} 跳过分支（纯 Mockito 单元测试，不加载 Spring 上下文）。
 * 覆盖：讲座不存在、now 未严格过截止、候补为空、DELETE 影响 0 行——均返回 false 且不写通知/审计。
 */
class WaitlistClearExpiredSkipTest {

    private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");
    private static final long LECTURE_ID = 7L;

    @Test
    void missingLectureSkipsWithoutTouchingWaitlistOrWritingRows() {
        LectureMapper lectureMapper = mock(LectureMapper.class);
        WaitlistMapper waitlistMapper = mock(WaitlistMapper.class);
        NotificationMapper notificationMapper = mock(NotificationMapper.class);
        AuditLogMapper auditLogMapper = mock(AuditLogMapper.class);
        when(lectureMapper.lockLectureById(LECTURE_ID)).thenReturn(null);

        assertFalse(service(lectureMapper, waitlistMapper, notificationMapper, auditLogMapper)
                .clearExpiredWaitlist(LECTURE_ID));

        verifyNoInteractions(waitlistMapper);
        verify(notificationMapper, never()).insert(any());
        verify(auditLogMapper, never()).insert(any());
    }

    @Test
    void notYetExpiredLectureSkipsWithoutDeletingOrWriting() {
        LectureMapper lectureMapper = mock(LectureMapper.class);
        WaitlistMapper waitlistMapper = mock(WaitlistMapper.class);
        NotificationMapper notificationMapper = mock(NotificationMapper.class);
        AuditLogMapper auditLogMapper = mock(AuditLogMapper.class);
        // now == reg_deadline：严格 < now 的扫描条件不认为过截止，锁后校验同样跳过。
        when(lectureMapper.lockLectureById(LECTURE_ID)).thenReturn(lecture(NOW));

        assertFalse(service(lectureMapper, waitlistMapper, notificationMapper, auditLogMapper)
                .clearExpiredWaitlist(LECTURE_ID));

        verifyNoInteractions(waitlistMapper);
        verify(notificationMapper, never()).insert(any());
        verify(auditLogMapper, never()).insert(any());
    }

    @Test
    void emptyWaitlistSkipsWithoutDeleteOrWrites() {
        LectureMapper lectureMapper = mock(LectureMapper.class);
        WaitlistMapper waitlistMapper = mock(WaitlistMapper.class);
        NotificationMapper notificationMapper = mock(NotificationMapper.class);
        AuditLogMapper auditLogMapper = mock(AuditLogMapper.class);
        when(lectureMapper.lockLectureById(LECTURE_ID)).thenReturn(expiredLecture());
        when(waitlistMapper.findByLectureOrdered(LECTURE_ID)).thenReturn(List.of());

        assertFalse(service(lectureMapper, waitlistMapper, notificationMapper, auditLogMapper)
                .clearExpiredWaitlist(LECTURE_ID));

        verify(waitlistMapper, never()).deleteByLecture(any());
        verify(notificationMapper, never()).insert(any());
        verify(auditLogMapper, never()).insert(any());
    }

    @Test
    void zeroDeletedRowsSkipsWithoutWritingNotificationsOrAudits() {
        LectureMapper lectureMapper = mock(LectureMapper.class);
        WaitlistMapper waitlistMapper = mock(WaitlistMapper.class);
        NotificationMapper notificationMapper = mock(NotificationMapper.class);
        AuditLogMapper auditLogMapper = mock(AuditLogMapper.class);
        when(lectureMapper.lockLectureById(LECTURE_ID)).thenReturn(expiredLecture());
        when(waitlistMapper.findByLectureOrdered(LECTURE_ID)).thenReturn(List.of(entry()));
        when(waitlistMapper.deleteByLecture(LECTURE_ID)).thenReturn(0);

        assertFalse(service(lectureMapper, waitlistMapper, notificationMapper, auditLogMapper)
                .clearExpiredWaitlist(LECTURE_ID));

        verify(waitlistMapper).deleteByLecture(LECTURE_ID);
        verify(notificationMapper, never()).insert(any());
        verify(auditLogMapper, never()).insert(any());
    }

    private LectureService service(LectureMapper lectureMapper, WaitlistMapper waitlistMapper,
                                   NotificationMapper notificationMapper, AuditLogMapper auditLogMapper) {
        return new LectureService(lectureMapper, mock(RegistrationMapper.class), waitlistMapper,
                notificationMapper, mock(UserMapper.class), auditLogMapper,
                new ObjectMapper(), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private Lecture expiredLecture() {
        return lecture(NOW.minusSeconds(1));
    }

    private Lecture lecture(Instant regDeadline) {
        Lecture lecture = new Lecture();
        lecture.setId(LECTURE_ID);
        lecture.setTitle("过期讲座");
        lecture.setRegOpenAt(NOW.minusSeconds(3600));
        lecture.setRegDeadline(regDeadline);
        return lecture;
    }

    private WaitlistEntry entry() {
        WaitlistEntry entry = new WaitlistEntry();
        entry.setId(11L);
        entry.setLectureId(LECTURE_ID);
        entry.setStudentId(101L);
        entry.setCohort("normal");
        entry.setSortTs(NOW.minusSeconds(600));
        entry.setJoinedAt(NOW.minusSeconds(600));
        return entry;
    }
}
