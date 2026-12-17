package com.site.webapp.controllers;

import com.site.webapp.exception.file.FileStorageException;
import com.site.webapp.exception.mail.EmailSendException;
import com.site.webapp.models.InviteToken;
import com.site.webapp.models.Permission;
import com.site.webapp.models.Role;
import com.site.webapp.models.Task;
import com.site.webapp.models.TaskAttachment;
import com.site.webapp.models.User;
import com.site.webapp.repo.InviteTokenRepository;
import com.site.webapp.repo.RoleRepository;
import com.site.webapp.repo.TaskAttachmentRepository;
import com.site.webapp.repo.TaskRepository;
import com.site.webapp.repo.UserRepository;
import com.site.webapp.security.CustomUserDetails;
import com.site.webapp.service.EmailService;
import com.site.webapp.service.FileStorageService;
import com.site.webapp.service.UserService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "app.public-base-url=https://example.test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Transactional
class AuditWebFlowsTest {

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository users;
    @Autowired private RoleRepository roles;
    @Autowired private InviteTokenRepository invites;
    @Autowired private TaskRepository tasks;
    @Autowired private TaskAttachmentRepository attachments;
    @Autowired private UserService userService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcIndexedSessionRepository sessions;
    @Autowired private EntityManager entityManager;
    @MockitoBean private FileStorageService storage;
    @MockitoBean private EmailService emailService;

