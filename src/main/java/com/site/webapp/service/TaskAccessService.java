package com.site.webapp.service;

import com.site.webapp.exception.security.UnauthorizedAccessException;
import com.site.webapp.models.Task;
import com.site.webapp.repo.TeamRepository;
import com.site.webapp.security.CustomUserDetails;
import com.site.webapp.security.SecurityPermissions;
import com.site.webapp.security.SecurityRoles;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class TaskAccessService {

    private final TeamRepository teamRepository;

    public TaskAccessService(TeamRepository teamRepository) {
        this.teamRepository = teamRepository;
    }

    public boolean isTeamMember(Long teamId, Long userId) {
        return userId != null && teamRepository.existsByIdAndMembers_Id(teamId, userId);
    }

    public void requireTeamMember(Long teamId, CustomUserDetails actor) {
        if (actor == null || !isTeamMember(teamId, actor.getId())) {
            throw new UnauthorizedAccessException("Доступ к задаче команды запрещён");
        }
    }

    public void requireRead(Task task, CustomUserDetails actor) {
        requireAccess(task, actor, SecurityPermissions.TASK_READ);
    }

    public void requireEdit(Task task, CustomUserDetails actor) {
        requireAccess(task, actor, "TASK_EDIT");
    }

    public void requireDelete(Task task, CustomUserDetails actor) {
        if (task.getTeamId() != null) {
            requireTeamMember(task.getTeamId(), actor);
        }
        requireTaskPermission(task, actor, "TASK_DELETE");
    }

    private void requireAccess(Task task, CustomUserDetails actor, String permission) {
        if (task.getTeamId() != null) {
            requireTeamMember(task.getTeamId(), actor);
        } else {
            requireTaskPermission(task, actor, permission);
        }
    }

    private void requireTaskPermission(Task task, CustomUserDetails actor, String permission) {
        if (actor == null || !hasTaskPermission(task, actor, permission)) {
            throw new UnauthorizedAccessException("У вас нет прав для выполнения этой операции над задачей");
        }
    }

    public List<Task> readableTasks(List<Task> tasks, CustomUserDetails actor) {
        if (actor == null || tasks.isEmpty()) {
            return List.of();
        }
        Set<Long> teamIds = new HashSet<>(teamRepository.findIdsByMemberId(actor.getId()));
        return tasks.stream()
                .filter(task -> task.getTeamId() != null
                        ? teamIds.contains(task.getTeamId())
                        : hasTaskPermission(task, actor, SecurityPermissions.TASK_READ))
                .toList();
    }

    private boolean hasTaskPermission(Task task, CustomUserDetails actor, String permission) {
        Long userId = actor.getId();
        return userId != null && (userId.equals(task.getOwnerId()) || userId.equals(task.getArtistId())
                || actor.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals(permission)
                        || authority.getAuthority().equals(SecurityRoles.ADMIN)));
    }
}
