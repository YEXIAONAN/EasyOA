package com.easyoa.notification.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.easyoa.notification.domain.Notification;
import com.easyoa.notification.domain.NotificationType;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    // 列表、分页 count 与未读数共用同一谓词；历史通知保留，但随当前项目权限收敛。
    String VISIBLE = """
              and (:scopeAll = true or n.resourceType is null
                or n.resourceType not in ('PROJECT', 'TASK', 'COMMENT')
                or (n.resourceType = 'PROJECT' and exists (select m.id from ProjectMember m
                    where m.project.id = n.resourceId and m.user.id = :recipientId))
                or (n.resourceType = 'TASK' and exists (select t.id from Task t
                    where t.id = n.resourceId and exists (select m.id from ProjectMember m
                        where m.project = t.project and m.user.id = :recipientId)))
                or (n.resourceType = 'COMMENT' and exists (select c.id from Comment c
                    where c.id = n.resourceId and exists (select m.id from ProjectMember m
                        where m.project = c.task.project and m.user.id = :recipientId))))
            """;

    @Query(value = """
            select n from Notification n
            left join fetch n.actor
            where n.recipient.id = :recipientId
              and (:unreadOnly = false or n.readAt is null)
            """ + VISIBLE + " order by n.createdAt desc, n.id desc",
            countQuery = """
            select count(n) from Notification n
            where n.recipient.id = :recipientId
              and (:unreadOnly = false or n.readAt is null)
            """ + VISIBLE)
    Page<Notification> search(@Param("recipientId") Long recipientId, @Param("unreadOnly") boolean unreadOnly,
            @Param("scopeAll") boolean scopeAll,
            Pageable pageable);

    @Query("select count(n) from Notification n where n.recipient.id = :recipientId and n.readAt is null " + VISIBLE)
    long countVisibleUnread(@Param("recipientId") Long recipientId, @Param("scopeAll") boolean scopeAll);

    /** 发信时再校验收件人的当前项目范围，包括回复已移除成员的旧评论。 */
    @Query(value = """
            select exists (select 1 from project_members m where m.user_id = :recipientId
                and m.project_id = case :resourceType
                    when 'PROJECT' then :resourceId
                    when 'TASK' then (select project_id from tasks where id = :resourceId)
                    when 'COMMENT' then (select t.project_id from comments c join tasks t on t.id=c.task_id
                                         where c.id = :resourceId)
                    end)
            """, nativeQuery = true)
    boolean canReceiveProjectNotification(@Param("recipientId") Long recipientId,
            @Param("resourceType") String resourceType, @Param("resourceId") Long resourceId);

    Optional<Notification> findByIdAndRecipientId(Long id, Long recipientId);

    @Modifying
    @Query("""
            update Notification n set n.readAt = :now
            where n.recipient.id = :recipientId and n.readAt is null
            """)
    int markAllRead(@Param("recipientId") Long recipientId, @Param("now") java.time.Instant now);

    /** 批量去重：返回指定收件人、类型与任务范围内仍存在未读通知的记录。 */
    @Query("""
            select n from Notification n
            where n.recipient.id in :recipientIds
              and n.type = :type
              and n.resourceType = 'TASK'
              and n.readAt is null
              and n.resourceId in :resourceIds
            """)
    List<Notification> findUnreadTaskNotifications(@Param("recipientIds") Collection<Long> recipientIds,
            @Param("type") NotificationType type, @Param("resourceIds") Collection<Long> resourceIds);
}
