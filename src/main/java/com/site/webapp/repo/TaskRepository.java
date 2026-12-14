package com.site.webapp.repo;

import com.site.webapp.models.Tag;
import com.site.webapp.models.Task;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.*;
import java.util.Optional;

public interface TaskRepository extends JpaRepository<Task, Long> {

    List<Task> findAll(Sort sort);
    List<Task> findByArtistId(Long artistId, Sort sort);

    List<Task> findByTitleContainingIgnoreCaseOrCommentContainingIgnoreCase(String title, String comment);
    List<Task> findByArtistIdAndTitleContainingIgnoreCaseOrArtistIdAndCommentContainingIgnoreCase(Long artistId, String title, Long artistId2, String comment);

    List<Task> findAllByDeadlineBetween(LocalDateTime now, LocalDateTime twoHoursLater);
    List<Task> findAllByDeadlineBetweenAndStatusNotIn(LocalDateTime start, LocalDateTime end,
                                                     Collection<Task.TaskStatus> statuses);
    List<Task> findAllByArtistIdAndDeadlineBetween(Long artistId,LocalDateTime start,LocalDateTime end);

    List<Task> findAllByOwnerIdAndDeletedFalse(Long ownerId);
    @Query(value = "SELECT * FROM tasks WHERE owner_id = :ownerId AND deleted = true ORDER BY deleted_at DESC",
            nativeQuery = true)
    List<Task> findAllByOwnerIdAndDeletedTrue(@Param("ownerId") Long ownerId);

    @Query(value = "SELECT * FROM tasks WHERE id = :id AND owner_id = :ownerId AND deleted = true FOR UPDATE",
            nativeQuery = true)
    Optional<Task> findByIdAndOwnerIdAndDeletedTrue(@Param("id") Long id, @Param("ownerId") Long ownerId);

    @Query(value = "SELECT * FROM tasks WHERE id = :id AND deleted = true FOR UPDATE", nativeQuery = true)
    Optional<Task> findByIdAndDeletedTrue(@Param("id") Long id);

    @Modifying
    @Query(value = "DELETE FROM user_favourite_tasks WHERE task_id = :taskId", nativeQuery = true)
    void removeFromFavorites(@Param("taskId") Long taskId);

    @Modifying
    @Query(value = "DELETE FROM task_tags WHERE task_id = :taskId", nativeQuery = true)
    void removeTagLinks(@Param("taskId") Long taskId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "DELETE FROM tasks WHERE id = :id AND deleted = true AND version = :version", nativeQuery = true)
    int deleteFromTrash(@Param("id") Long id, @Param("version") Long version);

    long countByArtistIdAndStatusNotIn(Long artistId, Collection<Task.TaskStatus> statuses);

    // === Stage 2: Statistics repository methods ===

    String OWNER_TEAM_ACCESS = " AND (tasks.team_id IS NULL OR EXISTS (SELECT 1 FROM team_members member " +
            "WHERE member.team_id = tasks.team_id AND member.user_id = :ownerId))";

    @Query("""
            select count(task) from Task task
            where task.ownerId = :ownerId and task.status = :status and task.deleted = false
              and (task.teamId is null or task.teamId in
                   (select team.id from Team team join team.members member where member.id = :ownerId))
            """)
    long countByOwnerIdAndStatusAndDeletedFalse(Long ownerId, Task.TaskStatus status);

    List<Task> findByOwnerIdAndStatusAndDeletedFalseAndCompletedAtIsNotNullOrderByCompletedAtAsc(Long ownerId, Task.TaskStatus status);

    @Query(nativeQuery = true, value = "SELECT * FROM tasks WHERE owner_id = :ownerId AND status = :status AND deleted = false AND completed_at IS NOT NULL"
            + OWNER_TEAM_ACCESS + " ORDER BY (completed_at - created_at) ASC LIMIT 1")
    Task findFastestCompletedTaskByOwnerIdAndStatus(@Param("ownerId") Long ownerId, @Param("status") String status);

    default Task findFastestCompletedTaskByOwnerIdAndStatus(Long ownerId, Task.TaskStatus status) {
        return findFastestCompletedTaskByOwnerIdAndStatus(ownerId, status.name());
    }

