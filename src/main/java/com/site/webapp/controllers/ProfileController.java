package com.site.webapp.controllers;

import com.site.webapp.dto.ChangePasswordDto;
import com.site.webapp.dto.ChangeProfileDto;
import com.site.webapp.dto.ResourceDownloadDto;
import com.site.webapp.exception.file.AvatarNotFoundException;
import com.site.webapp.exception.file.FileStorageException;
import com.site.webapp.exception.file.FileUploadException;
import com.site.webapp.models.User;
import com.site.webapp.security.CustomUserDetails;
import com.site.webapp.service.UserService;
import com.site.webapp.service.UserAvatarService;
import jakarta.validation.Valid;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/profile")
public class ProfileController extends LoggingController {
    private final UserService userService;
    private final UserAvatarService userAvatarService;

    public ProfileController(UserService userService, UserAvatarService userAvatarService) {
        this.userService = userService;
        this.userAvatarService = userAvatarService;
    }

    @GetMapping
    public String profile(@AuthenticationPrincipal CustomUserDetails currentUser, Model model) {

//    if (currentUser == null) return "redirect:/authorization";
        User freshUser = userService.findUserById(currentUser.getId());

        log.info("Пользователь {} открыл свой профиль", getCurrentUserEmail());
        model.addAttribute("user", freshUser);

        return "profile";
    }

    @PostMapping("/update-info")
    public String updateProfile(@AuthenticationPrincipal CustomUserDetails currentUser,
                                @Valid @ModelAttribute ChangeProfileDto changeProfileDto,
                                BindingResult bindingResult,
                                RedirectAttributes redirectAttributes) {
//        if (currentUser == null) return "redirect:/authorization";

        if (bindingResult.hasErrors()) {
            redirectAttributes.addFlashAttribute("org.springframework.validation.BindingResult.changeProfileDto", bindingResult);
            redirectAttributes.addFlashAttribute("changeProfileDto", changeProfileDto);
            return "redirect:/profile";
        }

        log.info("Пользователь {} обновляет данные", currentUser.getUsername());

        userService.updateUserInfo(currentUser.getId(),changeProfileDto.getFirstName(),changeProfileDto.getLastName(),changeProfileDto.getVersion());
        redirectAttributes.addFlashAttribute("successMessage", "Профиль успешно обновлен!");
        return "redirect:/profile";

    }

    @PostMapping("/change-password")
    public String changePassword(@AuthenticationPrincipal CustomUserDetails currentUser,
                                 @Valid @ModelAttribute ChangePasswordDto changePasswordDto,
                                 BindingResult bindingResult,
                                 RedirectAttributes redirectAttributes) {
//        if (currentUser == null) return "redirect:/authorization";

        if (bindingResult.hasErrors()) {
            redirectAttributes.addFlashAttribute("org.springframework.validation.BindingResult.changePasswordDto", bindingResult);
            redirectAttributes.addFlashAttribute("changePasswordDto", changePasswordDto);
            return "redirect:/profile";
        }

        userService.updatePassword(
                currentUser.getId(),
                changePasswordDto.getOldPassword(),
                changePasswordDto.getNewPassword(),
                changePasswordDto.getConfirmPassword()
        );

        redirectAttributes.addFlashAttribute("successMessage", "Пароль успешно изменен!");
        return "redirect:/profile";
    }

    @PostMapping("/update-avatar")
    public String updateAvatar(@AuthenticationPrincipal CustomUserDetails currentUser,
                               @RequestParam("avatar") MultipartFile file,
                               RedirectAttributes redirectAttributes){

//        if (currentUser == null) return "redirect:/authorization";

        log.info("Пользователь {} обновляет аватарку", currentUser.getUsername());

        if (file.isEmpty()) {
            redirectAttributes.addFlashAttribute("error", "Файл не выбран");
            return "redirect:/profile";
        }

        try {
            userAvatarService.uploadAvatar(currentUser.getId(), file);
            redirectAttributes.addFlashAttribute("successMessage", "Аватар успешно обновлён");
        } catch (FileUploadException exception) {
            redirectAttributes.addFlashAttribute("error", exception.getMessage());
        } catch (FileStorageException exception) {
            redirectAttributes.addFlashAttribute("error", "Хранилище аватаров временно недоступно");
        }
        return "redirect:/profile";

    }

    @GetMapping("/avatar")
    public ResponseEntity<InputStreamResource> avatar(@AuthenticationPrincipal CustomUserDetails currentUser) {
        try {
            ResourceDownloadDto avatar = userAvatarService.downloadAvatar(currentUser.getId());
            return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                    .contentType(MediaType.parseMediaType(avatar.contentType()))
                    .body(new InputStreamResource(avatar.inputStream()));
        } catch (AvatarNotFoundException exception) {
            return ResponseEntity.notFound().build();
        }
    }
}
