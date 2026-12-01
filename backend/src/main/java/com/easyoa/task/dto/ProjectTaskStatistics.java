package com.easyoa.task.dto;

import java.util.Map;
import com.easyoa.task.domain.TaskStatusType;

/** 已生效顶层任务的全量统计；待派发单列，子任务与驳回派发不计入分母。 */
public record ProjectTaskStatistics(long total, Map<TaskStatusType, Long> byType,
        long overdue, long blocked, long pendingAssignment, int completedRatio) {}
