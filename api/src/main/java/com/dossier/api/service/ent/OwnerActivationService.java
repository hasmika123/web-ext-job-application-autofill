package com.dossier.api.service.ent;

import com.dossier.api.domain.User;
import com.dossier.api.domain.enumeration.OrgMemberStatus;
import com.dossier.api.domain.enumeration.OrgRole;
import com.dossier.api.domain.org.OrgMember;
import com.dossier.api.repository.UserRepository;
import com.dossier.api.repository.org.OrgMemberRepository;
import com.dossier.api.service.UserService;
import com.dossier.api.service.org.OrgAuditService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The owner-only activation seam for platform-created organizations. A reset-key-shaped secret is stored on the newly created account,
 * sent only in the organization's own branded e-mail, and consumed while its row is locked. The current tenant and the active OWNER seat
 * are checked before the password is changed, so the link cannot be spent on another organization. Separate-account owners require
 * their tenant host; a legacy shared account can use the platform fallback only when it has exactly one active OWNER seat.
 */
@Service
public class OwnerActivationService {

    public enum Finish { NOT_OWNER_ACTIVATION, COMPLETED, INVALID }

    private final UserRepository users;
    private final OrgMemberRepository members;
    private final UserService userService;
    private final OrgAuditService audit;

    public OwnerActivationService(UserRepository users, OrgMemberRepository members, UserService userService, OrgAuditService audit) {
        this.users = users;
        this.members = members;
        this.userService = userService;
        this.audit = audit;
    }

    /** Issues or rotates the one-time key. The returned token must be kept inside the post-commit e-mail callback. */
    @Transactional
    public UserService.OwnerActivation issue(User user, Instant expiresAt) {
        return userService.issueOwnerActivation(user, expiresAt);
    }

    /**
     * Finishes an owner activation. A reset key belonging to a normal password reset is deliberately left to the existing reset flow;
     * a key attached to an account still holding the temporary-password flag is treated as an owner activation and cannot fall through.
     */
    @Transactional
    public Finish finish(String token, String newPassword) {
        if (token == null || token.isBlank() || !token.startsWith(UserService.OWNER_ACTIVATION_KEY_PREFIX)) return Finish.NOT_OWNER_ACTIVATION;
        Optional<User> found = users.findOneByResetKeyForUpdate(token);
        if (found.isEmpty()) return Finish.NOT_OWNER_ACTIVATION;

        User user = found.orElseThrow();
        if (!user.isPasswordChangeRequired() || user.getPasswordTempExpiresAt() == null) return Finish.NOT_OWNER_ACTIVATION;

        Long orgId = activationOrgId(user);
        if (orgId == null) return Finish.INVALID;
        if (!userStillWithinWindow(user)) return Finish.INVALID;
        if (user.getOrgId() != null && !orgId.equals(user.getOrgId())) return Finish.INVALID;

        OrgMember seat = activeOwnerSeat(orgId, user.getId()).orElse(null);
        if (seat == null) return Finish.INVALID;

        userService.completeOwnerActivation(user, newPassword);
        audit.record(
            orgId,
            user.getLogin(),
            OrgRole.OWNER,
            OrgAuditService.OWNER_ACTIVATION,
            OrgAuditService.TARGET_MEMBER,
            user.getLogin(),
            String.valueOf(seat.getId()),
            "owner chose an organization password",
            null,
            null,
            null,
            "HIGH"
        );
        return Finish.COMPLETED;
    }

    private Long activationOrgId(User user) {
        Optional<TenantContext> current = TenantContextHolder.current();
        if (current.isPresent()) {
            TenantContext context = current.orElseThrow();
            if (context.isTenant() && context.orgId() != null) return context.orgId();
            if (!context.isPlatform() || user.getOrgId() != null) return null;
        } else if (user.getOrgId() != null) {
            return null;
        }
        List<OrgMember> seats = members.findMine(user.getId()).stream().filter(this::isActiveOwner).toList();
        return seats.size() == 1 ? seats.get(0).getOrgId() : null;
    }

    private Optional<OrgMember> activeOwnerSeat(Long orgId, Long userId) {
        return members
            .findByOrgIdAndUserIdAndStatusIn(orgId, userId, List.of(OrgMemberStatus.ACTIVE))
            .stream()
            .filter(this::isActiveOwner)
            .findFirst();
    }

    private boolean isActiveOwner(OrgMember member) {
        return member != null && member.getStatus() == OrgMemberStatus.ACTIVE && member.getRole() == OrgRole.OWNER;
    }

    private static boolean userStillWithinWindow(User user) {
        return user.getPasswordTempExpiresAt().isAfter(Instant.now());
    }
}
