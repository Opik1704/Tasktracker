package com.site.webapp.service;

import com.site.webapp.dto.AcceptInviteDto;
import com.site.webapp.dto.RegistrationDto;
import com.site.webapp.exception.security.InvalidInviteTokenException;
import com.site.webapp.exception.user.RoleNotFoundException;
import com.site.webapp.exception.user.UserAlreadyExistsException;
import com.site.webapp.models.InviteToken;
import com.site.webapp.models.Role;
import com.site.webapp.models.User;
import com.site.webapp.repo.InviteTokenRepository;
import com.site.webapp.repo.RoleRepository;
import com.site.webapp.repo.UserRepository;
import com.site.webapp.security.SecurityRoles;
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

        log.debug("Попытка стандартной регистрации пользователя с email: {}", registrationDto.getEmail());

        if(userRepository.existsByEmail(registrationDto.getEmail())){
            throw new UserAlreadyExistsException("User with email " + registrationDto.getEmail() + " already exists");
        }

        // Удалённый/архивированный аккаунт с тем же email не может быть зарегистрирован повторно
        if (userRepository.findByEmailIncludingDeleted(registrationDto.getEmail()).isPresent()) {
            log.warn("Попытка регистрации на email удалённого пользователя: {}", registrationDto.getEmail());
            throw new UserAlreadyExistsException("Аккаунт с email " + registrationDto.getEmail() + " был удалён. Обратитесь к администратору.");
        }

        User user = new User();
        user.setEmail(registrationDto.getEmail());
        user.setPassword(passwordEncoder.encode(registrationDto.getPassword()));
        user.setFirstName(registrationDto.getFirstName());
        user.setLastName(registrationDto.getLastName());

        Role employeeRole = roleRepository.findByName(SecurityRoles.EMPLOYEE)
                .orElseThrow(() -> new RoleNotFoundException("EMPLOYEE role not found"));
        user.setRoles(Set.of(employeeRole));

        User savedUser = userService.saveRegisteredUser(user);
        log.info("Успешно зарегистрирован новый стандартный пользователь ID {} ({})", savedUser.getId(), savedUser.getEmail());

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
        log.info("Успешно создан новый аккаунт через OAuth2 ({}) ID {} ({})", provider, savedUser.getId(), savedUser.getEmail());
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

        if (userRepository.existsByEmail(invite.getEmail())) {
            log.warn("Попытка регистрации по инвайту на уже существующий email: {}", invite.getEmail());
            throw new UserAlreadyExistsException("Пользователь с email " + invite.getEmail() + " уже существует");
        }

        if (userRepository.findByEmailIncludingDeleted(invite.getEmail()).isPresent()) {
            log.warn("Попытка регистрации по инвайту на email удалённого пользователя: {}", invite.getEmail());
            throw new UserAlreadyExistsException("Аккаунт с email " + invite.getEmail() + " был удалён. Обратитесь к администратору.");
        }

        User user = new User();
        user.setEmail(invite.getEmail());
        user.setPassword(passwordEncoder.encode(registrationDto.getPassword()));
        user.setFirstName(registrationDto.getFirstName());
        user.setLastName(registrationDto.getLastName());

        Role defaultRole = roleRepository.findByName(SecurityRoles.EMPLOYEE)
                .orElseThrow(() -> new RoleNotFoundException("EMPLOYEE role not found"));

        Role roleToAssign = invite.getRole() != null ? invite.getRole() : defaultRole;

        user.setRoles(Set.of(roleToAssign));

        User savedUser = userService.saveRegisteredUser(user);

        invite.setUsedAt(LocalDateTime.now());
        inviteTokenRepository.save(invite);
        log.info("Пользователь ID {} ({}) успешно зарегистрирован по токену инвайта", savedUser.getId(), savedUser.getEmail());
        return savedUser;
    }
}
