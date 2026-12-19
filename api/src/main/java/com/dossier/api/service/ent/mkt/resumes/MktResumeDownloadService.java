package com.dossier.api.service.ent.mkt.resumes;

import com.dossier.api.domain.Resume;
import com.dossier.api.domain.ResumeDoc;
import com.dossier.api.domain.enumeration.ResumeKind;
import com.dossier.api.domain.ent.talent.OrgResume;
import com.dossier.api.repository.ResumeDocRepository;
import com.dossier.api.repository.ResumeRepository;
import com.dossier.api.service.ResumeDocService;
import com.dossier.api.service.org.OrgException;
import com.dossier.api.service.ent.resumes.OrgResumeApproval;
import com.dossier.api.service.resume.ResumePdfState;
import com.dossier.api.service.storage.FileStorage;
import com.dossier.api.service.storage.StorageKeys;
import com.dossier.api.service.storage.StorageObjectNotFoundException;
import java.text.Normalizer;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads the already-rendered Resume Builder PDF for the Marketing Resumes board.
 * The caller must perform the organization scope check and the board-level approval-state check
 * before calling {@link #download(OrgResume)}. This service only follows a resume's own storage key
 * after checking that the linked resume is a current, approved builder document.
 */
@Service
@Transactional(readOnly = true)
public class MktResumeDownloadService {

    public record Download(byte[] content, String contentType, String fileName) {}

    private final ResumeRepository resumes;
    private final ResumeDocRepository docs;
    private final FileStorage storage;

    public MktResumeDownloadService(ResumeRepository resumes, ResumeDocRepository docs, FileStorage storage) {
        this.resumes = resumes;
        this.docs = docs;
        this.storage = storage;
    }

    /** True only when the approved link points at a current, non-empty stored PDF. */
    public boolean hasCurrentPdf(OrgResume link) {
        if (link == null || !"APPROVED".equals(link.getApprovalStatus())) return false;
        Resume resume = resumeOf(link);
        if (resume == null || Boolean.TRUE.equals(resume.getArchived()) || resume.getKind() != ResumeKind.BUILT) return false;
        ResumeDoc doc = docs.findById(resume.getId()).orElse(null);
        String key = currentPdfKey(link, resume, doc);
        return key != null && storage.stat(key).filter(stat -> stat.size() > 0).isPresent();
    }

    /** Return the current PDF or a typed organization error; no fallback document is generated here. */
    public Download download(OrgResume link) {
        if (link == null || !"APPROVED".equals(link.getApprovalStatus())) throw notApproved();
        Resume resume = resumeOf(link);
        if (resume == null || Boolean.TRUE.equals(resume.getArchived()) || resume.getKind() != ResumeKind.BUILT) throw noFile();
        ResumeDoc doc = docs.findById(resume.getId()).orElse(null);
        if (doc == null) throw noFile();
        if (OrgResumeApproval.isStale(link, doc.getContentHash())) throw notApproved();
        if (!isCurrentPdf(doc)) throw pdfNotReady();
        String key = keyOf(resume);
        if (key == null) throw noFile();
        try {
            FileStorage.StoredFile stored = storage.load(key);
            if (stored.content() == null || stored.content().length == 0) throw fileMissing();
            return new Download(stored.content(), "application/pdf", downloadName(resume.getLabel()));
        } catch (StorageObjectNotFoundException e) {
            throw fileMissing();
        }
    }

    private Resume resumeOf(OrgResume link) {
        if (link.getResumeId() == null) return null;
        return resumes.findOneWithToOneRelationships(link.getResumeId()).orElse(null);
    }

    private String currentPdfKey(OrgResume link, Resume resume, ResumeDoc doc) {
        if (doc == null || OrgResumeApproval.isStale(link, doc.getContentHash()) || !isCurrentPdf(doc)) return null;
        return keyOf(resume);
    }

    private static String keyOf(Resume resume) {
        String key = resume.getr2ObjectKey();
        Long ownerId = resume.getUser() == null ? null : resume.getUser().getId();
        return key != null && StorageKeys.isResumeKey(ownerId, resume.getId(), key) ? key : null;
    }

    private static boolean isCurrentPdf(ResumeDoc doc) {
        return ResumePdfState.READY.equals(
            ResumePdfState.toDto(doc.getPdfStatus(), doc.getExportedHash(), doc.getExportedAt(), ResumeDocService.renderHash(doc), doc.getPdfAttempts(), doc.getPdfError()).getStatus()
        );
    }

    private static String downloadName(String label) {
        String stem = Normalizer.normalize(label == null ? "resume" : label, Normalizer.Form.NFKD)
            .replaceAll("[^A-Za-z0-9._ -]+", "")
            .trim()
            .replaceAll("\\s+", "-")
            .replaceAll("-+", "-")
            .replaceAll("^[.-]+", "");
        if (stem.length() > 80) stem = stem.substring(0, 80);
        return (stem.isBlank() ? "resume" : stem) + ".pdf";
    }

    private static OrgException noFile() {
        return OrgException.coded(404, "NO_FILE_STORED", "No file is stored for this resume.", Map.of());
    }

    private static OrgException fileMissing() {
        return OrgException.coded(404, "FILE_MISSING", "The resume file is no longer available.", Map.of());
    }

    private static OrgException notApproved() {
        return OrgException.coded(409, "RESUME_NOT_APPROVED", "The consultant must approve this resume before it can be downloaded.", Map.of());
    }

    private static OrgException pdfNotReady() {
        return OrgException.coded(409, "PDF_NOT_READY", "The resume PDF is still being prepared.", Map.of());
    }
}
