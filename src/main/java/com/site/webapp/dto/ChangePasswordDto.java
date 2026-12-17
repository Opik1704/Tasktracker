package com.site.webapp.dto;

import jakarta.validation.constraints.NotBlank;
import com.site.webapp.security.NewPassword;

/**
 * DTO для смены пароля пользователя.
 * Требует старый пароль для подтверждения и новый с подтверждением.
 * Валидация:
 * - Старый пароль: обязателен
 * - Новый пароль: минимум 4 символа
 * - Подтверждение: обязательно и должно совпадать с новым
 */

public class ChangePasswordDto {
    @NotBlank(message =  "Введите Старый пароль")
    private String oldPassword;

    @NotBlank(message =  "Введите новый пароль")
    @NewPassword
    private String newPassword;

    @NotBlank(message =  "Подтвердите новый пароль")
    private String confirmPassword;

    public String getOldPassword() {
        return oldPassword;
    }
    public void setOldPassword(String oldPassword){
        this.oldPassword = oldPassword;
    }
    public void setNewPassword(String newPassword){
        this.newPassword = newPassword;
    }
    public String getNewPassword() {
        return newPassword;
    }
    public String getConfirmPassword(){
        return confirmPassword;
    }
    public void setConfirmPassword(String confirmPassword){
        this.confirmPassword = confirmPassword;
    }
}
