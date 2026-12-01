package com.easyoa.notification;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import com.easyoa.AbstractIntegrationTest;
import com.easyoa.notification.application.NotificationScheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 期限扫描集成测试：批量去重、项目范围收敛与已读后再次提醒。
 */
@TestPropertySource(properties = {
        "easyoa.notifications.scheduler.enabled=true",
        "easyoa.notifications.scheduler.initial-delay-ms=3600000"
})
class NotificationSchedulerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private NotificationScheduler scheduler;

    private record Fixture(Long projectId, Long memberId, Long kevinId, Long lindaId, MockHttpSession rootSession) {
    }

    private Fixture setup() throws Exception {
        initializeSystemWithRoot("root");
        MockHttpSession rootSession = login("root", DEFAULT_PASSWORD);
        Long memberId = createUserViaApi(rootSession, "member", "Member", "MEMBER", null, null);
        Long kevinId = createUserViaApi(rootSession, "kevin", "Kevin", "MEMBER", null, null);
        Long lindaId = createUserViaApi(rootSession, "linda", "Linda", "MEMBER", null, null);
        Long projectId = createProjectViaApi(rootSession, "通知调度项目", "ACTIVE",
                List.of(memberId, kevinId, lindaId));
        return new Fixture(projectId, memberId, kevinId, lindaId, rootSession);
    }

    @Test
    @DisplayName("期限扫描：主副负责人收到逾期 / 即将截止通知，未读去重，已读后可再次提醒")
    void scansDeadlinesAndDeduplicatesUnread() throws Exception {
        Fixture f = setup();
        Long overdueId = createTask(f.rootSession(), f.projectId(), "已逾期任务", f.memberId(), f.kevinId(),
                Instant.now().minus(1, ChronoUnit.DAYS));
        Long dueSoonId = createTask(f.rootSession(), f.projectId(), "即将截止任务", f.lindaId(), null,
                Instant.now().plus(2, ChronoUnit.HOURS));

        scheduler.scanTaskDeadlines();

        assertThat(notificationCount(f.memberId(), "TASK_OVERDUE", overdueId)).isEqualTo(1L);
        assertThat(notificationCount(f.kevinId(), "TASK_OVERDUE", overdueId)).isEqualTo(1L);
        assertThat(notificationCount(f.lindaId(), "TASK_DUE_SOON", dueSoonId)).isEqualTo(1L);
        assertThat(notificationCount(f.memberId(), "TASK_DUE_SOON", dueSoonId)).isZero();

        // 未读去重：再次扫描不重复发送
        scheduler.scanTaskDeadlines();
        assertThat(notificationCount(f.memberId(), "TASK_OVERDUE", overdueId)).isEqualTo(1L);

        // 已读后允许再次提醒
        jdbcTemplate.update("update notifications set read_at = now() where recipient_id = ? "
                + "and type = 'TASK_OVERDUE' and resource_type = 'TASK' and resource_id = ?",
                f.memberId(), overdueId);
        scheduler.scanTaskDeadlines();
        assertThat(notificationCount(f.memberId(), "TASK_OVERDUE", overdueId)).isEqualTo(2L);
    }

    @Test
    @DisplayName("期限扫描：已移除项目成员不再收到任务通知，仍在项目内的副负责人正常收到")
    void removedMemberIsSkipped() throws Exception {
        Fixture f = setup();
        Long taskId = createTask(f.rootSession(), f.projectId(), "成员移除后的逾期任务", f.memberId(), f.kevinId(),
                Instant.now().minus(1, ChronoUnit.DAYS));

        mockMvc.perform(delete("/api/projects/{id}/members/{userId}", f.projectId(), f.memberId())
                        .session(f.rootSession()).with(csrf()))
                .andExpect(status().isOk());

        scheduler.scanTaskDeadlines();

        assertThat(notificationCount(f.memberId(), "TASK_OVERDUE", taskId)).isZero();
        assertThat(notificationCount(f.kevinId(), "TASK_OVERDUE", taskId)).isEqualTo(1L);
    }

    private Long createTask(MockHttpSession session, Long projectId, String title, Long primaryAssigneeId,
            Long deputyAssigneeId, Instant plannedEndAt) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("title", title);
        body.put("primaryAssigneeId", primaryAssigneeId);
        if (deputyAssigneeId != null) {
            body.put("deputyAssigneeId", deputyAssigneeId);
        }
        body.put("plannedEndAt", plannedEndAt.toString());
        MvcResult result = mockMvc.perform(post("/api/projects/{id}/tasks", projectId)
                        .session(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data").path("id").asLong();
    }

    private long notificationCount(Long recipientId, String type, Long taskId) {
        Long count = jdbcTemplate.queryForObject(
                "select count(*) from notifications where recipient_id = ? and type = ? "
                        + "and resource_type = 'TASK' and resource_id = ?",
                Long.class, recipientId, type, taskId);
        return count == null ? 0 : count;
    }
}
