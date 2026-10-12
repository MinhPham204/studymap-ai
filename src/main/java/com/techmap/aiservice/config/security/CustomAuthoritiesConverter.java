package com.techmap.aiservice.config.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

public class CustomAuthoritiesConverter implements Converter<Jwt, Collection<GrantedAuthority>> {
    @Override
    public Collection<GrantedAuthority> convert(Jwt source) {
        Map<String, Object> realmAccess = source.getClaimAsMap("realm_access");

        Object roles = realmAccess.get("roles");
        if(roles instanceof List){
            List<GrantedAuthority> authorities = new ArrayList<>();
            for(Object role : (List<?>)roles){
                authorities.add(new SimpleGrantedAuthority(role.toString()));
            }
            return authorities;
        }
        return List.of();
    }
}