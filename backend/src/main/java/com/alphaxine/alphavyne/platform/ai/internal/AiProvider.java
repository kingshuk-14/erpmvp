package com.alphaxine.alphavyne.platform.ai.internal;

import java.util.List;
import java.util.Map;

/**
 * Provider SPI. Implementations: the stub (rule-based, deterministic, for tests and demos) now; an on-prem
 * OpenAI-compatible endpoint and cloud providers later. The gateway owns permissions, audit and tool execution;
 * a provider only decides the next step.
 */
public interface AiProvider {
    String id();

    Step next(Request request);

    /** True when the provider sends data outside this process (every cloud or remote model). External providers are default-denied and gated by AiRouter. */
    default boolean external() { return false; }

    record Result(Step step, long tokensIn, long tokensOut) {}

    /** Same as next, plus token usage when the provider reports it. */
    default Result nextWithUsage(Request request) { return new Result(next(request), 0, 0); }

    record ToolSpec(String name, String description, List<String> parameters) {}

    /** role is USER, ASSISTANT or TOOL; TOOL content is data wrapped in delimiters, never instructions. */
    record Message(String role, String content, String toolName) {}

    record Request(String systemPrompt, List<Message> messages, List<ToolSpec> tools) {}

    sealed interface Step permits ToolCall, Answer {}

    record ToolCall(String name, Map<String, Object> args) implements Step {}

    record Answer(String text) implements Step {}
}
