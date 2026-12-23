package com.dossier.api.service.ent.resumes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.dossier.api.domain.enumeration.ShareScope;
import com.dossier.api.service.org.DataShareScopeChanged;
import com.dossier.api.service.resume.ResumeDocEvent;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.Test;

class OrgResumeLinkerTest {

    private static final Long ORG = 7L;
    private static final Long MEMBER = 11L;
    private static final Long USER = 100L;
    private static final Long RESUME = 55L;

    @Test
    void sharingReplayIsQueuedUntilTheCommittingCallbackHasReturned() throws Exception {
        OrgResumeLinkWork work = mock(OrgResumeLinkWork.class);
        OrgResumeLinker linker = new OrgResumeLinker(work);
        ManualExecutor executor = new ManualExecutor();
        setReplayExecutor(linker, executor);

        linker.onShareScopeChanged(new DataShareScopeChanged(ORG, MEMBER, USER, ShareScope.SUMMARY, ShareScope.FULL));

        assertThat(executor.task).isNotNull();
        verifyNoInteractions(work);
        executor.run();
        verify(work).replay(ORG, MEMBER, USER);
    }

    @Test
    void newResumeReplayIsQueuedUntilTheCommittingCallbackHasReturned() throws Exception {
        OrgResumeLinkWork work = mock(OrgResumeLinkWork.class);
        OrgResumeLinker linker = new OrgResumeLinker(work);
        ManualExecutor executor = new ManualExecutor();
        setReplayExecutor(linker, executor);
        ResumeDocEvent event = new ResumeDocEvent(ResumeDocEvent.Type.CREATED, RESUME, USER, "consultant");

        linker.onResumeCreated(event);

        assertThat(executor.task).isNotNull();
        verifyNoInteractions(work);
        executor.run();
        verify(work).replayCreated(event);
    }

    private static void setReplayExecutor(OrgResumeLinker linker, Executor executor) throws Exception {
        var field = OrgResumeLinker.class.getDeclaredField("replayExecutor");
        field.setAccessible(true);
        field.set(linker, executor);
    }

    private static final class ManualExecutor implements Executor {
        private Runnable task;

        @Override
        public void execute(Runnable command) {
            task = command;
        }

        private void run() {
            task.run();
        }
    }
}
