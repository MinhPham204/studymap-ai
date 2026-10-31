package com.techmap.aiservice.service.nodechat;
import com.techmap.aiservice.exception.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
final class NodeChatAuth {
    static Jwt jwt() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof Jwt jwt)
                || jwt.getSubject() == null || jwt.getSubject().isBlank()) throw new AppException(ErrorCode.NODE_CHAT_FORBIDDEN);
        return jwt;
    }
}
