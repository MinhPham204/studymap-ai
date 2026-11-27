package com.techmap.aiservice.service;

import com.techmap.aiservice.entity.RoadmapGenerationJob;
import com.techmap.aiservice.enums.GenerationJobStatus;
import com.techmap.aiservice.repository.RoadmapGenerationJobRepository;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class RoadmapGenerationJobService {
    RoadmapGenerationJobRepository repository;
    MongoTemplate mongoTemplate;
    com.techmap.aiservice.service.credit.AiCreditGate creditGate;

    public RoadmapGenerationJob createJob(String userId, String topic, String description,
                                          Integer maxNodes, String roadmapCategoryId) {
        String jobId = "job_" + UUID.randomUUID().toString().substring(0, 12);

        RoadmapGenerationJob job = RoadmapGenerationJob.builder()
                .jobId(jobId)
                .userId(userId)
                .scope("ROADMAP")
                .mode("GENERATE")
                .topic(topic)
                .description(description)
                .maxNodes(maxNodes != null ? maxNodes : 15)
                .roadmapCategoryId(roadmapCategoryId)
                .status(GenerationJobStatus.PENDING)
                .progress(0)
                .retryCount(0)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .expireAt(Instant.now().plusSeconds(30L * 24 * 60 * 60))
                .build();

        RoadmapGenerationJob saved = repository.save(job);
        log.info("Created generation job: {}", jobId);
        return saved;
    }

    /**
     * Atomically takes a FAILED job for one retry. Of two concurrent retry requests only one gets true, so a run is
     * never debited twice.
     */
    public boolean claimFailedJob(String jobId) {
        return mongoTemplate.updateFirst(Query.query(Criteria.where("jobId").is(jobId)
                                .and("status").is(GenerationJobStatus.FAILED)),
                        new Update().set("status", GenerationJobStatus.PROCESSING).set("updatedAt", Instant.now()),
                        RoadmapGenerationJob.class)
                .getModifiedCount() == 1;
    }

    /** Gives a claimed job back as FAILED when its retry never started (for example no credit). */
    public void releaseClaim(String jobId) {
        mongoTemplate.updateFirst(Query.query(Criteria.where("jobId").is(jobId)
                        .and("status").is(GenerationJobStatus.PROCESSING)),
                new Update().set("status", GenerationJobStatus.FAILED).set("updatedAt", Instant.now()),
                RoadmapGenerationJob.class);
    }

    /** Remembers which credit debit pays for the current run of the job. */
    public void setCreditReference(String jobId, String creditReference) {
        mongoTemplate.updateFirst(Query.query(Criteria.where("jobId").is(jobId)),
                new Update().set("creditReference", creditReference).set("updatedAt", Instant.now()),
                RoadmapGenerationJob.class);
    }

    public RoadmapGenerationJob getJobById(String jobId, String userId) {
        RoadmapGenerationJob job = repository.findByJobId(jobId)
                .orElseThrow(() -> new IllegalArgumentException("Job not found: " + jobId));

        if (!job.getUserId().equals(userId)) {
            throw new SecurityException("User not authorized to access this job");
        }

        return job;
    }

    public RoadmapGenerationJob getJobByIdInternal(String jobId) {
        return repository.findByJobId(jobId)
                .orElseThrow(() -> new IllegalArgumentException("Job not found: " + jobId));
    }

    public Page<RoadmapGenerationJob> getUserJobs(String userId, Pageable pageable) {
        return repository.findByUserId(userId, pageable);
    }

    public Page<RoadmapGenerationJob> getUserJobsByStatus(String userId, GenerationJobStatus status, Pageable pageable) {
        return repository.findByUserIdAndStatus(userId, status, pageable);
    }

    public void updateJobStatus(String jobId, GenerationJobStatus status) {
        RoadmapGenerationJob job = repository.findByJobId(jobId)
                .orElseThrow(() -> new IllegalArgumentException("Job not found: " + jobId));

        job.setStatus(status);
        job.setUpdatedAt(Instant.now());

        if (status == GenerationJobStatus.COMPLETED || status == GenerationJobStatus.FAILED) {
            job.setCompletedAt(Instant.now());
        }

        repository.save(job);
        log.info("Updated job {} status to {}", jobId, status);
    }

    public void updateJobProgress(String jobId, Integer progress) {
        RoadmapGenerationJob job = repository.findByJobId(jobId)
                .orElseThrow(() -> new IllegalArgumentException("Job not found: " + jobId));

        job.setProgress(progress);
        job.setUpdatedAt(Instant.now());
        repository.save(job);
    }

    public void updateJobResult(String jobId, Map<String, Object> result) {
        RoadmapGenerationJob job = repository.findByJobId(jobId)
                .orElseThrow(() -> new IllegalArgumentException("Job not found: " + jobId));

        job.setResult(result);
        job.setProgress(100);
        job.setStatus(GenerationJobStatus.COMPLETED);
        job.setUpdatedAt(Instant.now());
        job.setCompletedAt(Instant.now());
        repository.save(job);
        settleCredit(job);
        log.info("Saved result for job: {}", jobId);
    }

    public void updateJobError(String jobId, String errorCode, String errorMessage) {
        RoadmapGenerationJob job = repository.findByJobId(jobId)
                .orElseThrow(() -> new IllegalArgumentException("Job not found: " + jobId));

        job.setErrorCode(errorCode);
        job.setErrorMessage(errorMessage);
        job.setStatus(GenerationJobStatus.FAILED);
        job.setUpdatedAt(Instant.now());
        job.setCompletedAt(Instant.now());
        repository.save(job);
        refundCredit(job);
        log.error("Set error for job {}: {} - {}", jobId, errorCode, errorMessage);
    }

    /** A failed run returns its credit. The gate makes this idempotent, so repeated FAILED writes refund once. */
    private void refundCredit(RoadmapGenerationJob job) {
        if (job.getCreditReference() == null) return;
        try {
            creditGate.refund(job.getCreditReference());
        } catch (RuntimeException failure) {
            // Marking the job failed must not depend on payment; the charge stays REFUND_PENDING for the retry job.
            log.error("Could not start the credit refund for job {}: {}", job.getJobId(), failure.toString());
        }
    }

    private void settleCredit(RoadmapGenerationJob job) {
        if (job.getCreditReference() == null) return;
        try {
            creditGate.settle(job.getCreditReference());
        } catch (RuntimeException failure) {
            log.warn("Could not settle the credit of job {}: {}", job.getJobId(), failure.toString());
        }
    }

    /**
     * Atomically claims a FAILED job for retry if retryCount < maxRetries.
     * Returns the updated job, or null if the condition was not met (race-safe).
     */
    public RoadmapGenerationJob atomicClaimForRetry(String jobId, String userId, int maxRetries) {
        Query query = Query.query(
                Criteria.where("jobId").is(jobId)
                        .and("userId").is(userId)
                        .and("status").is(GenerationJobStatus.FAILED)
                        .and("retryCount").lt(maxRetries));

        Instant now = Instant.now();
        Update update = new Update()
                .set("status", GenerationJobStatus.PROCESSING)
                .set("progress", 0)
                .unset("errorCode")
                .unset("errorMessage")
                .set("updatedAt", now)
                .set("lastRetryAt", now)
                .inc("retryCount", 1);

        return mongoTemplate.findAndModify(
                query, update,
                FindAndModifyOptions.options().returnNew(true),
                RoadmapGenerationJob.class);
    }

    public List<RoadmapGenerationJob> findStuckProcessingJobs(Instant stuckBefore) {
        Query query = Query.query(
                Criteria.where("status").is(GenerationJobStatus.PROCESSING)
                        .and("updatedAt").lt(stuckBefore));
        return mongoTemplate.find(query, RoadmapGenerationJob.class);
    }

    public void incrementRetryCount(String jobId) {
        RoadmapGenerationJob job = repository.findByJobId(jobId)
                .orElseThrow(() -> new IllegalArgumentException("Job not found: " + jobId));

        job.setRetryCount((job.getRetryCount() != null ? job.getRetryCount() : 0) + 1);
        job.setLastRetryAt(Instant.now());
        job.setUpdatedAt(Instant.now());
        repository.save(job);
        log.debug("Incremented retry count for job {} to {}", jobId, job.getRetryCount());
    }
}
