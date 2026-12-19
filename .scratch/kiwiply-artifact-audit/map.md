# Kiwiply artifact audit

## Decisions-so-far

- Point 1.7 closes the extension/server AI, parsed-resume persistence, logging, and error-payload boundaries. The original-upload byte-storage boundary remains a separate product decision. Context: [ticket 07](issues/07-sensitive-data-scrubbing.md).
- Point 2.1 now fails closed for an unavailable explicit resume ID and preserves the normal default picker only when no ID was supplied. Context: [ticket 09](issues/09-never-silently-use-wrong-resume.md).
