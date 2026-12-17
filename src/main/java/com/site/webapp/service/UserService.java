package com.site.webapp.service;


import com.site.webapp.events.AvatarDeletedEvent;
import com.site.webapp.events.UserArchivedEvent;
import com.site.webapp.events.UserRolesChangedEvent;
import com.site.webapp.exception.security.InvalidPasswordException;
import com.site.webapp.exception.user.SelfDeleteException;
import com.site.webapp.exception.user.UserNotFoundException;
import com.site.webapp.exception.user.RoleNotFoundException;
import com.site.webapp.models.ArchivedUser;
import com.site.webapp.models.Role;
import com.site.webapp.models.Task;
import com.site.webapp.models.User;
import com.site.webapp.repo.ArchivedUserRepository;
import com.site.webapp.repo.RoleRepository;
import com.site.webapp.repo.TaskRepository;
import com.site.webapp.repo.UserRepository;
import com.site.webapp.security.CustomUserDetails;
import com.site.webapp.security.NewPassword;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
public class UserService implements UserDetailsService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final TaskRepository taskRepository;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;
    private final ArchivedUserRepository archivedUserRepository;
    private final SessionInvalidationService sessionInvalidationService;

    public UserService(UserRepository userRepository,
                       RoleRepository roleRepository,
                       TaskRepository taskRepository,
                       PasswordEncoder passwordEncoder,
                       ApplicationEventPublisher eventPublisher,
                       ArchivedUserRepository archivedUserRepository,
                       SessionInvalidationService sessionInvalidationService){
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.taskRepository = taskRepository;
        this.passwordEncoder = passwordEncoder;
        this.eventPublisher = eventPublisher;
        this.archivedUserRepository = archivedUserRepository;
        this.sessionInvalidationService = sessionInvalidationService;

    }

    @Transactional
    public User saveRegisteredUser(User user) {
        if(user == null){
            throw new IllegalArgumentException("User cannot be null");
        }
        return userRepository.save(user);
    }


    @Override
    @NonNull
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(@NonNull String email) throws UsernameNotFoundException{
        log.info("Попытка входа пользователя с email: {}", email);

        User user = userRepository.findByEmail(email).orElseThrow(() -> new UserNotFoundException(email));

        log.info("Пользователь {} найден, ID: {}, роли: {}",email, user.getId(), user.getRoles());
        return new CustomUserDetails(user);
    }

    @Transactional(readOnly = true)
    @Cacheable(value = "users", key = "#userId", unless = "#result == null")
    public User findUserById(Long userId){
        log.debug("Поиск пользователя по ID: {}", userId);
        return userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
    }

    public User findByEmail(String email) {
        log.debug("Поиск пользователя по email: {}", email);
        return userRepository.findByEmail(email).orElseThrow(() -> new UserNotFoundException("Пользователь с email " + email + " не найден"));
    }

    public List<User> allUsers(){
        log.debug("Запрос списка всех пользователей");
        List<User> users = userRepository.findAll();
        log.debug("Найдено {} пользователей", users.size());
        return users;
    }

    @Cacheable(value = "roles")
    public List<Role> getAllRoles() {
        log.debug("Запрос списка всех ролей");
        return roleRepository.findAll();
    }

    @Transactional(readOnly = true)
    public List<Task> getFavoriteTasksForUser(String email) {
        log.info("Взятие избранных задач для пользователя с email: {}", email);

        User user = userRepository.findByEmail(email).orElseThrow(() ->new UserNotFoundException(email));

        return new ArrayList<>(user.getFavouriteTasks());
    }

    public long getActiveTaskCount(Long artistId) {
        if (artistId == null) return 0;
        return taskRepository.countByArtistIdAndStatusNotIn(artistId, Task.TaskStatus.INACTIVE);
    }

    @Transactional
    @CacheEvict(value = "users", allEntries = true)
    public void updateUserInfo(Long userId,String firstName,String lastName, Long version){
        log.info("Обновление данных для пользователя ID: {}", userId);
        User user = userRepository.findById(userId).orElseThrow(()->new UserNotFoundException(userId));

        log.debug("Старые данные: {} {}", user.getFirstName(), user.getLastName());
        if (version != null && !version.equals(user.getVersion())) {
            throw new ObjectOptimisticLockingFailureException(User.class, userId);
        }
        user.setFirstName(firstName);
        user.setLastName(lastName);
        userRepository.save(user);
    }

    @Transactional
    @CacheEvict(value = "users", allEntries = true)
    public void updatePassword(Long userId, String oldPassword, String newPassword,String confirmPassword){
        User user = userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException("Пользователь не найден"));

        if (!passwordEncoder.matches(oldPassword, user.getPassword())) {
            log.warn("Неверный текущий пароль для пользователя ID {}", userId);
            throw new InvalidPasswordException("Неверный текущий пароль");
        }

        if (!NewPassword.Validator.meetsPolicy(newPassword)) {
            throw new InvalidPasswordException(NewPassword.MESSAGE);
        }
        if (!newPassword.equals(confirmPassword)) {
            throw new InvalidPasswordException("Новый пароль и подтверждение не совпадают");
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        log.info("Пароль для пользователя ID {} обновлён", userId);
    }

    /**
     * Обновляет роли пользователя с проверкой оптимистичной блокировки.
     * Проверяет версию для предотвращения конфликтов одновременного редактирования.
     */
    @Transactional
    @CacheEvict(value = "users", allEntries = true)
    public void updateUserRoles(Long userId, List<Long> roleIds,Long version) {
        log.info("Обновление ролей для пользователя ID: {}", userId);

        User user = userRepository.findById(userId).orElseThrow(()->new UserNotFoundException(userId));

        if (version != null && !version.equals(user.getVersion())) {
            log.warn("Конфликт версий при обновлении ролей пользователя ID {}: версия в форме {}, в БД {}", userId, version, user.getVersion());
            throw new ObjectOptimisticLockingFailureException(User.class, userId);
        }

        Set<Role> newRoles = new HashSet<>();

        if (roleIds != null && !roleIds.isEmpty()){
            List<Role> foundRoles = roleRepository.findAllById(roleIds);

            if (foundRoles.size() != new HashSet<>(roleIds).size()) {
                throw new RoleNotFoundException("Некоторые из указанных ролей не существуют");
            }

            newRoles.addAll(foundRoles);
        }
        log.debug("Пользователь {}: роли изменены с {} на {}", user.getEmail(), user.getRoles(), newRoles);

        if (!newRoles.equals(user.getRoles())) {
            user.setRoles(newRoles);
            eventPublisher.publishEvent(new UserRolesChangedEvent(user.getEmail()));
        }

        log.info("Роли пользователя ID {} обновлены", userId);
    }


    @Transactional
    @CacheEvict(value = "users", allEntries = true)
    public void softDeleteUser(Long userId, CustomUserDetails initiator){

        if (initiator == null) {
            throw new IllegalArgumentException("Инициатор действия не может быть null");
        }

        log.info("Удаление пользователя с ID: {} пользователем {}", userId, initiator.getUsername() );

        if(Objects.equals(userId, initiator.getId())){
            log.warn("Пользователь {} с id {} пытался удалить себя", initiator.getUsername(), initiator.getId());
            throw new SelfDeleteException("Нельзя удалить самого себя");

        }

        User user = userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));

        if (user.isDeleted()) {
            log.warn("Пользователь ID {} уже деактивирован", userId);
            return;
        }

        user.setDeleted(true);
        userRepository.save(user);

        // Отзываем активные сессии, чтобы удалённый пользователь не мог продолжить работу
        sessionInvalidationService.invalidateSessionsByPrincipal(user.getEmail());

        log.info("Пользователь {} (ID: {}) успешно удален админом {}", user.getEmail(), userId, initiator.getUsername());
    }

    /**
     * Архивирует пользователя с полной анонимизацией данных.
     * Сохраняет копию в ArchivedUser, затем анонимизирует оригинал:
     * - меняет имя на "Ghost User"
     * - меняет email на deleted_user_{id}@deleted.local
     * - удаляет роли и аватар
     * - генерирует случайный пароль
     * Публикует события UserArchivedEvent и AvatarDeletedEvent.
     */
    @Transactional
    @CacheEvict(value = "users", allEntries = true)
    public void archiveUser(Long userId, CustomUserDetails initiator){
        if (initiator == null) {
            throw new IllegalArgumentException("Инициатор действия не может быть null");
        }
        log.info("Архивирование пользователя с ID: {} пользователем {}", userId, initiator.getUsername());

        if (Objects.equals(userId,initiator.getId())){
            log.warn("Пользователь {} с id {} пытался удалить себя", initiator.getUsername(), initiator.getId());
            throw new SelfDeleteException("Нельзя удалить самого себя");
        }

        User user = userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));

        // Отзываем активные сессии до анонимизации email (principal name = прежний email)
        sessionInvalidationService.invalidateSessionsByPrincipal(user.getEmail());

        ArchivedUser archivedUser = new ArchivedUser(user,initiator.getUsername());
        archivedUserRepository.save(archivedUser);

        String avatarS3Key = user.getAvatarS3Key();

        user.setFirstName("Ghost");
        user.setLastName("User");
        user.setEmail("deleted_user_" + user.getId() + "@deleted.local");
        user.setPassword("{noop}DELETED_" + UUID.randomUUID());
        user.getRoles().clear();
        user.setAvatarS3Key(null);
        user.setDeleted(true);

        userRepository.save(user);

        if (avatarS3Key != null && !avatarS3Key.isBlank()) {
            eventPublisher.publishEvent(new AvatarDeletedEvent(userId, avatarS3Key));
        }

        eventPublisher.publishEvent(new UserArchivedEvent(user.getId(), avatarS3Key));
    }


}
