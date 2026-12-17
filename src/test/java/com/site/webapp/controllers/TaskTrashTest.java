package com.site.webapp.controllers;

import com.site.webapp.models.Notification;
import com.site.webapp.models.Tag;
import com.site.webapp.models.Task;
import com.site.webapp.models.TaskAttachment;
import com.site.webapp.models.User;
import com.site.webapp.repo.NotificationRepository;
import com.site.webapp.repo.RoleRepository;
import com.site.webapp.repo.TaskRepository;
import com.site.webapp.repo.UserRepository;
import com.site.webapp.security.CustomUserDetails;
import com.site.webapp.service.FileStorageService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "test.context=trash")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Transactional
class TaskTrashTest {

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private TaskRepository taskRepository;
    @Autowired private NotificationRepository notificationRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private FileStorageService storage;

    private MockMvc mockMvc;
    private User owner;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        owner = userRepository.save(new User("Тест", "Владелец", "trash-owner@example.test",
                "test-password", null, null));
    }

    @Test
    void deletedTaskAppearsInOwnersTrashAndCanBeRestored() throws Exception {
        Task task = saveTask();
        CustomUserDetails actor = new CustomUserDetails(owner);
        mockMvc.perform(post("/all-tasks/delete/{id}", task.getId()).with(user(actor)).with(csrf()))
                .andExpect(status().is3xxRedirection());

        entityManager.flush();
        entityManager.clear();
        mockMvc.perform(get("/all-tasks").with(user(actor)))
                .andExpect(content().string(not(containsString(task.getTitle()))));
        mockMvc.perform(get("/trash").with(user(actor)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(task.getTitle())));
        mockMvc.perform(post("/trash/restore/{id}", task.getId()).with(user(actor)).with(csrf()))
                .andExpect(redirectedUrl("/trash"));
        entityManager.flush();
        entityManager.clear();
        assertTrue(taskRepository.findById(task.getId()).isPresent());
        verifyNoInteractions(storage);
    }

    @Test
    @DirtiesContext(methodMode = DirtiesContext.MethodMode.AFTER_METHOD)
    void hardDeleteCleansDependentRowsAndDeletesObjectOnlyAfterCommit() throws Exception {
        owner.setRoles(Set.of(roleRepository.findByName("ROLE_ADMIN").orElseThrow()));
        Task task = saveTask();
        owner.getFavouriteTasks().add(task);
        Notification notification = new Notification();
        notification.setUser(owner);
        notification.setTask(task);
        notification.setMessage("Связанное уведомление");
        long notificationId = notificationRepository.saveAndFlush(notification).getId();
        CustomUserDetails admin = new CustomUserDetails(owner);

        mockMvc.perform(post("/all-tasks/delete/{id}", task.getId()).with(user(admin)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        entityManager.flush();
        entityManager.clear();
        mockMvc.perform(post("/trash/hard-delete/{id}", task.getId()).with(user(admin)).with(csrf()))
                .andExpect(redirectedUrl("/trash"));
        verifyNoInteractions(storage);
        TestTransaction.flagForCommit();
        TestTransaction.end();

        verify(storage).deleteFile("test/trash-file");
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM tasks WHERE id = ?", Integer.class, task.getId()));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM task_attachments WHERE task_id = ?", Integer.class, task.getId()));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM task_tags WHERE task_id = ?", Integer.class, task.getId()));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM user_favourite_tasks WHERE task_id = ?", Integer.class, task.getId()));
        assertFalse(notificationRepository.existsById(notificationId));
        assertTrue(userRepository.existsById(owner.getId()));
    }

    private Task saveTask() {
        Task task = new Task("Задача для корзины", Task.Priority.MEDIUM, null, owner.getId(),
                null, Task.TaskStatus.NEW, null);
        TaskAttachment file = new TaskAttachment();
        file.setFileName("trash.txt");
        file.setFileSize(1L);
        file.setContentType("text/plain");
        file.setS3Key("test/trash-file");
        task.addAttachment(file);
        task.addTag(new Tag("Тег корзины"));
        return taskRepository.saveAndFlush(task);
    }
}
