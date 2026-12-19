package com.dossier.api.service.ent.mkt.resumes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.Resume;
import com.dossier.api.domain.ResumeDoc;
import com.dossier.api.domain.User;
import com.dossier.api.domain.enumeration.ResumeKind;
import com.dossier.api.domain.ent.talent.OrgResume;
import com.dossier.api.repository.ResumeDocRepository;
import com.dossier.api.repository.ResumeRepository;
import com.dossier.api.service.org.OrgException;
import com.dossier.api.service.storage.FileStorage;
import com.dossier.api.service.storage.StorageObjectNotFoundException;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MktResumeDownloadServiceTest {

    private static final Long RESUME_ID = 101L;
    private static final String KEY = "resumes/44/101-pdf.pdf";
    private static final byte[] PDF = "%PDF-1.7 test".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

    private final ResumeRepository resumes = mock(ResumeRepository.class);
    private final ResumeDocRepository docs = mock(ResumeDocRepository.class);
    private final FileStorage storage = mock(FileStorage.class);
    private MktResumeDownloadService service;
    private OrgResume link;
    private Resume resume;
    private ResumeDoc doc;

    @BeforeEach
    void setUp() {
        service = new MktResumeDownloadService(resumes, docs, storage);

        link = new OrgResume();
        link.setId(7L);
        link.setOrgId(9L);
        link.setConsultantId(12L);
        link.setResumeId(RESUME_ID);
        link.setName("Alex Morgan - Java Resume");
        link.setApprovalStatus("APPROVED");

        User owner = new User();
        owner.setId(44L);
        resume = new Resume();
        resume.setId(RESUME_ID);
        resume.setLabel("Alex Morgan - Java Resume");
        resume.setKind(ResumeKind.BUILT);
        resume.setArchived(false);
        resume.setr2ObjectKey(KEY);
        resume.setUser(owner);

        doc = new ResumeDoc();
        doc.setContentHash("a".repeat(64));
        doc.setTemplateId("modern");
        doc.setThemeJson("{}");
        doc.setExportedHash(com.dossier.api.service.ResumeDocService.renderHash(doc));
        doc.setPdfStatus("READY");
        when(resumes.findOneWithToOneRelationships(RESUME_ID)).thenReturn(Optional.of(resume));
        when(docs.findById(RESUME_ID)).thenReturn(Optional.of(doc));
        when(storage.stat(KEY)).thenReturn(Optional.of(new FileStorage.ObjectStat(PDF.length, "application/pdf", "etag", Instant.EPOCH)));
        when(storage.load(KEY)).thenReturn(new FileStorage.StoredFile(PDF, "application/pdf"));
    }

    @Test
    void approvedCurrentPdfIsAvailableAndReturned() {
        assertThat(service.hasCurrentPdf(link)).isTrue();

        MktResumeDownloadService.Download out = service.download(link);

        assertThat(out.content()).isEqualTo(PDF);
        assertThat(out.contentType()).isEqualTo("application/pdf");
        assertThat(out.fileName()).isEqualTo("Alex-Morgan-Java-Resume.pdf");
    }

    @Test
    void pendingResumeCannotBeDownloaded() {
        link.setApprovalStatus("PENDING");

        assertThat(service.hasCurrentPdf(link)).isFalse();
        assertThatThrownBy(() -> service.download(link))
            .isInstanceOfSatisfying(OrgException.class, e -> {
                assertThat(e.getStatus()).isEqualTo(409);
                assertThat(e.getCode()).isEqualTo("RESUME_NOT_APPROVED");
            });
        verify(storage, never()).load(KEY);
    }

    @Test
    void archivedResumeDoesNotAdvertiseOrReturnItsPdf() {
        resume.setArchived(true);

        assertThat(service.hasCurrentPdf(link)).isFalse();
        assertThatThrownBy(() -> service.download(link))
            .isInstanceOfSatisfying(OrgException.class, e -> {
                assertThat(e.getStatus()).isEqualTo(404);
                assertThat(e.getCode()).isEqualTo("NO_FILE_STORED");
            });
        verify(storage, never()).load(KEY);
    }

    @Test
    void pendingPdfIsNotAdvertisedAndExplainsThatItIsBeingPrepared() {
        doc.setPdfStatus("PENDING");

        assertThat(service.hasCurrentPdf(link)).isFalse();
        assertThatThrownBy(() -> service.download(link))
            .isInstanceOfSatisfying(OrgException.class, e -> {
                assertThat(e.getStatus()).isEqualTo(409);
                assertThat(e.getCode()).isEqualTo("PDF_NOT_READY");
            });
    }

    @Test
    void missingStoredObjectIsNotAdvertisedAndReturnsFileMissing() {
        when(storage.stat(KEY)).thenReturn(Optional.empty());
        when(storage.load(KEY)).thenThrow(new StorageObjectNotFoundException(KEY));

        assertThat(service.hasCurrentPdf(link)).isFalse();
        assertThatThrownBy(() -> service.download(link))
            .isInstanceOfSatisfying(OrgException.class, e -> {
                assertThat(e.getStatus()).isEqualTo(404);
                assertThat(e.getCode()).isEqualTo("FILE_MISSING");
            });
    }
}
