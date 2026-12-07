package com.alphaxine.alphavyne.platform.security;

import java.util.List;

/**
 * Implemented by one {@code <Module>Permissions} class per module (in its {@code api} package, with the
 * permission codes as constants). The catalogue shown in the Admin Console and the permission-lint test
 * are both built from these classes, so a code cannot be used in an annotation without being declared.
 */
public interface PermissionProvider {
    List<PermissionDef> permissions();
}