    private MockMvc mvc;
    private User actor;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        actor = users.saveAndFlush(new User("Тест", "Владелец", UUID.randomUUID() + "@example.test",
                "test-password", null, null));
    }

    @Test
    void profileStoresAndServesAvatarFromS3() throws Exception {
        byte[] image = png();
        when(storage.uploadFile(any(), eq("avatars"), eq("png"))).thenReturn("avatars/test.png");
        when(storage.downloadFile("avatars/test.png")).thenReturn(new ByteArrayInputStream(image));

        mvc.perform(multipart("/profile/update-avatar")
                        .file(new MockMultipartFile("avatar", "avatar.png", "image/png", image))
                        .with(user(principal())).with(csrf()))
                .andExpect(redirectedUrl("/profile"));
        entityManager.flush();
        entityManager.clear();
        assertEquals("avatars/test.png", users.findById(actor.getId()).orElseThrow().getAvatarS3Key());
        mvc.perform(get("/profile").with(user(principal()))).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/profile/avatar")));
        mvc.perform(get("/profile/avatar").with(user(principal()))).andExpect(status().isOk())
                .andExpect(content().contentType("image/png")).andExpect(content().bytes(image));
    }

    @Test
    void adminSendsInviteAndGuestCanUseItOnlyOnceWithCsrf() throws Exception {
        actor.setRoles(Set.of(roles.findByName("ROLE_ADMIN").orElseThrow()));
        mvc.perform(get("/admin/invites").with(user(principal()))).andExpect(status().isOk());
        mvc.perform(post("/admin/invites/send").param("email", "invitee@example.test")
                        .param("roleName", "ROLE_EMPLOYEE").with(user(principal())).with(csrf()))
                .andExpect(redirectedUrl("/admin/invites"));
        InviteToken invite = invites.findAll().getFirst();
        verify(emailService).sendInvite("invitee@example.test",
                "https://example.test/registration/invite?token=" + invite.getToken());
        mvc.perform(get("/registration/invite").param("token", invite.getToken())).andExpect(status().isOk());
        mvc.perform(acceptInvite(invite)).andExpect(status().isForbidden());
        mvc.perform(acceptInvite(invite).with(csrf()))
                .andExpect(redirectedUrl("/authorization?registered=true"));
        mvc.perform(acceptInvite(invite).with(csrf())).andExpect(status().isBadRequest());
        InviteToken expired = InviteToken.create("expired@example.test", roles.findByName("ROLE_EMPLOYEE").orElseThrow());
        expired.setExpiresAt(LocalDateTime.now().minusDays(1));
        invites.saveAndFlush(expired);
        mvc.perform(get("/registration/invite").param("token", expired.getToken()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void failingInviteDeliveryKeepsOneLinkForRetry() throws Exception {
        String email = "retry-invite@example.test";
        actor.setRoles(Set.of(roles.findByName("ROLE_ADMIN").orElseThrow()));
        doThrow(new EmailSendException("SMTP failure", new IllegalStateException("synthetic SMTP details")))
                .doNothing().when(emailService).sendInvite(eq(email), anyString());

        var firstResponse = mvc.perform(post("/admin/invites/send").param("email", email)
                        .param("roleName", "ROLE_EMPLOYEE").with(user(principal())).with(csrf()))
                .andExpect(redirectedUrl("/admin/invites"))
                .andExpect(flash().attributeExists("errorMessage", "sendInviteDto", "inviteUrl"))
                .andReturn();
        String inviteUrl = (String) firstResponse.getFlashMap().get("inviteUrl");
        assertEquals(1, invites.count());

        mvc.perform(post("/admin/invites/send").param("email", email)
                        .param("roleName", "ROLE_EMPLOYEE").with(user(principal())).with(csrf()))
                .andExpect(redirectedUrl("/admin/invites"))
                .andExpect(flash().attribute("inviteUrl", inviteUrl));
        assertEquals(1, invites.count());
        verify(emailService, times(2)).sendInvite(email, inviteUrl);
    }

    @Test
    void passwordPolicyRejectsNewWeakPasswordsAndAcceptsLegacyPasswordForChange() throws Exception {
        String oldPassword = "old1";
        actor.setPassword(passwordEncoder.encode(oldPassword));
        users.saveAndFlush(actor);

        mvc.perform(post("/registration").param("firstName", "Тест").param("lastName", "Участник")
                        .param("email", "weak-password@example.test").param("password", oldPassword)
                        .param("confirmPassword", oldPassword).with(csrf()))
                .andExpect(model().attributeHasFieldErrors("userForm", "password"));
        mvc.perform(post("/profile/change-password").param("oldPassword", oldPassword)
                        .param("newPassword", "я".repeat(37)).param("confirmPassword", "я".repeat(37))
                        .with(user(principal())).with(csrf()))
                .andExpect(redirectedUrl("/profile"))
                .andExpect(flash().attributeExists("errorMessage"));
        assertTrue(passwordEncoder.matches(oldPassword, actor.getPassword()));

        String newPassword = "длинная парольная фраза";
        mvc.perform(post("/profile/change-password").param("oldPassword", oldPassword)
                        .param("newPassword", newPassword).param("confirmPassword", newPassword)
                        .with(user(principal())).with(csrf()))
                .andExpect(redirectedUrl("/profile"))
                .andExpect(flash().attributeExists("successMessage"));
        assertTrue(passwordEncoder.matches(newPassword, actor.getPassword()));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void roleChangesRevokeBothSessionsAndExposeAssignedPermissions() {
        Role admin = roles.findByName("ROLE_ADMIN").orElseThrow();
        Role employee = roles.findByName("ROLE_EMPLOYEE").orElseThrow();
        actor.setRoles(Set.of(admin));
        users.saveAndFlush(actor);
        String firstSession = saveSession();
        String secondSession = saveSession();
        userService.updateUserRoles(actor.getId(), List.of(employee.getId()), null);

        assertNull(sessions.findById(firstSession));
        assertNull(sessions.findById(secondSession));
        assertFalse(userService.loadUserByUsername(actor.getEmail()).getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN")));

        Permission permission = new Permission();
        permission.setName("TASK_WRITE");
        Role role = new Role("ROLE_TEST");
        role.setPermissions(Set.of(permission));
        User personal = new User();
        personal.setRoles(Set.of(role));
        assertTrue(new CustomUserDetails(personal).getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("TASK_WRITE")));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void failedSecondAttachmentRollsBackTaskAndCompensatesFirstUpload() throws Exception {
        when(storage.uploadFile(any(), eq("task-attachments"), eq("png")))
                .thenReturn("task-attachments/first.png")
                .thenThrow(new FileStorageException("Ошибка второго файла"));
        long storedBefore = attachments.count();
        mvc.perform(multipart("/all-tasks")
                        .file(new MockMultipartFile("files", "first.png", "image/png", png()))
                        .file(new MockMultipartFile("files", "second.png", "image/png", png()))
                        .param("title", "Задача с ошибкой загрузки").param("priority", "HIGH")
                        .with(user(principal())).with(csrf()));
        assertTrue(tasks.findAllByOwnerIdAndDeletedFalse(actor.getId()).isEmpty());
        assertEquals(storedBefore, attachments.count());
        verify(storage).deleteFile("task-attachments/first.png");
    }

    @Test
    void downloadUsesSafeMediaTypeForLegacyMetadataAndAttachmentDisposition() throws Exception {
        Task task = tasks.saveAndFlush(Task.builder("Вложение", Task.Priority.HIGH, actor.getId()).build());
        TaskAttachment file = new TaskAttachment();
        file.setTask(task);
        file.setFileName("image.png");
        file.setContentType("text/plain");
        file.setS3Key("task-attachments/image.png");
        file.setFileSize(1L);
        attachments.saveAndFlush(file);
        when(storage.downloadFile(file.getS3Key())).thenReturn(new ByteArrayInputStream(new byte[]{1}));
        mvc.perform(get("/attachments/{id}", file.getId()).with(user(principal())))
                .andExpect(status().isOk()).andExpect(content().contentType("image/png"))
                .andExpect(header().string("Content-Disposition", startsWith("attachment")));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder acceptInvite(InviteToken invite) {
        return post("/registration/invite-token").param("token", invite.getToken())
                .param("firstName", "Тест").param("lastName", "Участник")
                .param("password", "test-password").param("confirmPassword", "test-password");
    }

    private String saveSession() {
        return saveSession(sessions);
    }

    private <S extends Session> String saveSession(SessionRepository<S> repository) {
        S session = repository.createSession();
        session.setAttribute(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, actor.getEmail());
        repository.save(session);
        return session.getId();
    }

    private CustomUserDetails principal() {
        return new CustomUserDetails(actor);
    }

    private byte[] png() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB), "png", output);
        return output.toByteArray();
    }
}
