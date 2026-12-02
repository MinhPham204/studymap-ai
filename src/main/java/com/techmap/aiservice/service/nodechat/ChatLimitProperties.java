package com.techmap.aiservice.service.nodechat;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Questions a user may ask the node chatbot per day. The numbers are placeholders: the real limits are still an open
 * product decision, so they are configuration only.
 */
@Component
@ConfigurationProperties(prefix = "ai.chat.daily-limit")
public class ChatLimitProperties {
    private boolean enabled = true;
    private long student = 20;
    private long teacher = 100;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public long getStudent() { return student; }
    public void setStudent(long student) { this.student = student; }
    public long getTeacher() { return teacher; }
    public void setTeacher(long teacher) { this.teacher = teacher; }
}
