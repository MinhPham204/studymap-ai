package com.techmap.aiservice.config.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Collection;
import java.util.List;
import java.util.Map;

public class CustomAuthoritiesConverter implements Converter<Jwt, Collection<GrantedAuthority>> {
    @Override
    public Collection<GrantedAuthority> convert(Jwt source) {
        Object realmClaim = source.getClaims().get("realm_access");
        if (!(realmClaim instanceof Map<?, ?> realmAccess)) return List.of();
        Object roles = realmAccess.get("roles");
        if(roles instanceof List){
            Collection<GrantedAuthority> authorities = new LinkedHashSet<>();
            for(Object role : (List<?>)roles){
                if (!(role instanceof String name) || name.isBlank()) continue;
                String normalized = name.strip().toUpperCase(Locale.ROOT);
                if (!normalized.startsWith("ROLE_")) normalized = "ROLE_" + normalized;
                authorities.add(new SimpleGrantedAuthority(normalized));
            }
            return authorities;
        }
        return List.of();
    }
}
