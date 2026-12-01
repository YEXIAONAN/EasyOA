package com.easyoa.task.repository;

import java.time.Instant;
import java.sql.Timestamp;
import java.util.EnumMap;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.easyoa.task.domain.TaskStatusType;
import com.easyoa.task.dto.ProjectTaskStatistics;

@Repository
public class TaskStatisticsRepository {
    private final JdbcTemplate jdbc;

    public TaskStatisticsRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** 调用者须先通过项目查看授权；一条 SQL、同一快照完成所有分类和分母。 */
    public ProjectTaskStatistics aggregate(Long projectId, Instant now) {
        return jdbc.queryForObject("""
                select count(*) filter (where t.assignment_state='ACTIVE') as total,
                  count(*) filter (where t.assignment_state='PENDING_ASSIGNMENT') as pending,
                  count(*) filter (where t.assignment_state='ACTIVE' and s.system_type='TODO') as todo,
                  count(*) filter (where t.assignment_state='ACTIVE' and s.system_type='ACTIVE') as active,
                  count(*) filter (where t.assignment_state='ACTIVE' and s.system_type='REVIEW') as review,
                  count(*) filter (where t.assignment_state='ACTIVE' and s.system_type='DONE') as done,
                  count(*) filter (where t.assignment_state='ACTIVE' and s.system_type='CLOSED') as closed,
                  count(*) filter (where t.assignment_state='ACTIVE' and s.system_type not in ('DONE','CLOSED')
                      and t.planned_end_at < ?) as overdue,
                  count(*) filter (where t.assignment_state='ACTIVE' and s.system_type not in ('DONE','CLOSED')
                      and exists (select 1 from task_dependencies d join tasks predecessor on predecessor.id=d.depends_on_task_id
                          join task_statuses ps on ps.id=predecessor.status_id
                          where d.task_id=t.id and ps.system_type not in ('DONE','CLOSED'))) as blocked
                from tasks t join task_statuses s on s.id=t.status_id
                where t.project_id=? and t.parent_task_id is null and t.assignment_state<>'REJECTED'
                """, (rs, row) -> {
            var counts = new EnumMap<TaskStatusType, Long>(TaskStatusType.class);
            for (var type : TaskStatusType.values()) counts.put(type, rs.getLong(type.name().toLowerCase(java.util.Locale.ROOT)));
            long total = rs.getLong("total");
            long finished = counts.get(TaskStatusType.DONE) + counts.get(TaskStatusType.CLOSED);
            return new ProjectTaskStatistics(total, counts, rs.getLong("overdue"), rs.getLong("blocked"),
                    rs.getLong("pending"), total == 0 ? 0 : (int) Math.round(finished * 100.0 / total));
        }, Timestamp.from(now), projectId);
    }
}
