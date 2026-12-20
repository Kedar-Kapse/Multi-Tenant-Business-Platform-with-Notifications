package com.kedar.kapse.platform_core.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Custom method-level security annotation.
 *
 * Applied to controller or service methods to enforce permission checks
 * via the Keycloak Admin API (role composites with permission=true attribute).
 *
 * USAGE:
 *   @IsAuthorize(permission = "READ_PATIENT")
 *   public PatientDTO getPatient(@PathVariable String id) { ... }
 *
 * BYPASS:
 *   Platform admins (super-admin role from the platform realm, see PlatformAccess)
 *   bypass all @IsAuthorize checks. The same role from a hospital realm does not.
 *
 * PROCESSING:
 *   IsAuthorizeAspect intercepts methods annotated with @IsAuthorize and:
 *   1. Not logged in (no token / anonymous) -> NotAuthenticatedException -> 401
 *   2. Checks if the user is a platform admin -> bypass
 *   3. Calls IamRestApiProvider.searchPermissionByRoleName() to fetch role composites
 *   4. Verifies the required permission exists in the composites
 *   5. Throws AccessDeniedException -> 403 if the check fails
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface IsAuthorize {

    String permission() default "";

    String role() default "";

    String description() default "";
}
