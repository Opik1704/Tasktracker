package com.site.webapp.controllers;

import com.site.webapp.dto.AcceptInviteDto;
import com.site.webapp.dto.RegistrationDto;
import com.site.webapp.exception.security.InvalidInviteTokenException;
import com.site.webapp.exception.user.UserAlreadyExistsException;
import com.site.webapp.service.RegistrationService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import jakarta.validation.Valid;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequestMapping("/registration")
public class RegistrationController extends LoggingController {

    private final RegistrationService registrationService;

    public RegistrationController(RegistrationService registrationService) {
        this.registrationService = registrationService;
    }

    @GetMapping
    public String registration(Model model){
        log.info("Открыта страница регистрации");
        model.addAttribute("userForm",new RegistrationDto());
        return "registration";
    }

    @PostMapping
    public String standartRegistration(@Valid @ModelAttribute("userForm") RegistrationDto registrationDto, BindingResult bindingResult){

        if (registrationDto.getPassword() != null && !registrationDto.getPassword().equals(registrationDto.getConfirmPassword())) {
            bindingResult.rejectValue("confirmPassword", "error.userForm", "Пароли не совпадают");
        }

        if(bindingResult.hasErrors()){
            log.warn("Ошибки валидации при стандартной регистрации. Количество: {}", bindingResult.getErrorCount());
            return "registration";
        }

        registrationService.registerStandartUser(registrationDto);

        log.info("Пользователь {} успешно зарегистрирован", registrationDto.getEmail());

        return "redirect:/authorization?registered=true";
    }


    @GetMapping("/invite")
    public String showInvite(@RequestParam String token, Model model, HttpServletResponse response) {
        protectInvitePage(response);
        if (!registrationService.isInviteUsable(token)) {
            return invalidInvite(model, response);
        }
        AcceptInviteDto form = new AcceptInviteDto();
        form.setToken(token);
        model.addAttribute("inviteForm", form);
        return "invite";
    }

    @PostMapping("/invite-token")
    public String inviteRegistration(@Valid @ModelAttribute("inviteForm") AcceptInviteDto dto,
                                     BindingResult bindingResult, Model model, HttpServletResponse response) {
        protectInvitePage(response);
        if (dto.getToken() == null || !registrationService.isInviteUsable(dto.getToken())) {
            return invalidInvite(model, response);
        }
        if (dto.getPassword() != null && !dto.getPassword().equals(dto.getConfirmPassword())) {
            bindingResult.rejectValue("confirmPassword", "error.inviteForm", "Пароли не совпадают");
        }
        if(bindingResult.hasErrors()){
            return "invite";
        }

        try {
            registrationService.registerByInviteToken(dto.getToken(), dto);
        } catch (InvalidInviteTokenException | UserAlreadyExistsException exception) {
            return invalidInvite(model, response);
        }
        return "redirect:/authorization?registered=true";
    }

    private void protectInvitePage(HttpServletResponse response) {
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Cache-Control", "no-store");
    }

    private String invalidInvite(Model model, HttpServletResponse response) {
        response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
        model.addAttribute("invalidInvite", true);
        return "invite";
    }
}
