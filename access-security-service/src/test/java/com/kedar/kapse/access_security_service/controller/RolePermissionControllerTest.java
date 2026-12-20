package com.kedar.kapse.access_security_service.controller;

import com.kedar.kapse.access_security_service.service.AuditService;
import com.kedar.kapse.platform_core.enums.AuditAction;
import com.kedar.kapse.platform_core.enums.AuditEntityType;
import com.kedar.kapse.platform_core.exception.GlobalExceptionHandler;
import com.kedar.kapse.platform_core.security.TenantContext;
import jakarta.ws.rs.NotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.admin.client.resource.RolesResource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * DELETE /api/roles/{roleName} — issue #4.
 * Keycloak is mocked; the real GlobalExceptionHandler turns exceptions into HTTP statuses,
 * so these tests check the status code the caller actually gets.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RolePermissionControllerTest {

    private static final String TENANT = "demo-hospital";

    @Mock private Keycloak keycloakAdmin;
    @Mock private RealmResource realmResource;
    @Mock private RolesResource rolesResource;
    @Mock private AuditService auditService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        when(keycloakAdmin.realm(TENANT)).thenReturn(realmResource);
        when(realmResource.roles()).thenReturn(rolesResource);
        TenantContext.setTenantId(TENANT);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new RolePermissionController(keycloakAdmin, auditService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void deleteUnknownRole_returns404_andNamesTheRole_andWritesNoAudit() throws Exception {
        doThrow(new NotFoundException()).when(rolesResource).deleteRole("NO_SUCH_ROLE");

        mockMvc.perform(delete("/api/roles/NO_SUCH_ROLE"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", containsString("NO_SUCH_ROLE")));

        verify(auditService, never()).recordByCurrentUser(any(), anyString(), any(), any());
    }

    @Test
    void deleteExistingRole_returns204_andWritesAudit() throws Exception {
        mockMvc.perform(delete("/api/roles/LAB_TECH"))
                .andExpect(status().isNoContent());

        verify(rolesResource).deleteRole("LAB_TECH");
        verify(auditService).recordByCurrentUser(AuditEntityType.ROLE, "LAB_TECH", AuditAction.ROLE_DELETED, null);
    }

    @Test
    void deleteBuiltInRole_returns400_andNeverCallsKeycloak() throws Exception {
        mockMvc.perform(delete("/api/roles/ADMIN"))
                .andExpect(status().isBadRequest());

        verify(rolesResource, never()).deleteRole(anyString());
        verify(auditService, never()).recordByCurrentUser(any(), anyString(), any(), any());
    }
}
