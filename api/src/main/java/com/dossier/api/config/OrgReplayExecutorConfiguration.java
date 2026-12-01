package com.dossier.api.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * The executor for the replays that follow a consultant being linked to their seat (their own applications onto the marketer's board,
 * their resumes into the organization's directory). Those replays open their own transactions; run inline in an AFTER_COMMIT listener,
 * the committing request still holds its connection, so every link held two (and the integration-test pool of one hung on
 * ConsultantImportIT). Handed to this pool, a replay starts only once the request has released its connection.
 *
 * <p>Deliberately not {@code @Async} and not the {@code taskExecutor}: {@link AsyncConfiguration} is off in the test profiles, where
 * {@code @Async} runs inline. This bean exists in every profile, so the behaviour is the same in tests and in production.
 */
@Configuration
public class OrgReplayExecutorConfiguration {

    @Bean(name = "orgReplayExecutor")
    public ThreadPoolTaskExecutor orgReplayExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(500);
        executor.setThreadNamePrefix("org-replay-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        return executor;
    }
}
