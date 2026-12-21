package com.dossier.api.domain.org;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;

/** Append-only proof of a per-feature consent change; login snapshots survive seat erasure. */
@Entity
@Table(name = "consent_event")
public class ConsentEvent implements Serializable {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "org_id", nullable = false)
    private Long orgId;

    @Column(name = "member_login", length = 50, nullable = false)
    private String memberLogin;

    @Column(name = "actor_login", length = 50)
    private String actorLogin;

    @Column(name = "feature_key", length = 60, nullable = false)
    private String featureKey;

    @Column(name = "granted_to_member_id")
    private Long grantedToMemberId;

    @Column(name = "action", length = 16, nullable = false)
    private String action;

    @Column(name = "consent_version", length = 20)
    private String consentVersion;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getOrgId() { return orgId; }
    public void setOrgId(Long orgId) { this.orgId = orgId; }
    public String getMemberLogin() { return memberLogin; }
    public void setMemberLogin(String memberLogin) { this.memberLogin = memberLogin; }
    public String getActorLogin() { return actorLogin; }
    public void setActorLogin(String actorLogin) { this.actorLogin = actorLogin; }
    public String getFeatureKey() { return featureKey; }
    public void setFeatureKey(String featureKey) { this.featureKey = featureKey; }
    public Long getGrantedToMemberId() { return grantedToMemberId; }
    public void setGrantedToMemberId(Long grantedToMemberId) { this.grantedToMemberId = grantedToMemberId; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public String getConsentVersion() { return consentVersion; }
    public void setConsentVersion(String consentVersion) { this.consentVersion = consentVersion; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
