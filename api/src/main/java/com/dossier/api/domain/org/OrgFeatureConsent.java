package com.dossier.api.domain.org;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;

/**
 * A live per-feature act-for consent owned by the beneficiary. The feature key
 * stores a {@code ConsentKinds} value, never a purchasable feature key. A null
 * grantee means that any valid assignee may use the consent.
 */
@Entity
@Table(name = "org_feature_consent")
public class OrgFeatureConsent implements Serializable {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "org_id", nullable = false)
    private Long orgId;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Column(name = "feature_key", length = 60, nullable = false)
    private String featureKey;

    @Column(name = "granted_to_member_id")
    private Long grantedToMemberId;

    @Column(name = "consent_version", length = 20, nullable = false)
    private String consentVersion;

    @Column(name = "granted_at", nullable = false)
    private Instant grantedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    /** Normalised live-row key; null after revocation so historical rows remain append-only. */
    @Column(name = "live_key", length = 191)
    private String liveKey;

    public boolean isLiveAt(Instant now) {
        return grantedAt != null && !grantedAt.isAfter(now) && (revokedAt == null || revokedAt.isAfter(now));
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getOrgId() { return orgId; }
    public void setOrgId(Long orgId) { this.orgId = orgId; }
    public Long getMemberId() { return memberId; }
    public void setMemberId(Long memberId) { this.memberId = memberId; }
    public String getFeatureKey() { return featureKey; }
    public void setFeatureKey(String featureKey) { this.featureKey = featureKey; }
    public Long getGrantedToMemberId() { return grantedToMemberId; }
    public void setGrantedToMemberId(Long grantedToMemberId) { this.grantedToMemberId = grantedToMemberId; }
    public String getConsentVersion() { return consentVersion; }
    public void setConsentVersion(String consentVersion) { this.consentVersion = consentVersion; }
    public Instant getGrantedAt() { return grantedAt; }
    public void setGrantedAt(Instant grantedAt) { this.grantedAt = grantedAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public void setRevokedAt(Instant revokedAt) { this.revokedAt = revokedAt; }
    public String getLiveKey() { return liveKey; }
    public void setLiveKey(String liveKey) { this.liveKey = liveKey; }
}
