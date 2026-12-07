package com.alphaxine.alphavyne.platform.shell.api;

/** A business module's tile on the launcher. Visible only to users holding {@code requiredPermission}. */
public record ModuleDescriptor(String id, String name, String description, String route, String requiredPermission, int order) {}
