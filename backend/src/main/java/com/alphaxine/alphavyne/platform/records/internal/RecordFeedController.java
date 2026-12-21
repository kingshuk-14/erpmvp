package com.alphaxine.alphavyne.platform.records.internal;

import com.alphaxine.alphavyne.platform.records.api.RecordsW2Permissions;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Incremental data feed for BI tools (PLATFORM-104). */
@RestController
@RequestMapping("/api/records/feed")
public class RecordFeedController {
    private final RecordFeedService feed;

    public RecordFeedController(RecordFeedService feed) { this.feed = feed; }

    @GetMapping("/{module}/{kind}")
    @RequirePermission(RecordsW2Permissions.FEED_READ)
    public Map<String, Object> feed(@PathVariable("module") String module, @PathVariable("kind") String kind, @RequestParam(name = "cursor", required = false) String cursor,
                                    @RequestParam(name = "limit", required = false) Integer limit) { return feed.feed(module, kind, cursor, limit, CurrentUser.require()); }
}
