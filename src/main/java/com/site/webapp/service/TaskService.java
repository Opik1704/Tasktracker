package com.site.webapp.service;

import com.site.webapp.dto.TaskStatisticsDto;
import com.site.webapp.dto.TaskAnalyticsDto;
import com.site.webapp.dto.TaskCreateDto;
import com.site.webapp.dto.DailyCompletionDto;
import com.site.webapp.events.TaskCreatedEvent;
import com.site.webapp.events.TaskDeletedEvent;
import com.site.webapp.events.TaskUpdatedEvent;
import com.site.webapp.exception.base.BusinessRuleViolationException;
import com.site.webapp.exception.tag.TagNotFoundException;
import com.site.webapp.models.User;
import com.site.webapp.exception.task.InvalidTaskDeadlineException;
import com.site.webapp.exception.security.UnauthorizedAccessException;
import com.site.webapp.exception.task.TaskNotFoundException;
import com.site.webapp.models.Task;
import com.site.webapp.models.Tag;
import com.site.webapp.repo.TaskRepository;
import com.site.webapp.repo.TagRepository;
import com.site.webapp.repo.UserRepository;
import com.site.webapp.security.CustomUserDetails;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;

@Service
public class TaskService {

    private static final Logger log = LoggerFactory.getLogger(TaskService.class);

    private final TaskRepository taskRepository;
    private final UserRepository userRepository;
    private final TagRepository tagRepository;
    private final TaskAttachmentService taskAttachmentService;
    private final ApplicationEventPublisher eventPublisher;
    private final AuditLogService auditLogService;
    private final TaskAccessService taskAccessService;
    private final NotificationService notificationService;

    public TaskService(TaskRepository taskRepository,
                       UserRepository userRepository,
                       TagRepository tagRepository,
                       TaskAttachmentService taskAttachmentService,
                       ApplicationEventPublisher eventPublisher,
                       AuditLogService auditLogService,
                       TaskAccessService taskAccessService,
                       NotificationService notificationService) {
        this.taskRepository = taskRepository;
        this.userRepository = userRepository;
        this.tagRepository = tagRepository;
        this.taskAttachmentService = taskAttachmentService;
        this.eventPublisher = eventPublisher;
        this.auditLogService = auditLogService;
        this.taskAccessService = taskAccessService;
        this.notificationService = notificationService;
    }


    @Transactional
    public Task createTask(TaskCreateDto taskForm, CustomUserDetails userDetails) {
        return createTask(taskForm.getTitle(), taskForm.getPriority(), taskForm.getArtistId(),
                taskForm.getDeadline(), taskForm.getComment(), taskForm.getTeamId(), userDetails);
    }

    @Transactional
    public Task createTaskWithAttachments(TaskCreateDto taskForm, List<MultipartFile> files,
                                          CustomUserDetails actor) {
        Task task = createTask(taskForm, actor);
        taskAttachmentService.uploadAttachments(files, task.getId(), actor);
        return task;
    }

    @Transactional
    public Task createTask(Task source, CustomUserDetails userDetails) {
        return createTask(source.getTitle(), source.getPriority(), source.getArtistId(),
                source.getDeadline(), source.getComment(), null, userDetails);
    }

    private Task createTask(String title, Task.Priority priority, Long artistId, LocalDateTime deadline,
                            String comment, Long teamId, CustomUserDetails userDetails) {
        if (teamId != null) {
            taskAccessService.requireTeamMember(teamId, userDetails);
        }
        if (deadline != null && deadline.isBefore(LocalDateTime.now())) {
            throw new InvalidTaskDeadlineException();
        }

        validateAssignee(teamId, artistId);
        Task newTask = Task.builder(title, priority, userDetails.getId())
                .status(Task.TaskStatus.NEW)
                .teamId(teamId)
                .artistId(artistId)
                .deadline(deadline)
                .comment(comment)
                .build();
        Task task = taskRepository.save(newTask);

        eventPublisher.publishEvent(new TaskCreatedEvent(
                task.getId(),
                task.getTitle(),
                task.getDeadline(),
                task.getPriority(),
                task.getArtistId(),
                userDetails.getFullName())
        );

        log.info("Задача создана с ID: {} пользователем {}", task.getId(), userDetails.getFullName());

        auditLogService.record(userDetails.getId(), userDetails.getUsername(),
                AuditLogService.ACTION_TASK_CREATED, AuditLogService.ENTITY_TASK, task.getId(),
                "Создана задача '" + task.getTitle() + "'");

        return task;
    }


