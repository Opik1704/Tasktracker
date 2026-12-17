package com.site.webapp.security;

import com.site.webapp.models.User;
import org.springframework.security.oauth2.core.user.OAuth2User;

import java.util.Map;

public class GoogleUserDetails extends CustomUserDetails implements OAuth2User {

    private final Map<String, Object> attributes;

    public GoogleUserDetails(User user, Map<String, Object> attributes) {
        super(user);
        this.attributes = Map.copyOf(attributes);
    }

    @Override
    public Map<String, Object> getAttributes() {
        return attributes;
    }

    @Override
    public String getName() {
        return getUsername();
    }
}
