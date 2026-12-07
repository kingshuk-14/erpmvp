package com.alphaxine.alphavyne.platform.ai.api;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;

/**
 * A capability a module publishes to the copilot. The model can only call registered tools, every call runs as the
 * signed-in user, and a user is only offered tools whose {@link #requiredPermission()} they hold.
 * Tools return JSON-friendly values only (Map, List, String, Number, Boolean) and never perform writes:
 * {@link Kind#DRAFT} tools may create drafts that a human confirms in the normal UI.
 */
public interface AiTool {
    enum Kind { READ, DRAFT }

    record Param(String name, String type, String description, boolean required) {}

    String name();

    String description();

    String requiredPermission();

    default Kind kind() { return Kind.READ; }

    List<Param> parameters();

    Object execute(Map<String, Object> args, Principal caller);
}
