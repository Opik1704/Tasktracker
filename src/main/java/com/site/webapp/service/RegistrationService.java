package com.site.webapp.service;

import com.site.webapp.dto.AcceptInviteDto;
import com.site.webapp.dto.RegistrationDto;
import com.site.webapp.exception.security.InvalidInviteTokenException;
import com.site.webapp.exception.security.InvalidPasswordException;
import com.site.webapp.exception.user.RoleNotFoundException;
import com.site.webapp.exception.user.UserAlreadyExistsException;
import com.site.webapp.models.InviteToken;
import com.site.webapp.models.Role;
import com.site.webapp.models.User;
import com.site.webapp.repo.InviteTokenRepository;
import com.site.webapp.repo.RoleRepository;
import com.site.webapp.repo.UserRepository;
import com.site.webapp.security.SecurityRoles;
import com.site.webapp.security.NewPassword;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;


@Service
public class RegistrationService {

    private static final Logger log = LoggerFactory.getLogger(RegistrationService.class);


    private final UserService userService;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final InviteTokenRepository inviteTokenRepository;
    private final PasswordEncoder passwordEncoder;

    public RegistrationService(UserService userService,
                               UserRepository userRepository,
                               RoleRepository roleRepository,
                               InviteTokenRepository inviteTokenRepository,
                               PasswordEncoder passwordEncoder) {
        this.userService = userService;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.inviteTokenRepository = inviteTokenRepository;
        this.passwordEncoder = passwordEncoder;
    }


    @Transactional
    public User registerStandartUser(RegistrationDto registrationDto){

        if(registrationDto == null){
            throw new IllegalArgumentException("RegistrationDto cannot be null");
        }

        if(userRepository.existsByEmail(registrationDto.getEmail())){
            throw new UserAlreadyExistsException("Пользователь с этим адресом уже зарегистрирован");
        }

        // Удалённый/архивированный аккаунт с тем же email не может быть зарегистрирован повторно
        if (userRepository.findByEmailIncludingDeleted(registrationDto.getEmail()).isPresent()) {
            throw new UserAlreadyExistsException("Аккаунт с этим адресом был удалён. Обратитесь к администратору.");
        }

        User user = new User();
        user.setEmail(registrationDto.getEmail());
        user.setPassword(encodeNewPassword(registrationDto.getPassword(), registrationDto.getConfirmPassword()));
        user.setFirstName(registrationDto.getFirstName());
        user.setLastName(registrationDto.getLastName());

        Role employeeRole = roleRepository.findByName(SecurityRoles.EMPLOYEE)
                .orElseThrow(() -> new RoleNotFoundException("EMPLOYEE role not found"));
        user.setRoles(Set.of(employeeRole));

        User savedUser = userService.saveRegisteredUser(user);
        log.info("Зарегистрирован пользователь ID {}", savedUser.getId());

        return savedUser;
    }


    @Transactional
    public User registerOAuth2User(OAuth2User oAuth2User, String provider){
        String email = oAuth2User.getAttribute("email");
        String subject = oAuth2User.getAttribute("sub");
        if (!"google".equals(provider) || subject == null || subject.isBlank() || subject.length() > 255
                || email == null || email.isBlank() || email.length() > 255
                || !Boolean.TRUE.equals(oAuth2User.getAttribute("email_verified"))) {
            throw new OAuth2AuthenticationException(new OAuth2Error("unverified_google_account"));
        }
        email = email.strip().toLowerCase(Locale.ROOT);

        Optional<User> existingUser = userRepository.findByGoogleSubject(subject);
        if (existingUser.isPresent()) {
            return existingUser.get();
        }

        if (userRepository.existsGoogleSubjectIncludingDeleted(subject)
                || userRepository.findByEmailIncludingDeleted(email).isPresent()) {
            throw new UserAlreadyExistsException("Этот аккаунт уже зарегистрирован. Используйте исходный способ входа.");
        }

        User user = new User();
        user.setEmail(email);
        user.setGoogleSubject(subject);
        user.setFirstName(googleName(oAuth2User.getAttribute("given_name"), "Google"));
        user.setLastName(googleName(oAuth2User.getAttribute("family_name"), "Пользователь"));

        user.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));

        Role employeeRole = roleRepository.findByName(SecurityRoles.EMPLOYEE)
                .orElseThrow(() -> new RoleNotFoundException("EMPLOYEE role not found"));
        user.setRoles(Set.of(employeeRole));

        User savedUser = userRepository.save(user);
        log.info("Создан аккаунт через OAuth2 для пользователя ID {}", savedUser.getId());
        return savedUser;
    }

    private String googleName(String value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String name = value.strip();
        return name.length() >= 2 && name.length() <= 50 ? name : fallback;
    }


    @Transactional(readOnly = true)
    public boolean isInviteUsable(String token) {
        return inviteTokenRepository.findByToken(token).filter(InviteToken::isValid).isPresent();
    }

    @Transactional
    public User registerByInviteToken(String tokenValue, AcceptInviteDto registrationDto) {
        InviteToken invite = inviteTokenRepository.findByTokenForUpdate(tokenValue)
                .filter(InviteToken::isValid)
                .orElseThrow(() -> new InvalidInviteTokenException("Приглашение недействительно или уже использовано"));

        if (userRepository.existsByEmailIgnoreCaseIncludingDeleted(invite.getEmail())) {
            log.warn("Отклонено погашение приглашения ID {} для существующей учётной записи", invite.getId());
            throw new UserAlreadyExistsException("Для этого адреса уже существует учётная запись");
        }

        User user = new User();
        user.setEmail(invite.getEmail());
        user.setPassword(encodeNewPassword(registrationDto.getPassword(), registrationDto.getConfirmPassword()));
        user.setFirstName(registrationDto.getFirstName());
        user.setLastName(registrationDto.getLastName());

        Role defaultRole = roleRepository.findByName(SecurityRoles.EMPLOYEE)
                .orElseThrow(() -> new RoleNotFoundException("EMPLOYEE role not found"));

        Role roleToAssign = invite.getRole() != null ? invite.getRole() : defaultRole;

        user.setRoles(Set.of(roleToAssign));

        User savedUser = userService.saveRegisteredUser(user);

        invite.setUsedAt(LocalDateTime.now());
        inviteTokenRepository.save(invite);
        log.info("Пользователь ID {} зарегистрирован по приглашению ID {}", savedUser.getId(), invite.getId());
        return savedUser;
    }

    private String encodeNewPassword(String password, String confirmation) {
        if (!NewPassword.Validator.meetsPolicy(password)) {
            throw new InvalidPasswordException(NewPassword.MESSAGE);
        }
        if (!password.equals(confirmation)) {
            throw new InvalidPasswordException("Пароли не совпадают");
        }
        return passwordEncoder.encode(password);
    }
}
