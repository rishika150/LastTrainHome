package com.lasttrainhome.security;

import com.lasttrainhome.groups.GroupProperties;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * The cookie that holds a credential for one group.
 *
 * <p>Its path is the group's address, so a browser can hold credentials for several groups and sends
 * each one only to its own group. Scripts cannot read it, and other sites cannot make a browser send it.
 */
@Component
public class GroupCookie {

    static final String NAME = "group_access";

    private final boolean secure;
    private final Duration lifetime;

    GroupCookie(WebProperties web, GroupProperties groups) {
        secure = web.secureCookies();
        lifetime = groups.lifetime();
    }

    public String holding(UUID groupId, String credential) {
        return cookie(groupId, credential, lifetime);
    }

    /** Makes the browser forget the credential. */
    public String removed(UUID groupId) {
        return cookie(groupId, "", Duration.ZERO);
    }

    private String cookie(UUID groupId, String value, Duration maxAge) {
        return ResponseCookie.from(NAME, value).path("/api/groups/" + groupId).httpOnly(true).secure(secure)
                .sameSite("Strict").maxAge(maxAge).build().toString();
    }
}