    @Query(nativeQuery = true, value = "SELECT * FROM tasks WHERE owner_id = :ownerId AND status = :status AND deleted = false AND completed_at IS NOT NULL AND completed_at >= :start AND completed_at < :end")
    List<Task> findCompletedByOwnerIdAndStatusAndPeriod(@Param("ownerId") Long ownerId, @Param("status") String status, @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    default List<Task> findCompletedByOwnerIdAndStatusAndPeriod(Long ownerId, Task.TaskStatus status, LocalDateTime start, LocalDateTime end) {
        return findCompletedByOwnerIdAndStatusAndPeriod(ownerId, status.name(), start, end);
    }

    @Query(nativeQuery = true, value = "SELECT COUNT(*) FROM tasks WHERE owner_id = :ownerId AND status = :status AND deleted = false AND completed_at IS NOT NULL AND completed_at >= :start AND completed_at < :end"
            + OWNER_TEAM_ACCESS)
    long countCompletedByOwnerIdAndStatusAndPeriod(@Param("ownerId") Long ownerId, @Param("status") String status, @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    default long countCompletedByOwnerIdAndStatusAndPeriod(Long ownerId, Task.TaskStatus status, LocalDateTime start, LocalDateTime end) {
        return countCompletedByOwnerIdAndStatusAndPeriod(ownerId, status.name(), start, end);
    }

    long countByOwnerIdAndStatusAndDeletedFalseAndCompletedAtIsNull(Long ownerId, Task.TaskStatus status);

    @Query(nativeQuery = true, value = "SELECT COUNT(*) FROM tasks WHERE owner_id = :ownerId AND status = :status AND deleted = false AND completed_at IS NOT NULL AND deadline IS NOT NULL AND completed_at <= deadline"
            + OWNER_TEAM_ACCESS)
    long countOnTimeByOwnerIdAndStatus(@Param("ownerId") Long ownerId, @Param("status") String status);

    default long countOnTimeByOwnerIdAndStatus(Long ownerId, Task.TaskStatus status) {
        return countOnTimeByOwnerIdAndStatus(ownerId, status.name());
    }

    @Query(nativeQuery = true, value = "SELECT COUNT(*) FROM tasks WHERE owner_id = :ownerId AND status = :status AND deleted = false AND completed_at IS NOT NULL AND deadline IS NOT NULL"
            + OWNER_TEAM_ACCESS)
    long countCompletedWithDeadlineByOwnerIdAndStatus(@Param("ownerId") Long ownerId, @Param("status") String status);

    default long countCompletedWithDeadlineByOwnerIdAndStatus(Long ownerId, Task.TaskStatus status) {
        return countCompletedWithDeadlineByOwnerIdAndStatus(ownerId, status.name());
    }

    @Query(nativeQuery = true, value = "SELECT COALESCE(AVG(EXTRACT(EPOCH FROM (completed_at - created_at)) / 3600), 0) FROM tasks WHERE owner_id = :ownerId AND status = :status AND deleted = false AND completed_at IS NOT NULL"
            + OWNER_TEAM_ACCESS)
    Double averageCompletionHoursByOwnerIdAndStatus(@Param("ownerId") Long ownerId, @Param("status") String status);

    default Double averageCompletionHoursByOwnerIdAndStatus(Long ownerId, Task.TaskStatus status) {
        return averageCompletionHoursByOwnerIdAndStatus(ownerId, status.name());
    }

    // === Analytics (Stage E) ===

    @Query(nativeQuery = true, value = "SELECT COUNT(*) FROM tasks WHERE owner_id = :ownerId AND deleted = false" + OWNER_TEAM_ACCESS)
    long countByOwnerIdAndDeletedFalse(@Param("ownerId") Long ownerId);

    @Query(nativeQuery = true, value = "SELECT COUNT(*) FROM tasks WHERE owner_id = :ownerId AND deleted = false AND status <> 'COMPLETED' AND status <> 'CANCELLED' AND status <> 'ARCHIVED'"
            + OWNER_TEAM_ACCESS)
    long countActiveByOwnerId(@Param("ownerId") Long ownerId);

    @Query(nativeQuery = true, value = "SELECT COUNT(*) FROM tasks WHERE owner_id = :ownerId AND deleted = false AND deadline IS NOT NULL AND deadline < :now AND status NOT IN ('COMPLETED', 'CANCELLED', 'ARCHIVED')"
            + OWNER_TEAM_ACCESS)
    long countOverdueByOwnerId(@Param("ownerId") Long ownerId, @Param("now") LocalDateTime now);

    @Query(nativeQuery = true, value = "SELECT COUNT(*) FROM tasks WHERE owner_id = :ownerId AND deleted = false AND created_at >= :start AND created_at < :end"
            + OWNER_TEAM_ACCESS)
    long countCreatedInPeriodByOwnerId(@Param("ownerId") Long ownerId, @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Query(nativeQuery = true, value = "SELECT to_char(completed_at, 'YYYY-MM-DD') AS day, COUNT(*) AS cnt FROM tasks WHERE owner_id = :ownerId AND deleted = false AND status = 'COMPLETED' AND completed_at IS NOT NULL AND completed_at >= :start AND completed_at < :end"
            + OWNER_TEAM_ACCESS + " GROUP BY to_char(completed_at, 'YYYY-MM-DD') ORDER BY day")
    List<Object[]> countDailyCompletionsByOwnerId(@Param("ownerId") Long ownerId, @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    // === Tag filtering methods ===

    @Query("SELECT DISTINCT t FROM Task t JOIN t.tags tag WHERE tag IN :tags")
    List<Task> findByTagsIn(Collection<Tag> tags);

    @Query("SELECT DISTINCT t FROM Task t JOIN t.tags tag WHERE tag.id IN :tagIds GROUP BY t.id HAVING COUNT(DISTINCT tag.id) = :tagCount")
    List<Task> findByTagsContainsAll(@Param("tagIds") List<Long> tagIds, @Param("tagCount") long tagCount);
}
