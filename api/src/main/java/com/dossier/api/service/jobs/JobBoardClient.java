package com.dossier.api.service.jobs;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Reads one public job board (Phase 13.6a). The one seam between the nightly read and the network,
 * so tests swap in a fake.
 */
public interface JobBoardClient {
    /**
     * @param total every open job on the board (for the admin view)
     * @param fresh the ones first published at or after {@code since}, with descriptions
     * @param seenExternalIds every currently visible external id returned by the board; null is
     *                        allowed for test clients that do not model reconciliation
     */
    record Result(int total, List<FetchedPosting> fresh, Set<String> seenExternalIds) {
        public Result(int total, List<FetchedPosting> fresh) {
            this(total, fresh, null);
        }
    }

    /** The board answered with something other than a job list — a 404 for a gone board, a 5xx… */
    class BoardException extends Exception {

        private final boolean gone;

        public BoardException(String message, boolean gone) {
            super(message);
            this.gone = gone;
        }

        /** The board doesn't exist (any more): a 404. Still retried a few nights before switching off. */
        public boolean isGone() {
            return gone;
        }
    }

    Result fetch(String ats, String boardToken, String companyName, Instant since) throws BoardException;
}