    @Transactional(readOnly = true)
    public List<Task> getAllTasks(String sort, String search, CustomUserDetails actor) {
        log.debug("Запрос списка всех задач. Фильтр: '{}', Сортировка: '{}'", search, sort);
        if (search != null && !search.trim().isEmpty()) {
            return taskAccessService.readableTasks(taskRepository.findByTitleContainingIgnoreCaseOrCommentContainingIgnoreCase(
                    search.trim(), search.trim()), actor);
        }
        return taskAccessService.readableTasks(getSortedTasks(sort), actor);
    }

    @Transactional(readOnly = true)
    public List<Task> getAllUserTasks(CustomUserDetails actor, String sort, String search){
        Long userId = actor.getId();
        log.debug("Запрос задач исполнителя [User ID: {}]. Фильтр: '{}', Сортировка: '{}'", userId, search, sort);
        if (search != null && !search.trim().isEmpty()) {
            return taskAccessService.readableTasks(taskRepository
                    .findByArtistIdAndTitleContainingIgnoreCaseOrArtistIdAndCommentContainingIgnoreCase(
                            userId, search.trim(), userId, search.trim()), actor);
        }
        return taskAccessService.readableTasks(getSortedUserTask(userId, sort), actor);
    }

    @Transactional(readOnly = true)
    public List<Task> getSortedFavorites(CustomUserDetails actor, String sort) {
        String email = actor.getUsername();
        log.debug("Запрос избранных задач для [Email: {}]", email);
        User user = userRepository.findByEmail(email).orElseThrow(() -> new UsernameNotFoundException("Пользователь не найден"));

        List<Task> favorites = taskAccessService.readableTasks(new ArrayList<>(user.getFavouriteTasks()), actor);
        return getSortedFavoriteTasks(favorites, sort);
    }


    @Transactional
    public void updateTask(Task updatedTask, CustomUserDetails userDetails) {

        Task task = taskRepository.findById(updatedTask.getId()).orElseThrow(() -> new TaskNotFoundException(updatedTask.getId()));

        taskAccessService.requireEdit(task, userDetails);

        if (updatedTask.getVersion() != null && !updatedTask.getVersion().equals(task.getVersion())) {
            throw new ObjectOptimisticLockingFailureException(Task.class, task.getId());
        }

        Long oldArtistId = task.getArtistId();
        if (task.getTeamId() != null || !Objects.equals(oldArtistId, updatedTask.getArtistId())) {
            validateAssignee(task.getTeamId(), updatedTask.getArtistId());
        }
        LocalDateTime oldDeadline = task.getDeadline();
        Task.Priority oldPriority = task.getPriority();
        Task.TaskStatus oldStatus = task.getStatus();

        // Валидация дедлайна: нельзя установить новый дедлайн в прошлом
        if (updatedTask.getDeadline() != null
                && updatedTask.getDeadline().isBefore(LocalDateTime.now())
                && !updatedTask.getDeadline().equals(oldDeadline)) {
            throw new InvalidTaskDeadlineException();
        }

        task.setTitle(updatedTask.getTitle());
        task.setPriority(updatedTask.getPriority());
        task.setArtistId(updatedTask.getArtistId());
        task.setDeadline(updatedTask.getDeadline());
        task.setComment(updatedTask.getComment());
        task.setStatus(updatedTask.getStatus());

        // Логика completedAt при смене статуса
        Task.TaskStatus newStatus = task.getStatus();
        if (newStatus == Task.TaskStatus.COMPLETED && oldStatus != Task.TaskStatus.COMPLETED && task.getCompletedAt() == null) {
            task.setCompletedAt(LocalDateTime.now());
        } else if (newStatus != Task.TaskStatus.COMPLETED && oldStatus == Task.TaskStatus.COMPLETED) {
            task.setCompletedAt(null);
        }

        eventPublisher.publishEvent(new TaskUpdatedEvent(
                task.getId(),
                task.getTitle(),
                userDetails.getFullName(),
                oldArtistId,
                task.getArtistId(),
                oldDeadline,
                task.getDeadline(),
                oldPriority,
                task.getPriority()
        ));

        taskRepository.save(task);

        log.info("Задача id {} успешно обновлена", task.getId());

        auditLogService.record(userDetails.getId(), userDetails.getUsername(),
                AuditLogService.ACTION_TASK_UPDATED, AuditLogService.ENTITY_TASK, task.getId(),
                "Обновлена задача '" + task.getTitle() + "'");

        if (oldStatus != task.getStatus()) {
            auditLogService.record(userDetails.getId(), userDetails.getUsername(),
                    AuditLogService.ACTION_TASK_STATUS_CHANGED, AuditLogService.ENTITY_TASK, task.getId(),
                    "Статус задачи '" + task.getTitle() + "': " + oldStatus + " -> " + task.getStatus());
        }
    }

