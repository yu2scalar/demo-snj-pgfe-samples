package com.example.demo_snj_pgfe_samples.config;

import com.example.demo_snj_pgfe_samples.exception.CustomException;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.dao.TransientDataAccessException;

/**
 * Retry of a whole transaction, with the same parameters as the ScalarDB version
 * (RetryProperties).
 *
 * Only failures that the database reports as worth retrying are retried:
 * TransientDataAccessException and its subtypes, e.g. a deadlock (40P01), a conflict or
 * serialization failure (40001, which is how ScalarDB through the PostgreSQL Frontend reports a
 * conflict with another transaction) or a lock timeout. A commit refused with 40001 is retried too
 * (TransactionRunner). Everything else is not retried: business rejections and not-found
 * (CustomException), a duplicate key, other SQL errors, and a commit whose outcome is unknown
 * (TransactionRunner turns it into 9200).
 *
 * The policy looks at the causes of an exception too. A CustomException is excluded whatever its
 * cause: the PostgreSQL Frontend reports an unknown commit outcome as 40003, which Spring translates
 * into a TransientDataAccessException; TransactionRunner wraps it in a CustomException (9200), and
 * without the exclusion the policy would find the transient cause and run the transaction again.
 */
@Configuration
public class JdbcRetryConfig {

    @Autowired
    private RetryProperties retryProperties;

    @Bean(name = "jdbcRetryTemplate")
    public RetryTemplate jdbcRetryTemplate() {
        // retry.max-attempts is the TOTAL attempt count; maxRetries counts the re-attempts
        RetryPolicy retryPolicy = RetryPolicy.builder()
                .includes(TransientDataAccessException.class)
                .excludes(CustomException.class)
                .maxRetries(retryProperties.getMaxAttempts() - 1)
                .delay(Duration.ofMillis(retryProperties.getInitialDelayMs()))
                .multiplier(retryProperties.getMultiplier())
                .maxDelay(Duration.ofMillis(retryProperties.getMaxDelayMs()))
                .build();
        return new RetryTemplate(retryPolicy);
    }
}
