package com.site.webapp.service;

import com.site.webapp.dto.SendInviteDto;
import com.site.webapp.exception.base.BusinessRuleViolationException;
import com.site.webapp.exception.base.EntityAlreadyExistsException;
import com.site.webapp.exception.user.RoleNotFoundException;
import com.site.webapp.models.InviteToken;
import com.site.webapp.models.Role;
import com.site.webapp.repo.InviteTokenRepository;
import com.site.webapp.repo.RoleRepository;
import com.site.webapp.repo.UserRepository;
import com.site.webapp.security.SecurityRoles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
public class InviteService {
    private static final Logger log = LoggerFactory.getLogger(InviteService.class);

    private final InviteTokenRepository inviteTokenRepository;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;

    public InviteService(InviteTokenRepository inviteTokenRepository,
                         UserRepository userRepository,
                         RoleRepository roleRepository) {
        this.inviteTokenRepository = inviteTokenRepository;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
    }

    @Transactional
    public InviteToken createInvite(SendInviteDto dto) {
        // Общая блокировка закрывает гонку и для адресов, для которых ещё нет приглашений.
        roleRepository.lockRoleByName(SecurityRoles.ADMIN)
                .orElseThrow(() -> new RoleNotFoundException("Роль администратора не найдена"));

        String email = dto.getEmail();
        if (userRepository.existsByEmailIgnoreCaseIncludingDeleted(email)) {
            throw new EntityAlreadyExistsException("Для этого адреса уже существует учётная запись");
        }

        Role role = roleRepository.findByName(dto.getRoleName())
                .orElseThrow(() -> new RoleNotFoundException("Выбранная роль не найдена"));
        return inviteTokenRepository.findFirstByEmailIgnoreCaseAndUsedAtIsNullAndExpiresAtAfterOrderByIdDesc(
                        email, LocalDateTime.now())
                .map(invite -> {
                    if (!role.getId().equals(invite.getRole().getId())) {
                        throw new BusinessRuleViolationException(
                                "Для этого адреса уже есть действующее приглашение с другой ролью. "
                                        + "Выберите исходную роль для повторной отправки.");
                    }
                    return invite;
                })
                .orElseGet(() -> inviteTokenRepository.save(InviteToken.create(email, role)));
    }

    @Transactional
    public int deleteExpiredInvites(){
        int countDeletedInvites = inviteTokenRepository.deleteAllByExpiresAtBeforeAndUsedAtIsNull(LocalDateTime.now());
        log.info("Очистка инвайтов: удалено {} просроченных токенов", countDeletedInvites);
        return countDeletedInvites;
    }
}
