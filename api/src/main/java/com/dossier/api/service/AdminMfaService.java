package com.dossier.api.service;

import com.dossier.api.domain.AdminMfaChallenge;
import com.dossier.api.repository.AdminMfaChallengeRepository;
import com.dossier.api.repository.UserRepository;
import com.dossier.api.security.AuthoritiesConstants;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin email-OTP MFA (Phase 9.X.3). After a correct password, an admin (when MFA is enabled) is
 * emailed a 6-digit code; submitting it completes sign-in. OFF by default
 * ({@code dossier.admin.mfa-enabled}); ships dormant so it can't lock anyone out on deploy.
 *
 * Safety rails: an admin with no email on file is NOT challenged (the caller logs in normally),
 * codes are single-use, expire quickly, and lock after a few wrong attempts.
 */
@Service
@Transactional
public class AdminMfaService {

    private static final Logger LOG = LoggerFactory.getLogger(AdminMfaService.class);
    private static final int MAX_ATTEMPTS = 5;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String PURPOSE_LOGIN = "LOGIN";
    private static final String PURPOSE_BREAK_GLASS = "BREAK_GLASS";

    /** Claims stashed at challenge time so post-verify token issuance matches a normal login. */
    public record VerifiedClaims(String login, String authorities, Long userId) {}

    /** Opaque step-up handle and its server-side expiry. The code itself is only emailed. */
    public record Challenge(String token, Instant expiresAt) {}

    private final AdminMfaChallengeRepository repository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final MailService mailService;
    private final boolean mfaEnabled;
    private final long ttlSeconds;
    private final long stepUpTtlSeconds;

    public AdminMfaService(
        AdminMfaChallengeRepository repository,
        UserRepository userRepository,
        PasswordEncoder passwordEncoder,
        MailService mailService,
        @Value("${dossier.admin.mfa-enabled:false}") boolean mfaEnabled,
        @Value("${dossier.admin.mfa-code-ttl-seconds:600}") long ttlSeconds,
        @Value("${dossier.admin.breakglass-mfa-code-ttl-seconds:300}") long stepUpTtlSeconds
    ) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.mailService = mailService;
        this.mfaEnabled = mfaEnabled;
        this.ttlSeconds = ttlSeconds;
        this.stepUpTtlSeconds = stepUpTtlSeconds;
    }

    /** True when MFA is enabled AND the just-authenticated principal is an admin. */
    public boolean shouldChallenge(String authorities) {
        return mfaEnabled && authorities != null && authorities.contains(AuthoritiesConstants.ADMIN);
    }

    /**
     * Create + email an OTP challenge. Returns the opaque mfaToken, or empty if the admin has no
     * email on file (in which case the caller should sign them in normally — never lock out).
     */
    public Optional<String> startChallenge(String login, Long userId, String authorities) {
        return createChallenge(login, userId, authorities, PURPOSE_LOGIN, "Your Kiwiply admin sign-in code", ttlSeconds).map(Challenge::token);
    }

    /**
     * Create a challenge specifically for a sensitive support-access grant. It is separate from
     * the login challenge so a token cannot be exchanged for a second login session, or vice versa.
     */
    public Optional<Challenge> startStepUpChallenge(String login, Long userId) {
        return createChallenge(login, userId, AuthoritiesConstants.ADMIN, PURPOSE_BREAK_GLASS, "Your Kiwiply support access code", stepUpTtlSeconds);
    }

    private Optional<Challenge> createChallenge(String login, Long userId, String authorities, String purpose, String subject, long challengeTtlSeconds) {
        String email = userRepository.findOneByLogin(login).map(u -> u.getEmail()).orElse(null);
        if (email == null || email.isBlank()) {
            LOG.warn("Admin MFA enabled but '{}' has no email — skipping the OTP challenge.", login);
            return Optional.empty();
        }
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        AdminMfaChallenge c = new AdminMfaChallenge();
        c.setMfaToken(UUID.randomUUID().toString());
        c.setLogin(login);
        c.setUserId(userId);
        c.setAuthorities(authorities);
        c.setPurpose(purpose);
        c.setCodeHash(passwordEncoder.encode(code));
        c.setExpiresAt(Instant.now().plusSeconds(challengeTtlSeconds));
        c.setAttempts(0);
        repository.save(c);

        long minutes = Math.max(1, challengeTtlSeconds / 60);
        String html =
            "<p>" + subject + ":</p>" +
            "<p style=\"font-size:22px;font-weight:bold;letter-spacing:3px\">" + code + "</p>" +
            "<p style=\"color:#888;font-size:12px\">It expires in " + minutes + " minute(s). If you didn't try to sign in, ignore this email and consider changing your password.</p>";
        mailService.sendEmail(email, subject, html, false, true);
        LOG.info("Issued an admin MFA challenge for '{}' (purpose={}).", login, purpose);
        return Optional.of(new Challenge(c.getMfaToken(), c.getExpiresAt()));
    }

    /** Verify a submitted code. On success the challenge is consumed and the claims returned. */
    public Optional<VerifiedClaims> verify(String mfaToken, String code) {
        return verifyExpected(mfaToken, code, null, PURPOSE_LOGIN);
    }

    /** Verify a fresh, purpose-bound code for the currently authenticated admin. */
    public Optional<VerifiedClaims> verifyStepUp(String login, String mfaToken, String code) {
        return verifyExpected(mfaToken, code, login, PURPOSE_BREAK_GLASS);
    }

    private Optional<VerifiedClaims> verifyExpected(String mfaToken, String code, String expectedLogin, String expectedPurpose) {
        if (mfaToken == null || code == null) {
            return Optional.empty();
        }
        AdminMfaChallenge c = repository.findByMfaToken(mfaToken).orElse(null);
        if (c == null) {
            return Optional.empty();
        }
        if (!expectedPurpose.equals(c.getPurpose()) || (expectedLogin != null && !expectedLogin.equals(c.getLogin()))) {
            return Optional.empty();
        }
        if (c.getExpiresAt().isBefore(Instant.now()) || c.getAttempts() >= MAX_ATTEMPTS) {
            repository.delete(c);
            return Optional.empty();
        }
        if (passwordEncoder.matches(code, c.getCodeHash())) {
            VerifiedClaims claims = new VerifiedClaims(c.getLogin(), c.getAuthorities(), c.getUserId());
            repository.delete(c);
            return Optional.of(claims);
        }
        c.setAttempts(c.getAttempts() + 1);
        if (c.getAttempts() >= MAX_ATTEMPTS) {
            repository.delete(c); // too many wrong tries — burn the challenge
        } else {
            repository.save(c);
        }
        return Optional.empty();
    }
}
