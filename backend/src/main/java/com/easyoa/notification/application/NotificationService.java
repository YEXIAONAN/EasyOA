package com.easyoa.notification.application;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.easyoa.common.exception.ApiException;
import com.easyoa.common.response.PageResponse;
import com.easyoa.common.security.SecurityUser;
import com.easyoa.notification.domain.Notification;
import com.easyoa.notification.domain.NotificationType;
import com.easyoa.notification.dto.NotificationView;
import com.easyoa.notification.repository.NotificationRepository;
import com.easyoa.project.repository.ProjectMemberRepository;
import com.easyoa.task.application.TaskPermissionService;
import com.easyoa.task.domain.Task;
import com.easyoa.user.application.UserService;
import com.easyoa.user.domain.User;

/**
 * 通知中心服务。
 *
 * <p>业务通知与安全审计分离：这里只承载任务 / 审批 / 评论 / 项目事件；
 * 通知不支持跨用户读取（只能看自己的）。
 */
@Service
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final ProjectMemberRepository projectMemberRepository;
    private final TaskPermissionService permissionService;
    private final UserService userService;

    public NotificationService(NotificationRepository notificationRepository,
            ProjectMemberRepository projectMemberRepository, TaskPermissionService permissionService,
            UserService userService) {
        this.notificationRepository = notificationRepository;
        this.projectMemberRepository = projectMemberRepository;
        this.permissionService = permissionService;
        this.userService = userService;
    }

    /**
     * 发送通知（收件人 == 触发者时自动跳过，避免给自己发通知）。
     */
    @Transactional
    public boolean notify(Long recipientId, NotificationType type, String title, String body, String link,
            String resourceType, Long resourceId, Long actorId) {
        if (recipientId == null || recipientId.equals(actorId)) {
            return false;
        }
        var recipient = userService.getById(recipientId);
        if (!recipient.isActive()) return false;
        if (resourceType != null && List.of("TASK", "COMMENT", "PROJECT").contains(resourceType)
                && !recipient.getSystemRole().isAdminLike()
                && !notificationRepository.canReceiveProjectNotification(recipientId, resourceType, resourceId)) {
            return false;
        }
        notificationRepository.save(new Notification(
                recipient, type, title, body, link, resourceType, resourceId,
                actorId == null ? null : userService.getById(actorId)));
        return true;
    }

    /** 批量通知（自行去重，自动跳过触发者）。 */
    @Transactional
    public void notifyAll(List<Long> recipientIds, NotificationType type, String title, String body, String link,
            String resourceType, Long resourceId, Long actorId) {
        for (Long recipientId : recipientIds.stream().distinct().toList()) {
            notify(recipientId, type, title, body, link, resourceType, resourceId, actorId);
        }
    }

    /** 期限扫描批量候选：收件人与任务均已加载，避免逐条查询。 */
    public record TaskDeadlineCandidate(User recipient, Task task, String title, String body, String link) {
    }

    /**
     * 批量发送任务期限通知：一次去重、一次项目范围校验后统一保存。
     *
     * <p>项目范围规则与 {@link #notify} 一致：管理员放行，其他收件人必须仍在任务所属项目。
     */
    @Transactional
    public int notifyTaskDeadlineBatch(NotificationType type, List<TaskDeadlineCandidate> candidates) {
        if (candidates.isEmpty()) {
            return 0;
        }
        List<TaskDeadlineCandidate> eligible = candidates.stream()
                .filter(candidate -> candidate.recipient() != null && candidate.recipient().isActive())
                .toList();
        if (eligible.isEmpty()) {
            return 0;
        }

        List<Long> recipientIds = eligible.stream()
                .map(candidate -> candidate.recipient().getId()).distinct().toList();
        List<Long> resourceIds = eligible.stream()
                .map(candidate -> candidate.task().getId()).distinct().toList();
        List<Long> projectIds = eligible.stream()
                .map(candidate -> candidate.task().getProject().getId()).distinct().toList();

        Set<String> unread = notificationRepository.findUnreadTaskNotifications(recipientIds, type, resourceIds)
                .stream()
                .map(notification -> notification.getRecipient().getId() + ":" + notification.getResourceId())
                .collect(Collectors.toSet());
        Set<String> currentMembers = projectMemberRepository.findMemberships(recipientIds, projectIds).stream()
                .map(member -> member.getUser().getId() + ":" + member.getProject().getId())
                .collect(Collectors.toSet());

        List<Notification> pending = new ArrayList<>();
        for (TaskDeadlineCandidate candidate : eligible) {
            Long recipientId = candidate.recipient().getId();
            Long taskId = candidate.task().getId();
            String unreadKey = recipientId + ":" + taskId;
            if (unread.contains(unreadKey)) {
                continue;
            }
            if (!candidate.recipient().getSystemRole().isAdminLike()
                    && !currentMembers.contains(recipientId + ":" + candidate.task().getProject().getId())) {
                continue;
            }
            unread.add(unreadKey);
            pending.add(new Notification(candidate.recipient(), type, candidate.title(), candidate.body(),
                    candidate.link(), "TASK", taskId, null));
        }
        notificationRepository.saveAll(pending);
        return pending.size();
    }

    @Transactional(readOnly = true)
    public PageResponse<NotificationView> list(Long userId, boolean unreadOnly, int page, int size) {
        SecurityUser actor = permissionService.requireAuthenticated();
        if (!actor.id().equals(userId)) {
            throw ApiException.forbidden("只能查看自己的通知");
        }
        Page<Notification> result = notificationRepository.search(userId, unreadOnly, actor.systemRole().isAdminLike(),
                PageRequest.of(Math.max(page, 1) - 1, Math.max(size, 1)));
        return PageResponse.from(result, NotificationView::from);
    }

    @Transactional(readOnly = true)
    public long unreadCount(Long userId) {
        SecurityUser actor = permissionService.requireAuthenticated();
        if (!actor.id().equals(userId)) {
            throw ApiException.forbidden("只能查看自己的通知");
        }
        return notificationRepository.countVisibleUnread(userId, actor.systemRole().isAdminLike());
    }

    @Transactional
    public void markRead(Long userId, Long notificationId) {
        Notification notification = notificationRepository.findByIdAndRecipientId(notificationId, userId)
                .orElseThrow(() -> ApiException.notFound("通知不存在或无权访问"));
        if (!notification.isRead()) {
            notification.markRead(Instant.now());
            notificationRepository.save(notification);
        }
    }

    @Transactional
    public void markAllRead(Long userId) {
        notificationRepository.markAllRead(userId, Instant.now());
    }
}
