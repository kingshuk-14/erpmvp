package com.alphaxine.alphavyne.platform.privacy.api;

import java.util.List;
import java.util.Map;

/** The read-access log as another module's reviewer screen needs it (HCM-025): entries of the objects whose name starts with a prefix, newest first. */
public interface ReadAccessReader {
    List<Map<String, Object>> entries(String objectPrefix, String actor, int limit);
}