    @Transactional
    public void updateTaskWithAttachments(Task updatedTask, List<MultipartFile> files, CustomUserDetails actor) {
        updateTask(updatedTask, actor);
        taskAttachmentService.uploadAttachments(files, updatedTask.getId(), actor);
    }

    @Transactional
    public void softDeleteTask(Long taskId, CustomUserDetails userDetails) {
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new TaskNotFoundException(taskId));

        taskAccessService.requireDelete(task, userDetails);

        task.setDeleted(true);
        task.setDeletedAt(LocalDateTime.now());

        taskRepository.save(task);

        log.info("Задача id {} перемещена в корзину пользователем {}", taskId, userDetails.getFullName());

        auditLogService.record(userDetails.getId(), userDetails.getUsername(),
                AuditLogService.ACTION_TASK_DELETED, AuditLogService.ENTITY_TASK, task.getId(),
                "Задача '" + task.getTitle() + "' перемещена в корзину");
    }

    @Transactional
    public void restoreTask(Long taskId, CustomUserDetails userDetails) {
        Task task = taskRepository.findByIdAndOwnerIdAndDeletedTrue(taskId, userDetails.getId())
                .orElseThrow(() -> new TaskNotFoundException("Задача в корзине не найдена"));

        taskAccessService.requireDelete(task, userDetails);

        task.setDeleted(false);
        task.setDeletedAt(null);
        taskRepository.save(task);

        log.info("Задача id {} успешно восстановлена из корзины пользователем {}", taskId, userDetails.getFullName());
    }

    @Transactional(readOnly = true)
    public List<Task> getTrashTasks(Long ownerId, CustomUserDetails userDetails) {
        Long currentUserId = userDetails.getId();

        boolean isSelf = currentUserId.equals(ownerId);
        boolean isAdmin = userDetails.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));

        if (!isSelf && !isAdmin) {
            log.warn("Пользователь {} пытался получить доступ к корзине пользователя {}", userDetails.getUsername(), ownerId);
            throw new UnauthorizedAccessException("У вас нет прав для просмотра корзины этого пользователя");
        }
        log.debug("Запрос задач из корзины для владельца Owner ID: {}", ownerId);
        return taskAccessService.readableTasks(taskRepository.findAllByOwnerIdAndDeletedTrue(ownerId), userDetails);
    }

    @Transactional
    @PreAuthorize("hasAuthority('TASK_DELETE_PERMANENT') or hasRole('ADMIN')")
    public void hardDeleteTask(Long taskId, CustomUserDetails userDetails) {
        Task task = taskRepository.findByIdAndDeletedTrue(taskId)
                .orElseThrow(() -> new TaskNotFoundException(taskId));

        Long artistId = task.getArtistId();
        if (task.getTeamId() != null) {
            taskAccessService.requireTeamMember(task.getTeamId(), userDetails);
            if (!taskAccessService.isTeamMember(task.getTeamId(), artistId)) {
                artistId = null;
            }
        }

        taskAttachmentService.deleteAllByTask(task);
        notificationService.deleteAllByTaskId(taskId);
        taskRepository.removeFromFavorites(taskId);
        taskRepository.removeTagLinks(taskId);
        taskRepository.flush();
        if (taskRepository.deleteFromTrash(taskId, task.getVersion()) != 1) {
            throw new ObjectOptimisticLockingFailureException(Task.class, taskId);
        }

        eventPublisher.publishEvent(new TaskDeletedEvent(
                task.getId(),
                task.getTitle(),
                artistId,
                userDetails.getFullName()
        ));

        log.info("Задача id {} удалена пользователем {}",taskId, userDetails.getFullName());

        auditLogService.record(userDetails.getId(), userDetails.getUsername(),
                AuditLogService.ACTION_TASK_DELETED, AuditLogService.ENTITY_TASK, task.getId(),
                "Задача '" + task.getTitle() + "' удалена безвозвратно");
    }

    private void validateAssignee(Long teamId, Long artistId) {
        if (artistId == null) {
            return;
        }
        if (teamId == null && !userRepository.existsById(artistId)) {
            throw new BusinessRuleViolationException("Исполнитель не найден или удалён");
        }
        if (teamId != null && !taskAccessService.isTeamMember(teamId, artistId)) {
            throw new BusinessRuleViolationException("Исполнитель должен быть участником команды задачи");
        }
    }


    @Transactional
    public void toggleFavorite(CustomUserDetails actor, Long taskId) {
        String email = actor.getUsername();
        log.info("Переключение избранного для пользователя {} и задачи {}", email, taskId);

        User user = userRepository.findByEmail(email).orElseThrow(() -> new UsernameNotFoundException("Пользователь не найден"));

        Task task = taskRepository.findById(taskId).orElseThrow(() -> new TaskNotFoundException(taskId));
        taskAccessService.requireRead(task, actor);

        if (user.getFavouriteTasks().contains(task)) {
            user.getFavouriteTasks().remove(task);
            log.info("Пользователь {} удалил задачу {} из избранного", email, taskId);
        } else {
            user.getFavouriteTasks().add(task);
            log.info("Пользователь {} добавил задачу {} в избранное", email, taskId);
        }
    }

    @Transactional
    @PreAuthorize("hasAuthority('TASK_WRITE') or hasRole('ADMIN')")
    public void addTagToTask(Long taskId, Long tagId, CustomUserDetails userDetails) {
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new TaskNotFoundException(taskId));

        Tag tag = tagRepository.findById(tagId)
                .orElseThrow(() -> new TagNotFoundException("Тег с ID " + tagId + " не найден"));

        taskAccessService.requireEdit(task, userDetails);

        if (!task.hasTag(tag)) {
            task.addTag(tag);
            taskRepository.save(task);
            log.info("Тег {} добавлен к задаче {}", tag.getName(), task.getId());
        }
    }

    @Transactional
    @PreAuthorize("hasAuthority('TASK_WRITE') or hasRole('ADMIN')")
    public void removeTagFromTask(Long taskId, Long tagId, CustomUserDetails userDetails) {
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new TaskNotFoundException(taskId));

        Tag tag = tagRepository.findById(tagId)
                .orElseThrow(() -> new TagNotFoundException("Тег с ID " + tagId + " не найден"));

        taskAccessService.requireEdit(task, userDetails);

        if (task.hasTag(tag)) {
            task.removeTag(tag);
            taskRepository.save(task);
            log.info("Тег {} снят с задачи {}", tag.getName(), task.getId());
        }
    }

    @Transactional
    @PreAuthorize("hasAuthority('TASK_WRITE') or hasRole('ADMIN')")
    public void setTaskTags(Long taskId, Set<Long> tagIds, CustomUserDetails userDetails) {
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new TaskNotFoundException(taskId));

        taskAccessService.requireEdit(task, userDetails);

        task.clearTags();
        List<Tag> tags = tagRepository.findAllById(tagIds);
        for (Tag tag : tags) {
            task.addTag(tag);
        }
        taskRepository.save(task);
        log.info("Теги обновлены для задачи {}", task.getId());
    }

    private List<Task> getSortedTasks(String sortParam) {
        Sort sort = switch (sortParam != null ? sortParam : "default") {
            case "status_asc"  -> Sort.by(Sort.Direction.ASC, "status");
            case "status_desc" -> Sort.by(Sort.Direction.DESC, "status");
            case "deadline"    -> Sort.by(Sort.Direction.ASC, "deadline");
            case "priority"    -> Sort.by(Sort.Direction.ASC, "priority");
            case "created_asc"  -> Sort.by(Sort.Direction.ASC, "createdAt");
            default            -> Sort.by(Sort.Direction.DESC, "createdAt");
        };
        return taskRepository.findAll(sort);
    }

    private List<Task> getSortedUserTask(Long userId, String sortParam){
        Sort sort = switch (sortParam != null ? sortParam : "default"){
            case "status_asc"  -> Sort.by(Sort.Direction.ASC,"status");
            case "status_desc" -> Sort.by(Sort.Direction.DESC, "status");
            case "deadline" -> Sort.by(Sort.Direction.ASC, "deadline");
            case "priority" -> Sort.by(Sort.Direction.ASC, "priority");
            case "created_asc"  -> Sort.by(Sort.Direction.ASC, "createdAt");
            default -> Sort.by(Sort.Direction.DESC, "createdAt");
        };
        return taskRepository.findByArtistId(userId, sort);
    }

    private List<Task> getSortedFavoriteTasks(List<Task> favorites, String sort) {
        Comparator<Task> comparator = switch (sort != null ? sort : "default") {
            case "status_asc"  -> Comparator.comparing(Task::getStatus);
            case "status_desc" -> Comparator.comparing(Task::getStatus).reversed();
            case "deadline" -> Comparator.comparing(Task::getDeadline, Comparator.nullsLast(Comparator.naturalOrder()));
            case "priority" -> Comparator.comparing(Task::getPriority, Comparator.nullsLast(Comparator.naturalOrder()));
            case "recent"   -> Comparator.comparing(Task::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()));
            default         -> null;
        };

        if (comparator == null) {
            return favorites;
        }

        return favorites.stream()
                .sorted(comparator)
                .toList();
    }

    @Transactional(readOnly = true)
    public TaskStatisticsDto getStatistics(Long ownerId) {
        Task.TaskStatus completed = Task.TaskStatus.COMPLETED;

        long totalCompleted = taskRepository.countByOwnerIdAndStatusAndDeletedFalse(ownerId, completed);

        Double avgHours = taskRepository.averageCompletionHoursByOwnerIdAndStatus(ownerId, completed);
        double averageCompletionHours = avgHours != null ? Math.round(avgHours * 100.0) / 100.0 : 0.0;

        Task fastestCompletedTask = taskRepository.findFastestCompletedTaskByOwnerIdAndStatus(ownerId, completed);

        long completedThisWeek = countCompletedInPeriod(ownerId, completed, getWeekStart(), getWeekEnd());
        long completedThisMonth = countCompletedInPeriod(ownerId, completed, getMonthStart(), getMonthEnd());

        long onTimeCount = taskRepository.countOnTimeByOwnerIdAndStatus(ownerId, completed);
        long withDeadlineCount = taskRepository.countCompletedWithDeadlineByOwnerIdAndStatus(ownerId, completed);
        double onTimePercentage = withDeadlineCount > 0
                ? Math.round((double) onTimeCount / withDeadlineCount * 100.0 * 100.0) / 100.0
                : 0.0;

        TaskStatisticsDto dto = new TaskStatisticsDto();
        dto.setTotalCompleted(totalCompleted);
        dto.setAverageCompletionHours(averageCompletionHours);
        dto.setFastestCompletedTask(fastestCompletedTask);
        dto.setCompletedThisWeek(completedThisWeek);
        dto.setCompletedThisMonth(completedThisMonth);
        dto.setOnTimePercentage(onTimePercentage);
        return dto;
    }

    private long countCompletedInPeriod(Long ownerId, Task.TaskStatus status, LocalDateTime start, LocalDateTime end) {
        return taskRepository.countCompletedByOwnerIdAndStatusAndPeriod(ownerId, status, start, end);
    }

    /**
     * Аналитика задач пользователя за период [start, end).
     * Использует SQL-агрегации, не загружая сущности в память.
     *
     * @param ownerId владелец задач
     * @param start   начало периода (включительно)
     * @param end     конец периода (исключительно)
     */
    @Transactional(readOnly = true)
    public TaskAnalyticsDto getAnalytics(Long ownerId, LocalDateTime start, LocalDateTime end) {
        long total = taskRepository.countByOwnerIdAndDeletedFalse(ownerId);
        long active = taskRepository.countActiveByOwnerId(ownerId);
        long completed = taskRepository.countByOwnerIdAndStatusAndDeletedFalse(ownerId, Task.TaskStatus.COMPLETED);
        long overdue = taskRepository.countOverdueByOwnerId(ownerId, LocalDateTime.now());

        double completion = total > 0 ? Math.round((double) completed / total * 100.0 * 100.0) / 100.0 : 0.0;

        // Предыдущий период той же длительности: [start - (end - start), start)
        LocalDateTime previousStart = start.minus(java.time.Duration.between(start, end));
        long currentCreated = taskRepository.countCreatedInPeriodByOwnerId(ownerId, start, end);
        long currentCompleted = countCompletedInPeriod(ownerId, Task.TaskStatus.COMPLETED, start, end);
        long previousTotal = taskRepository.countCreatedInPeriodByOwnerId(ownerId, previousStart, start);
        long previousCompleted = countCompletedInPeriod(ownerId, Task.TaskStatus.COMPLETED, previousStart, start);

        List<DailyCompletionDto> daily = taskRepository
                .countDailyCompletionsByOwnerId(ownerId, start, end).stream()
                .map(row -> new DailyCompletionDto(
                        java.time.LocalDate.parse(String.valueOf(row[0])),
                        ((Number) row[1]).longValue()))
                .toList();

        TaskAnalyticsDto dto = new TaskAnalyticsDto();
        dto.setTotalTasks(total);
        dto.setActiveTasks(active);
        dto.setCompletedTasks(completed);
        dto.setOverdueTasks(overdue);
        dto.setCompletionPercentage(completion);
        dto.setCurrentPeriodCreated(currentCreated);
        dto.setCurrentPeriodCompleted(currentCompleted);
        dto.setPreviousPeriodCreated(previousTotal);
        dto.setPreviousPeriodCompleted(previousCompleted);
        dto.setDailyCompletions(daily);
        return dto;
    }

    private LocalDateTime getWeekStart() {
        ZoneId moscow = ZoneId.of("Europe/Moscow");
        ZonedDateTime now = ZonedDateTime.now(moscow);
        LocalDateTime monday = now.toLocalDate().with(DayOfWeek.MONDAY).atStartOfDay();
        return monday;
    }

    private LocalDateTime getWeekEnd() {
        return getWeekStart().plusDays(7);
    }

    private LocalDateTime getMonthStart() {
        ZoneId moscow = ZoneId.of("Europe/Moscow");
        ZonedDateTime now = ZonedDateTime.now(moscow);
        return now.toLocalDate().withDayOfMonth(1).atStartOfDay();
    }

    private LocalDateTime getMonthEnd() {
        ZoneId moscow = ZoneId.of("Europe/Moscow");
        ZonedDateTime now = ZonedDateTime.now(moscow);
        return now.toLocalDate().withDayOfMonth(1).plusMonths(1).atStartOfDay();
    }
}
