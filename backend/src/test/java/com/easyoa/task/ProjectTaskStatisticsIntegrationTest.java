package com.easyoa.task;

import java.util.List;
import java.util.Map;
import com.easyoa.AbstractIntegrationTest;
import com.easyoa.user.domain.SystemRole;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.http.MediaType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ProjectTaskStatisticsIntegrationTest extends AbstractIntegrationTest {
    @Test void aggregatesBeyondFirstHundredWithExplicitTaskSemanticsAndScope() throws Exception {
        var root = initializeSystemWithRoot("root");
        var owner = login("root", DEFAULT_PASSWORD);
        var member = createUser("member", DEFAULT_PASSWORD, SystemRole.MEMBER);
        createUser("admin", DEFAULT_PASSWORD, SystemRole.ADMIN);
        createUser("outsider", DEFAULT_PASSWORD, SystemRole.MEMBER);
        var project = createProjectViaApi(owner, "全量统计", "ACTIVE", List.of(member.getId()));
        // 通过真实任务入口初始化默认状态。
        mockMvc.perform(post("/api/projects/{id}/tasks", project).session(owner).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("title", "首条任务", "primaryAssigneeId", root.getId()))))
                .andExpect(status().isOk());
        jdbcTemplate.update("insert into task_statuses(project_id,name,system_type,sort_order) values (?,'已关闭','CLOSED',4)", project);
        Long todo = jdbcTemplate.queryForObject("select id from task_statuses where project_id=? and system_type='TODO'", Long.class, project);
        for (String type : List.of("TODO", "ACTIVE", "REVIEW", "DONE", "CLOSED")) {
            int count = switch (type) { case "TODO" -> 29; case "ACTIVE", "DONE" -> 30; case "REVIEW" -> 20; default -> 10; };
            jdbcTemplate.update("insert into tasks(project_id,status_id,title,primary_assignee_id,planned_end_at) select ?,s.id,'全量任务-'||g,?,now()-interval '1 day' from task_statuses s cross join generate_series(1,?) g where s.project_id=? and s.system_type=?",
                    project, root.getId(), count, project, type);
        }
        Long parent = jdbcTemplate.queryForObject("select min(id) from tasks where project_id=?", Long.class, project);
        jdbcTemplate.update("insert into tasks(project_id,status_id,title,primary_assignee_id,parent_task_id) select ?,?,'子任务-'||g,?,? from generate_series(1,5) g", project, todo, root.getId(), parent);
        jdbcTemplate.update("insert into tasks(project_id,status_id,title,primary_assignee_id,assignment_state) values (?,?,'待派发',?,'PENDING_ASSIGNMENT'), (?,?,'被驳回',?,'REJECTED')", project, todo, root.getId(), project, todo, root.getId());
        Long other = jdbcTemplate.queryForObject("select max(id) from tasks where project_id=? and status_id=? and assignment_state='ACTIVE' and parent_task_id is null", Long.class, project, todo);
        jdbcTemplate.update("insert into task_dependencies(project_id,task_id,depends_on_task_id) values (?,?,?)", project, parent, other);
        for (var session : List.of(owner, login("member", DEFAULT_PASSWORD), login("admin", DEFAULT_PASSWORD))) {
            assertStats(session, project);
        }
        mockMvc.perform(get("/api/projects/{id}/tasks/statistics", project).session(login("outsider", DEFAULT_PASSWORD))).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/projects/{id}/tasks/statistics", project)).andExpect(status().isUnauthorized());
    }

    @Test void emptyProjectReturnsZerosRatherThanNullOrNaN() throws Exception {
        initializeSystemWithRoot("root"); var owner = login("root", DEFAULT_PASSWORD);
        Long project = createProjectViaApi(owner, "空项目", "ACTIVE", null);
        mockMvc.perform(get("/api/projects/{id}/tasks/statistics", project).session(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.completedRatio").value(0)).andExpect(jsonPath("$.data.byType.DONE").value(0))
                .andExpect(jsonPath("$.data.pendingAssignment").value(0));
    }
    private void assertStats(MockHttpSession session, Long project) throws Exception {
        mockMvc.perform(get("/api/projects/{id}/tasks/statistics", project).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(120)).andExpect(jsonPath("$.data.byType.TODO").value(30))
                .andExpect(jsonPath("$.data.byType.ACTIVE").value(30)).andExpect(jsonPath("$.data.byType.REVIEW").value(20))
                .andExpect(jsonPath("$.data.byType.DONE").value(30)).andExpect(jsonPath("$.data.byType.CLOSED").value(10))
                .andExpect(jsonPath("$.data.completedRatio").value(33)).andExpect(jsonPath("$.data.pendingAssignment").value(1))
                .andExpect(jsonPath("$.data.overdue").value(79)).andExpect(jsonPath("$.data.blocked").value(1));
    }
}
