package com.site.webapp.controllers;

import com.site.webapp.models.Task;
import com.site.webapp.models.User;
import com.site.webapp.models.Notification;
import com.site.webapp.config.AttachmentProperties;
import com.site.webapp.exception.GlobalExceptionHandler;
import com.site.webapp.repo.NotificationRepository;
import com.site.webapp.repo.TaskRepository;
import com.site.webapp.repo.UserRepository;
import com.site.webapp.security.CustomUserDetails;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:task-forms;MODE=PostgreSQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "app.workload.max-active-tasks=2",
        "spring.security.oauth2.client.registration.google.client-id=test-client",
        "spring.security.oauth2.client.registration.google.client-secret=test-secret",
        "aws.s3.endpoint=http://localhost:9000"
})
@Transactional
class TaskFormTest {

    @Autowired
    private WebApplicationContext applicationContext;
    @Autowired
    private TaskRepository taskRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private NotificationRepository notificationRepository;
    @Autowired
    private AttachmentProperties attachmentProperties;

    private MockMvc mockMvc;
    private CustomUserDetails owner;
    private LocalDateTime deadline;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(applicationContext)
                .apply(springSecurity())
                .build();
        User user = userRepository.save(new User("Task", "Owner", "task-owner@example.test",
                "test-password", null, null));
        owner = new CustomUserDetails(user);
        deadline = LocalDateTime.now().plusDays(1).withSecond(0).withNano(0);
    }

    @Test
    void createTaskWithoutOwnerIdAssignsPrincipal() throws Exception {
        mockMvc.perform(multipart("/all-tasks")
                        .param("title", "Новая задача")
                        .param("priority", "HIGH")
                        .param("deadline", deadline.toString())
                        .with(user(owner)).with(csrf()))
                .andExpect(redirectedUrl("/all-tasks"));

        entityManager.flush();
        entityManager.clear();
        Task createdTask = taskRepository.findAllByOwnerIdAndDeletedFalse(owner.getId()).getFirst();
        assertEquals("Новая задача", createdTask.getTitle());
        assertEquals(Task.TaskStatus.NEW, createdTask.getStatus());
        assertEquals(deadline, createdTask.getDeadline());
        assertEquals(owner.getId(), createdTask.getOwnerId());
    }

    @Test
    void headerShowsFiveRecentNotificationsAndLinksToHistoryAndTeams() throws Exception {
        User user = userRepository.getReferenceById(owner.getId());
        for (int index = 0; index < 6; index++) {
            Notification notification = new Notification();
            notification.setUser(user);
            notification.setMessage("Сообщение для шапки " + index);
            notification.setCreatedAt(deadline.plusMinutes(index));
            notificationRepository.save(notification);
        }

        mockMvc.perform(get("/all-tasks").with(user(owner)))
                .andExpect(model().attribute("notificationsCount", 6L))
                .andExpect(content().string(containsString("Сообщение для шапки 5")))
                .andExpect(content().string(not(containsString("Сообщение для шапки 0"))))
                .andExpect(content().string(containsString("href=\"/notifications\"")))
                .andExpect(content().string(containsString("href=\"/teams\"")));

        mockMvc.perform(get("/notifications").with(user(owner)))
                .andExpect(content().string(containsString("Сообщение для шапки 0")));
    }

    @Test
    void taskTitleLimitAppliesBeforeDatabaseWrite() throws Exception {
        mockMvc.perform(multipart("/all-tasks").param("title", "т".repeat(256))
                        .param("priority", "HIGH").with(user(owner)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("taskCreateDto", "title"));

        mockMvc.perform(multipart("/all-tasks").param("title", "т".repeat(255))
                        .param("priority", "HIGH").with(user(owner)).with(csrf()))
                .andExpect(redirectedUrl("/all-tasks"));
    }

    @Test
    void attachmentSizeUsesConfiguredValue() {
        assertEquals(15L * 1024 * 1024, attachmentProperties.getMaxSizeBytes());
    }

    @Test
    void invalidRequestsAndMissingPathsHaveHttpErrorStatuses() throws Exception {
        mockMvc.perform(get("/all-tasks/check-workload/invalid").with(user(owner)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/missing-audit-page").with(user(owner)))
                .andExpect(status().isNotFound());
    }

    @Test
    void unexpectedExceptionReturnsServerErrorWithNeutralView() throws Exception {
        MockMvc standaloneMvc = MockMvcBuilders.standaloneSetup(new FailingController())
                .setControllerAdvice(new GlobalExceptionHandler()).build();

        standaloneMvc.perform(get("/test-server-error"))
                .andExpect(status().isInternalServerError())
                .andExpect(view().name("error"));
    }

    @Controller
    static class FailingController {
        @GetMapping("/test-server-error")
        String fail() {
            throw new IllegalStateException("Ошибка тестового контроллера");
        }
    }

    @Test
    void createTaskWithoutDeadlineAndShowErrorForPastDeadline() throws Exception {
        mockMvc.perform(get("/all-tasks").with(user(owner)))
                .andExpect(content().string(containsString("id=\"addTaskDeadline\"")));

        mockMvc.perform(multipart("/all-tasks").param("title", "Без срока")
                        .param("priority", "HIGH").with(user(owner)).with(csrf()))
                .andExpect(redirectedUrl("/all-tasks"));

        mockMvc.perform(multipart("/all-tasks").param("title", "Прошедший срок")
                        .param("priority", "HIGH").param("deadline", deadline.minusDays(2).toString())
                        .with(user(owner)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("taskCreateDto", "deadline"))
                .andExpect(content().string(containsString("Дедлайн не может быть в прошлом")));

        entityManager.flush();
        var tasks = taskRepository.findAllByOwnerIdAndDeletedFalse(owner.getId());
        assertEquals(1, tasks.size());
        assertNull(tasks.getFirst().getDeadline());
    }

    @Test
    void workloadWarningUsesConfiguredThresholdAndIgnoresInactiveTasks() throws Exception {
        taskRepository.saveAndFlush(new Task("Активная", Task.Priority.HIGH,
                owner.getId(), owner.getId(), null, Task.TaskStatus.NEW, null));
        taskRepository.saveAndFlush(new Task("Отменённая", Task.Priority.HIGH,
                owner.getId(), owner.getId(), null, Task.TaskStatus.CANCELLED, null));

        mockMvc.perform(get("/all-tasks/check-workload/{id}", owner.getId()).with(user(owner)))
                .andExpect(content().string(""));

        taskRepository.saveAndFlush(new Task("На проверке", Task.Priority.HIGH,
                owner.getId(), owner.getId(), null, Task.TaskStatus.REVIEW, null));

        mockMvc.perform(get("/all-tasks/check-workload/{id}", owner.getId()).with(user(owner)))
                .andExpect(content().string("Внимание: у исполнителя уже 2 активных задач"));
    }

    @Test
    void analyticsRejectsInvertedPeriodAndKeepsFilterValues() throws Exception {
        mockMvc.perform(get("/analytics").param("from", "2026-11-20").param("to", "2026-11-10")
                        .with(user(owner)))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Дата начала не может быть позже даты окончания")))
                .andExpect(content().string(containsString("value=\"2026-11-20\"")))
                .andExpect(content().string(containsString("value=\"2026-11-10\"")));
    }

    @Test
    void taskActionsKeepLocalListNavigationAndRejectExternalDestinations() throws Exception {
        Task task = taskRepository.saveAndFlush(new Task("Задача", Task.Priority.HIGH,
                owner.getId(), owner.getId(), null, Task.TaskStatus.NEW, null));

        mockMvc.perform(post("/favorites/toggle/{id}", task.getId())
                        .header("Referer", "http://localhost/user-tasks?sort=deadline")
                        .with(user(owner)).with(csrf()))
                .andExpect(redirectedUrl("/user-tasks?sort=deadline"));

        mockMvc.perform(post("/favorites/toggle/{id}", task.getId())
                        .header("Referer", "https://example.test/favorites")
                        .with(user(owner)).with(csrf()))
                .andExpect(redirectedUrl("/all-tasks"));

        mockMvc.perform(post("/all-tasks/delete/{id}", task.getId())
                        .param("returnUrl", "//example.test").param("sort", "deadline")
                        .with(user(owner)).with(csrf()))
                .andExpect(redirectedUrl("/all-tasks?sort=deadline"));
    }

    @Test
    void updateTaskWithoutOwnerIdKeepsOwnerWhenEditedByAssignee() throws Exception {
        User assignee = userRepository.save(new User("Task", "Assignee", "task-assignee@example.test",
                "test-password", null, null));
        Task task = taskRepository.saveAndFlush(new Task("Старое название", Task.Priority.MEDIUM,
                assignee.getId(), owner.getId(), deadline, Task.TaskStatus.NEW, null));
        entityManager.clear();

        mockMvc.perform(multipart("/all-tasks/update")
                        .param("id", task.getId().toString())
                        .param("version", task.getVersion().toString())
                        .param("title", "Новое название")
                        .param("priority", "CRITICAL")
                        .param("artistId", assignee.getId().toString())
                        .param("status", "IN_PROGRESS")
                        .param("deadline", deadline.toString())
                        .param("comment", "Новый комментарий")
                        .param("returnUrl", "/user-tasks")
                        .with(user(new CustomUserDetails(assignee))).with(csrf()))
                .andExpect(redirectedUrl("/user-tasks"));

        entityManager.flush();
        entityManager.clear();
        Task updatedTask = taskRepository.findById(task.getId()).orElseThrow();
        assertEquals("Новое название", updatedTask.getTitle());
        assertEquals(Task.Priority.CRITICAL, updatedTask.getPriority());
        assertEquals(Task.TaskStatus.IN_PROGRESS, updatedTask.getStatus());
        assertEquals("Новый комментарий", updatedTask.getComment());
        assertEquals(owner.getId(), updatedTask.getOwnerId());
    }

    @Test
    void updateWithoutVersionOrWithStaleVersionCannotOverwriteTask() throws Exception {
        Task task = taskRepository.saveAndFlush(new Task("Исходное название", Task.Priority.HIGH,
                owner.getId(), owner.getId(), deadline, Task.TaskStatus.NEW, null));
        String version = task.getVersion().toString();
        String id = task.getId().toString();
        entityManager.clear();

        mockMvc.perform(multipart("/all-tasks/update").param("id", id)
                        .param("title", "Без версии").param("priority", "HIGH").param("status", "NEW")
                        .with(user(owner)).with(csrf()))
                .andExpect(redirectedUrl("/all-tasks?error=validation"));

        mockMvc.perform(multipart("/all-tasks/update").param("id", id).param("version", version)
                        .param("title", "Актуальное название").param("priority", "HIGH").param("status", "NEW")
                        .with(user(owner)).with(csrf()))
                .andExpect(redirectedUrl("/all-tasks"));
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(multipart("/all-tasks/update").param("id", id).param("version", version)
                        .param("title", "Устаревшее название").param("priority", "HIGH").param("status", "NEW")
                        .with(user(owner)).with(csrf()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash()
                        .attributeExists("errorMessage"));
        assertEquals("Актуальное название", taskRepository.findById(task.getId()).orElseThrow().getTitle());
        assertNull(taskRepository.findById(task.getId()).orElseThrow().getDeadline());
    }

    @Test
    void taskPagesRenderModalTriggersAndServeBootstrapUnderCsp() throws Exception {
        Task task = taskRepository.saveAndFlush(new Task("Задача для редактирования", Task.Priority.HIGH,
                owner.getId(), owner.getId(), deadline, Task.TaskStatus.NEW, null));
        String script = "/js/vendor/bootstrap/5.3.0/bootstrap.bundle.min.js";
        String stylesheet = "/css/vendor/bootstrap/5.3.0/bootstrap.min.css";
        String icons = "/css/vendor/bootstrap-icons/1.11.3/bootstrap-icons.min.css";

        mockMvc.perform(get("/all-tasks").with(user(owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", containsString("font-src 'self'")))
                .andExpect(content().string(containsString("data-bs-target=\"#addTaskModal\"")))
                .andExpect(content().string(containsString("data-bs-target=\"#editTaskModal\"")))
                .andExpect(content().string(containsString(stylesheet)))
                .andExpect(content().string(containsString(icons)))
                .andExpect(content().string(containsString(script)));

        mockMvc.perform(get("/user-tasks").with(user(owner)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-bs-target=\"#editTaskModal\"")))
                .andExpect(content().string(containsString("data-task-version=\"" + task.getVersion() + "\"")))
                .andExpect(content().string(containsString(stylesheet)))
                .andExpect(content().string(containsString(script)));

        mockMvc.perform(get(script)).andExpect(status().isOk());
        mockMvc.perform(get(stylesheet)).andExpect(status().isOk());
        mockMvc.perform(get(icons)).andExpect(status().isOk());
        mockMvc.perform(get("/css/vendor/bootstrap-icons/1.11.3/fonts/bootstrap-icons.woff2"))
                .andExpect(status().isOk());
    }
}
