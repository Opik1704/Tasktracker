package com.site.webapp.controllers;

import com.site.webapp.events.FileDeletedEvent;
import com.site.webapp.models.Task;
import com.site.webapp.models.TaskAttachment;
import com.site.webapp.models.Team;
import com.site.webapp.models.User;
import com.site.webapp.repo.TaskAttachmentRepository;
import com.site.webapp.repo.TaskRepository;
import com.site.webapp.repo.TeamRepository;
import com.site.webapp.repo.UserRepository;
import com.site.webapp.security.CustomUserDetails;
import com.site.webapp.service.FileStorageService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.io.ByteArrayInputStream;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
@RecordApplicationEvents
class TeamTaskAccessTest {

    @Autowired private WebApplicationContext context;
    @Autowired private EntityManager entityManager;
    @Autowired private UserRepository userRepository;
    @Autowired private TeamRepository teamRepository;
    @Autowired private TaskRepository taskRepository;
    @Autowired private TaskAttachmentRepository attachmentRepository;
    @Autowired private ApplicationEvents events;
    @MockitoBean private FileStorageService fileStorageService;

    private MockMvc mockMvc;
    private User owner;
    private User member;
    private User outsider;
    private Team team;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        owner = saveUser("owner");
        member = saveUser("member");
        outsider = saveUser("outsider");
        team = new Team("Команда задачи", owner.getId());
        team.addMember(owner);
        team.addMember(member);
        team = teamRepository.saveAndFlush(team);
    }

    @Test
    void teamMembersCanReadAndUpdateTaskWhileOutsidersCannot() throws Exception {
        Task task = createTeamTask("Командная задача");

        mockMvc.perform(get("/all-tasks").with(user(details(member))))
                .andExpect(content().string(containsString(task.getTitle())));
        mockMvc.perform(get("/all-tasks").with(user(details(outsider))))
                .andExpect(content().string(not(containsString(task.getTitle()))));
        mockMvc.perform(multipart("/all-tasks/update")
                        .param("id", task.getId().toString()).param("version", task.getVersion().toString())
                        .param("title", "Изменение команды")
                        .param("priority", "HIGH").param("status", "IN_PROGRESS")
                        .with(user(details(member))).with(csrf()))
                .andExpect(redirectedUrl("/all-tasks"));
        mockMvc.perform(multipart("/all-tasks/update")
                        .param("id", task.getId().toString()).param("version", task.getVersion().toString())
                        .param("title", "Изменение постороннего")
                        .param("priority", "HIGH").param("status", "IN_PROGRESS")
                        .with(user(details(outsider))).with(csrf()))
                .andExpect(status().isForbidden());

        entityManager.flush();
        entityManager.clear();
        assertEquals("Изменение команды", taskRepository.findById(task.getId()).orElseThrow().getTitle());
    }

    @Test
    void userCannotCreateTaskForAnotherTeam() throws Exception {
        long countBefore = taskRepository.count();
        mockMvc.perform(multipart("/all-tasks")
                        .param("teamId", team.getId().toString())
                        .param("title", "Задача другой команды").param("priority", "HIGH")
                        .with(user(details(outsider))).with(csrf()))
                .andExpect(status().isForbidden());
        assertEquals(countBefore, taskRepository.count());
    }

    @Test
    void bothTaskListsExposeOnlyTheTeamsMembersAsTeamAssignees() throws Exception {
        createTeamTask("Задача участника", member.getId());
        String teamOptions = "<template[^>]*data-assignees-team=\"" + team.getId() + "\"[^>]*>";
        String memberOption = "<option[^>]*value=\"" + member.getId() + "\"";
        String outsiderOption = "<option[^>]*value=\"" + outsider.getId() + "\"";
        for (String page : new String[]{"/all-tasks", "/user-tasks"}) {
            mockMvc.perform(get(page).with(user(details(member))))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("data-task-team=\"" + team.getId() + "\"")))
                    .andExpect(content().string(matchesPattern("(?s).*" + teamOptions
                            + "(?:(?!</template>).)*" + memberOption + ".*")))
                    .andExpect(content().string(not(matchesPattern("(?s).*" + teamOptions
                            + "(?:(?!</template>).)*" + outsiderOption + ".*"))));
        }
    }

    @Test
    void attachmentRemainsWhenUserIsOutsideTeamOrTaskDoesNotMatch() throws Exception {
        Task task = createTeamTask("Задача с файлом");
        Task otherTask = createTeamTask("Другая задача команды");
        TaskAttachment file = saveAttachment(task, "document.txt");

        mockMvc.perform(get("/attachments/{id}", file.getId()).with(user(details(outsider))))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/attachments/{id}/delete", file.getId())
                        .param("taskId", task.getId().toString())
                        .with(user(details(outsider))).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/attachments/{id}/delete", file.getId())
                        .param("taskId", otherTask.getId().toString())
                        .with(user(details(member))).with(csrf()))
                .andExpect(status().isNotFound());

        assertTrue(attachmentRepository.existsById(file.getId()));
        assertEquals(0, events.stream(FileDeletedEvent.class).count());
        verifyNoInteractions(fileStorageService);
    }

    @Test
    void rendersTaskIdForBothAttachmentsAndMemberCanDownloadAndDelete() throws Exception {
        Task first = createTeamTask("Первая личная выдача", member.getId());
        Task second = createTeamTask("Вторая личная выдача", member.getId());
        TaskAttachment firstFile = saveAttachment(first, "first.txt");
        saveAttachment(second, "second.txt");
        entityManager.clear();

        mockMvc.perform(get("/user-tasks").with(user(details(member))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"taskId\" value=\"" + first.getId() + "\"")))
                .andExpect(content().string(containsString("name=\"taskId\" value=\"" + second.getId() + "\"")));

        byte[] fileBytes = {42};
        when(fileStorageService.downloadFile(firstFile.getS3Key()))
                .thenReturn(new ByteArrayInputStream(fileBytes));
        mockMvc.perform(get("/attachments/{id}", firstFile.getId()).with(user(details(member))))
                .andExpect(status().isOk()).andExpect(content().bytes(fileBytes));
        mockMvc.perform(post("/attachments/{id}/delete", firstFile.getId())
                        .param("taskId", first.getId().toString()).param("returnUrl", "/user-tasks")
                        .with(user(details(member))).with(csrf()))
                .andExpect(redirectedUrl("/user-tasks"));
        assertEquals(1, events.stream(FileDeletedEvent.class).count());
        assertTrue(attachmentRepository.findByTaskId(first.getId()).isEmpty());
    }

    private Task createTeamTask(String title) throws Exception {
        return createTeamTask(title, null);
    }

    private Task createTeamTask(String title, Long artistId) throws Exception {
        mockMvc.perform(multipart("/all-tasks")
                        .param("teamId", team.getId().toString()).param("title", title)
                        .param("priority", "HIGH").param("artistId", artistId == null ? "" : artistId.toString())
                        .with(user(details(owner))).with(csrf()))
                .andExpect(redirectedUrl("/all-tasks"));
        return taskRepository.findByTitleContainingIgnoreCaseOrCommentContainingIgnoreCase(title, title).getFirst();
    }

    private TaskAttachment saveAttachment(Task task, String name) {
        TaskAttachment file = new TaskAttachment();
        file.setTask(task);
        file.setFileName(name);
        file.setContentType("text/plain");
        file.setFileSize(1L);
        file.setS3Key("test/" + name);
        return attachmentRepository.saveAndFlush(file);
    }

    private User saveUser(String name) {
        return userRepository.save(new User("Тест", "Пользователь", name + "@team-test.example",
                "test-password", null, null));
    }

    private CustomUserDetails details(User user) {
        return new CustomUserDetails(user);
    }
}
