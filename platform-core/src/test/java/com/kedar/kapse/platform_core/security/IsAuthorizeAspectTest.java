package com.kedar.kapse.platform_core.security;

import com.kedar.kapse.platform_core.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.DefaultOAuth2AuthenticatedPrincipal;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthentication;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Issue #2: a caller who is NOT logged in must get 401, a logged-in caller without
 * the permission must still get 403.
 *
 * No real endpoint uses @IsAuthorize yet, so a small demo controller is wrapped with the
 * REAL aspect and called through MockMvc with the REAL GlobalExceptionHandler -- the test
 * checks the actual HTTP status, not just which exception was thrown.
 */
class IsAuthorizeAspectTest {

    @RestController
    public static class DemoController {
        @IsAuthorize(permission = "CREATE_PATIENT")
        @PostMapping("/demo/patients")
        public String create() {
            return "created";
        }
    }

    private final IamRestApiProvider iamProvider = mock(IamRestApiProvider.class);
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        AspectJProxyFactory factory = new AspectJProxyFactory(new DemoController());
        factory.setProxyTargetClass(true);
        factory.addAspect(new IsAuthorizeAspect(iamProvider, new PlatformAccess("platform")));
        DemoController proxied = factory.getProxy();

        mockMvc = MockMvcBuilders.standaloneSetup(proxied)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void clearLogin() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void notLoggedIn_gets401() throws Exception {
        SecurityContextHolder.clearContext();

        mockMvc.perform(post("/demo/patients"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.status").value(401));

        verify(iamProvider, never()).searchPermissionByRoleName(anyString());
    }

    @Test
    void anonymousCaller_gets401() throws Exception {
        // What Spring sets for a request without a token. Its isAuthenticated() is TRUE.
        login(new AnonymousAuthenticationToken("key", "anonymousUser",
                AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

        mockMvc.perform(post("/demo/patients"))
                .andExpect(status().isUnauthorized());

        verify(iamProvider, never()).searchPermissionByRoleName(anyString());
    }

    @Test
    void loggedInWithoutPermission_stillGets403() throws Exception {
        when(iamProvider.searchPermissionByRoleName("NURSE")).thenReturn(List.of("READ_PATIENT"));
        login(token("hospital-a", "NURSE"));

        mockMvc.perform(post("/demo/patients"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void loggedInWithPermission_isAllowed() throws Exception {
        when(iamProvider.searchPermissionByRoleName("NURSE")).thenReturn(List.of("CREATE_PATIENT"));
        login(token("hospital-a", "NURSE"));

        mockMvc.perform(post("/demo/patients"))
                .andExpect(status().isOk());
    }

    @Test
    void platformAdmin_isAllowedWithoutPermissionLookup() throws Exception {
        login(token("platform", "super-admin"));

        mockMvc.perform(post("/demo/patients"))
                .andExpect(status().isOk());

        verify(iamProvider, never()).searchPermissionByRoleName(anyString());
    }

    private static void login(Authentication authentication) {
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    /** A Keycloak-style login from the given realm (same shape as PlatformAccessTest). */
    private static BearerTokenAuthentication token(String realm, String... roles) {
        List<GrantedAuthority> authorities = Arrays.stream(roles)
                .map(r -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r.toUpperCase()))
                .toList();
        var principal = new DefaultOAuth2AuthenticatedPrincipal("someone",
                Map.of("iss", "https://auth.example.com/realms/" + realm), authorities);
        var accessToken = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "t",
                Instant.now(), Instant.now().plusSeconds(60));
        return new BearerTokenAuthentication(principal, accessToken, authorities);
    }
}
