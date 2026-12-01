package com.easyoa.task;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.easyoa.AbstractIntegrationTest;
import com.easyoa.notification.application.NotificationScheduler;
import com.easyoa.notification.application.NotificationService;
import com.easyoa.task.repository.TaskRepository;
import com.easyoa.user.domain.SystemRole;
import com.fasterxml.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RemovedProjectMemberIntegrationTest extends AbstractIntegrationTest {
    @Autowired TaskRepository taskRepository;
    @Autowired NotificationService notificationService;
    @Autowired PlatformTransactionManager transactionManager;

    @ParameterizedTest
    @ValueSource(strings = {"PRIMARY", "DEPUTY", "COLLABORATOR"})
    void historicalResponsibilityDoesNotGrantProjectVisibility(String responsibility) throws Exception {
        var root = initializeSystemWithRoot("root");
        var owner = login("root", DEFAULT_PASSWORD);
        var member = createUser("member", DEFAULT_PASSWORD, SystemRole.MEMBER);
        var admin = createUser("admin", DEFAULT_PASSWORD, SystemRole.ADMIN);
        var memberSession = login("member", DEFAULT_PASSWORD);
        var adminSession = login("admin", DEFAULT_PASSWORD);
        Long hidden = createProjectViaApi(owner, "已失去范围", "ACTIVE", List.of(member.getId(), admin.getId()));
        Long visible = createProjectViaApi(owner, "仍有范围", "ACTIVE", List.of(member.getId()));
        Long hiddenTask = task(owner, hidden, member.getId(), root.getId(), responsibility);
        task(owner, visible, member.getId(), root.getId(), responsibility);
        task(owner, visible, member.getId(), root.getId(), responsibility);
        // 系统管理员的历史任务关系也保留，移出后仍遵循原有全局读取权限。
        task(owner, hidden, admin.getId(), root.getId(), "PRIMARY");
        mockMvc.perform(post("/api/tasks/{id}/comments", hiddenTask).session(owner).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("content", "移除前的历史提醒", "mentionUserIds", List.of(member.getId())))))
                .andExpect(status().isOk());
        Long historicalComment = data(mockMvc.perform(post("/api/tasks/{id}/comments", hiddenTask)
                .session(memberSession).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("content", "移除前留下的历史讨论")))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("id").asLong();
        assertTasks(memberSession, 3);
        mockMvc.perform(delete("/api/projects/{id}/members/{userId}", hidden, member.getId())
                .session(owner).with(csrf())).andExpect(status().isOk());
        mockMvc.perform(delete("/api/projects/{id}/members/{userId}", hidden, admin.getId())
                .session(owner).with(csrf())).andExpect(status().isOk());

        assertTasks(memberSession, 2);
        assertEmptyPageTotal(memberSession, 2);
        mockMvc.perform(get("/api/tasks/my").session(memberSession).param("keyword", "已失去范围"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0));
        mockMvc.perform(get("/api/tasks/{id}", hiddenTask).session(memberSession)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/workspace/summary").session(memberSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpis.myOpenTasks").value(2))
                .andExpect(jsonPath("$.data.kpis.dueSoonTasks").value(2))
                .andExpect(jsonPath("$.data.myTasks.length()").value(2));
        assertTasks(adminSession, 1);
        mockMvc.perform(get("/api/tasks/{id}", hiddenTask).session(adminSession)).andExpect(status().isOk());
        mockMvc.perform(get("/api/tasks/{id}", hiddenTask).session(owner)).andExpect(status().isOk());
        mockMvc.perform(put("/api/projects/{id}", hidden).session(adminSession).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("name", "不能代管"))))
                .andExpect(status().isForbidden());

        Long before = jdbcTemplate.queryForObject("select count(*) from notifications where recipient_id=?", Long.class, member.getId());
        mockMvc.perform(post("/api/tasks/{id}/comments", hiddenTask).session(owner).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("content", "移除后新增的业务内容", "parentId", historicalComment))))
                .andExpect(status().isOk());
        assertThat(jdbcTemplate.queryForObject("select count(*) from notifications where recipient_id=?", Long.class, member.getId())).isEqualTo(before);
        new TransactionTemplate(transactionManager).executeWithoutResult(tx ->
                new NotificationScheduler(taskRepository, notificationService).scanTaskDeadlines());
        assertThat(jdbcTemplate.queryForObject("select count(*) from notifications where recipient_id=? and resource_type='TASK' and resource_id=? and type in ('TASK_DUE_SOON','TASK_OVERDUE')", Long.class, member.getId(), hiddenTask)).isZero();
        // 保留旧通知记录，但列表和未读数不再返回范围外内容。
        var notifications = data(mockMvc.perform(get("/api/notifications").session(memberSession).param("size", "1"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        long count = data(mockMvc.perform(get("/api/notifications/unread-count").session(memberSession))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("count").asLong();
        assertThat(notifications.path("total").asLong()).isEqualTo(count);
        assertThat(count).isEqualTo(responsibility.equals("COLLABORATOR") ? 0 : 4);
        for (JsonNode item : notifications.path("items")) {
            assertThat(item.path("link").asText()).doesNotContain("/projects/" + hidden + "/");
        }
        assertThat(jdbcTemplate.queryForObject("select count(*) from tasks where id=?", Long.class, hiddenTask)).isEqualTo(1);
        if (responsibility.equals("COLLABORATOR")) {
            assertThat(jdbcTemplate.queryForObject("select count(*) from task_collaborators where task_id=? and user_id=?", Long.class, hiddenTask, member.getId())).isEqualTo(1);
        } else {
            String column = responsibility.equals("PRIMARY") ? "primary_assignee_id" : "deputy_assignee_id";
            assertThat(jdbcTemplate.queryForObject("select " + column + " from tasks where id=?", Long.class, hiddenTask)).isEqualTo(member.getId());
        }
        assertThat(before).isPositive();
        assertThat(jdbcTemplate.queryForObject("select count(*) from audit_logs where action='PROJECT_MEMBER_REMOVED' and resource_id=?", Long.class, hidden.toString())).isEqualTo(2);
    }

    private void assertTasks(MockHttpSession session, int total) throws Exception {
        for (String filter : List.of("ALL", "OPEN", "DUE_SOON")) {
            mockMvc.perform(get("/api/tasks/my").session(session).param("filter", filter).param("size", "1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(total));
        }
    }

    private void assertEmptyPageTotal(MockHttpSession session, int total) throws Exception {
        mockMvc.perform(get("/api/tasks/my").session(session).param("page", "99").param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(total));
    }

    private Long task(MockHttpSession owner, Long project, Long member, Long root, String role) throws Exception {
        var body = new java.util.HashMap<String, Object>();
        body.put("title", "保留历史责任");
        body.put("primaryAssigneeId", role.equals("PRIMARY") ? member : root);
        if (role.equals("DEPUTY")) body.put("deputyAssigneeId", member);
        if (role.equals("COLLABORATOR")) body.put("collaboratorUserIds", List.of(member));
        body.put("plannedEndAt", Instant.now().plusSeconds(3600).toString());
        return data(mockMvc.perform(post("/api/projects/{id}/tasks", project).session(owner).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json(body))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("id").asLong();
    }
    private JsonNode data(String response) throws Exception { return objectMapper.readTree(response).path("data"); }
}
