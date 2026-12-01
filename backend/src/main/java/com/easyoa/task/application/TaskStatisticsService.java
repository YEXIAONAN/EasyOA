package com.easyoa.task.application;

import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.easyoa.project.application.ProjectPermissionService;
import com.easyoa.task.dto.ProjectTaskStatistics;
import com.easyoa.task.repository.TaskStatisticsRepository;

@Service
public class TaskStatisticsService {
    private final ProjectPermissionService permissions;
    private final TaskStatisticsRepository statistics;
    public TaskStatisticsService(ProjectPermissionService permissions, TaskStatisticsRepository statistics) {
        this.permissions = permissions; this.statistics = statistics;
    }
    @Transactional(readOnly = true)
    public ProjectTaskStatistics statistics(Long projectId) {
        permissions.requireViewable(projectId);
        return statistics.aggregate(projectId, Instant.now());
    }
}
