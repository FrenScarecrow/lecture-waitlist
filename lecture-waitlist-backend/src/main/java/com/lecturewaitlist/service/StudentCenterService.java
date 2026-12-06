package com.lecturewaitlist.service;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.MyRegistrationItem;
import com.lecturewaitlist.domain.MyWaitlistItem;
import com.lecturewaitlist.domain.NotificationListView;
import com.lecturewaitlist.domain.StudentNotificationView;
import com.lecturewaitlist.mapper.NotificationMapper;
import com.lecturewaitlist.mapper.RegistrationMapper;
import com.lecturewaitlist.mapper.WaitlistMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 0-3 学生个人中心业务层：只读聚合本人报名/候补/通知，唯一写操作是把本人通知置已读。
 * 数据范围完全由调用方传入的会话用户 id 决定（Controller 只从 {@code UserPrincipal.id()} 取值），
 * 标记已读同时匹配通知 id 与当前用户 id，未命中返回 404 且不泄露存在性。
 * 只读列表请求一般不加事务；通知列表需在同一快照内读取 items 与未读数，使用只读事务（规则 2 的只读快照例外）；
 * {@link #markRead(Long, Long)} 是写操作，落在事务内。
 */
@Service
public class StudentCenterService {

    private final RegistrationMapper registrationMapper;
    private final WaitlistMapper waitlistMapper;
    private final NotificationMapper notificationMapper;

    public StudentCenterService(RegistrationMapper registrationMapper,
                                WaitlistMapper waitlistMapper,
                                NotificationMapper notificationMapper) {
        this.registrationMapper = registrationMapper;
        this.waitlistMapper = waitlistMapper;
        this.notificationMapper = notificationMapper;
    }

    /**
     * 我的报名：按学生 id 查报名并 join 讲座展示字段，按讲座开始时间升序。
     */
    public List<MyRegistrationItem> registrations(Long studentId) {
        return registrationMapper.findByStudentId(studentId);
    }

    /**
     * 我的候补：按学生 id 查候补并 join 讲座展示字段；顺序号为读时 {@code ROW_NUMBER()} 口径。
     */
    public List<MyWaitlistItem> waitlist(Long studentId) {
        return waitlistMapper.findByStudentId(studentId);
    }

    /**
     * 通知列表：一次返回 {@code {unreadCount, items}}，items 按 {@code created_at DESC, id DESC} 倒序。
     * 两次读取置于同一只读事务，避免自动提交下 items 与 unreadCount 来自不一致的快照。
     */
    @Transactional(readOnly = true)
    public NotificationListView notifications(Long userId) {
        List<StudentNotificationView> items = notificationMapper.findByUserId(userId);
        return new NotificationListView(notificationMapper.countUnreadByUserId(userId), items);
    }

    /**
     * 标记本人通知已读：先按 {@code (id, userId)} 校验归属，未命中 404（不区分「不存在」与「属于他人」）；
     * 命中后置已读并返回最新未读数（幂等：已读行再次点击未读数不变）。
     */
    @Transactional
    public int markRead(Long notificationId, Long userId) {
        if (notificationMapper.findByIdAndUserId(notificationId, userId) == null) {
            throw new BizException("NOT_FOUND", "通知不存在", HttpStatus.NOT_FOUND);
        }
        notificationMapper.markReadByIdAndUserId(notificationId, userId);
        return notificationMapper.countUnreadByUserId(userId);
    }
}
