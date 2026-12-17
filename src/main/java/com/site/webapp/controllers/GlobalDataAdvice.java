package com.site.webapp.controllers;

import com.site.webapp.models.Notification;
import com.site.webapp.repo.NotificationRepository;
import com.site.webapp.security.CustomUserDetails;
import com.site.webapp.service.UserAvatarService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.util.List;

@ControllerAdvice
public class GlobalDataAdvice extends LoggingController{

    private final NotificationRepository notificationRepository;
    private final UserAvatarService userAvatarService;

    public GlobalDataAdvice(NotificationRepository notificationRepository, UserAvatarService userAvatarService) {
        this.notificationRepository = notificationRepository;
        this.userAvatarService = userAvatarService;
    }


    @ModelAttribute
    public void addGlobalAttributes(@AuthenticationPrincipal CustomUserDetails currentUser, Model model) {
        if (currentUser != null) {
            log.trace("Наполнение глобальной модели для пользователя: {}", currentUser.getUsername());

            model.addAttribute("hasAvatar", userAvatarService.hasAvatar(currentUser.getId()));
            model.addAttribute("currentUserName", currentUser.getFirstName());
            model.addAttribute("currentUserEmail", currentUser.getUsername());

            long unreadCount = notificationRepository.countByUserIdAndReadFalse(currentUser.getId());
            List<Notification> lastNotifications = notificationRepository.findTop5ByUserIdOrderByCreatedAtDesc(currentUser.getId());

            model.addAttribute("notificationsCount", unreadCount);
            model.addAttribute("lastNotifications", lastNotifications);

            log.debug("Загружен хедер для {}: непрочитанных уведомлений - {}", currentUser.getUsername(), unreadCount);
        }
    }

}
