package com.site.webapp.controllers;

import com.site.webapp.dto.SendInviteDto;
import com.site.webapp.exception.base.BusinessRuleViolationException;
import com.site.webapp.exception.base.EntityAlreadyExistsException;
import com.site.webapp.exception.mail.EmailSendException;
import com.site.webapp.exception.user.RoleNotFoundException;
import com.site.webapp.models.InviteToken;
import com.site.webapp.models.Role;
import com.site.webapp.models.User;
import com.site.webapp.security.CustomUserDetails;
import com.site.webapp.service.EmailService;
import com.site.webapp.service.InviteService;
import com.site.webapp.service.UserService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;

@Controller
@RequestMapping("/admin")
public class AdminController extends LoggingController{

    private final UserService userService;
    private final InviteService inviteService;
    private final EmailService emailService;
    private final String publicBaseUrl;

    public AdminController(UserService userService,
                           InviteService inviteService, EmailService emailService,
                           @Value("${app.public-base-url:http://localhost:1024}") String publicBaseUrl) {
        this.userService = userService;
        this.inviteService = inviteService;
        this.emailService = emailService;
        this.publicBaseUrl = publicBaseUrl;
    }

    @GetMapping
    public String userList(Model model) {
        log.info("Администратор {} открыл панель управления",getCurrentUserEmail());

        List<User> users = userService.allUsers();
        List<Role> allRoles = userService.getAllRoles();
        log.debug("Найдено {} пользователей",users.size());

        model.addAttribute("users", users);
        model.addAttribute("allRoles", allRoles);
        return "admin";

    }

    @GetMapping("/invites")
    public String showInvitePage(Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        if (!model.containsAttribute("sendInviteDto")) {
            model.addAttribute("sendInviteDto", new SendInviteDto());
        }
        model.addAttribute("roles", userService.getAllRoles());
        return "admin/invites";
    }

    @PostMapping("/invites/send")
    public String sendInvite(@Valid @ModelAttribute("sendInviteDto") SendInviteDto sendInviteDto,
                             BindingResult bindingResult,
                             RedirectAttributes redirectAttributes) {

        if (bindingResult.hasErrors()) {
            redirectAttributes.addFlashAttribute("org.springframework.validation.BindingResult.sendInviteDto", bindingResult);
            redirectAttributes.addFlashAttribute("sendInviteDto", sendInviteDto);
            return "redirect:/admin/invites";
        }

        InviteToken invite;
        try {
            invite = inviteService.createInvite(sendInviteDto);
        } catch (BusinessRuleViolationException | EntityAlreadyExistsException | RoleNotFoundException exception) {
            redirectAttributes.addFlashAttribute("errorMessage", exception.getMessage());
            redirectAttributes.addFlashAttribute("sendInviteDto", sendInviteDto);
            return "redirect:/admin/invites";
        }

        String inviteUrl = UriComponentsBuilder.fromUriString(publicBaseUrl)
                .path("/registration/invite").queryParam("token", invite.getToken()).build().toUriString();
        redirectAttributes.addFlashAttribute("inviteUrl", inviteUrl);
        try {
            emailService.sendInvite(invite.getEmail(), inviteUrl);
            redirectAttributes.addFlashAttribute("inviteDelivered", true);
        } catch (EmailSendException exception) {
            log.warn("Не удалось доставить приглашение ID {}", invite.getId());
            redirectAttributes.addFlashAttribute("sendInviteDto", sendInviteDto);
            redirectAttributes.addFlashAttribute("errorMessage", "Не удалось отправить письмо. "
                    + "Повторите отправку или передайте ссылку получателю.");
        }

        return "redirect:/admin/invites";
    }

    @PostMapping("/update-roles")
    @PreAuthorize("hasRole('ADMIN')")
    public String editUsersRole(@RequestParam Long userId,
                                @RequestParam(required = false) List<Long> roleIds,
                                @RequestParam(required = false) Long version,
                                @AuthenticationPrincipal CustomUserDetails currentAdmin,
                                RedirectAttributes redirectAttributes){
        log.info("Администратор {} изменяет роли пользователя ID: {}", getCurrentUserEmail(), userId);

        userService.updateUserRoles(userId,roleIds,version);

        redirectAttributes.addFlashAttribute("success", "Роли пользователя ID " + userId + " обновлены");
        log.info("Роли пользователя ID {} обновлены", userId);
        return "redirect:/admin";

    }

    @PostMapping("/soft-delete")
    @PreAuthorize("hasRole('ADMIN')")
    public String softDeleteUser(@RequestParam Long userId,@AuthenticationPrincipal CustomUserDetails currentAdmin) {
        log.info("Администратор {} удаляет пользователя ID: {}", currentAdmin.getUsername(), userId);
        userService.softDeleteUser(userId, currentAdmin);
        return "redirect:/admin";
    }

    @PostMapping("/archive")
    @PreAuthorize("hasRole('ADMIN')")
    public String archiveUser(@RequestParam Long userId,@AuthenticationPrincipal CustomUserDetails currentAdmin){
        log.info("Администратор {} архивирует пользователя ID: {}", currentAdmin.getUsername(), userId);
        userService.archiveUser(userId, currentAdmin);
        return "redirect:/admin";
    }

}
