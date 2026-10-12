package com.techmap.aiservice.service;

public interface JobExecutionLockService {
    boolean acquireLock(String userId);

    void releaseLock(String userId);

    boolean isJobRunning(String userId);
}
