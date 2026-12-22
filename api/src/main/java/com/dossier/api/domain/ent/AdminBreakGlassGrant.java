package com.dossier.api.domain.ent;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;

/** A short-lived, organization-scoped platform support grant (Enterprise V2 X6.17). */
@Entity
@Table(
    name = "break_glass_grant",
    indexes = {
        @Index(name = "ix_break_glass_admin_org_expiry", columnList = "admin_login,org_id,expires_at"),
        @Index(name = "ix_break_glass_org_expiry", columnList = "org_id,expires_at")
    }
)
public class AdminBreakGlassGrant implements Serializable {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "admin_login", length = 50, nullable = false)
    private String adminLogin;

    @Column(name = "org_id", nullable = false)
    private Long orgId;

    @Column(name = "reason", length = 500, nullable = false)
    private String reason;

    @Column(name = "projections_json", length = 1000, nullable = false)
    private String projectionsJson;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getAdminLogin() { return adminLogin; }
    public void setAdminLogin(String adminLogin) { this.adminLogin = adminLogin; }
    public Long getOrgId() { return orgId; }
    public void setOrgId(Long orgId) { this.orgId = orgId; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getProjectionsJson() { return projectionsJson; }
    public void setProjectionsJson(String projectionsJson) { this.projectionsJson = projectionsJson; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public void setRevokedAt(Instant revokedAt) { this.revokedAt = revokedAt; }
}
