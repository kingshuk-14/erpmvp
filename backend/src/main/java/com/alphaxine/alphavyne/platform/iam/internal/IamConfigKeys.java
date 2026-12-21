package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class IamConfigKeys implements ConfigKeyProvider {
    public static final String SOD_ENFORCE = "iam.sod.enforce", LOCKED_WARN = "iam.alerts.locked_users_warn", LOCKED_CRITICAL = "iam.alerts.locked_users_critical",
            SESSION_TRACKING = "iam.session.tracking_enabled", SESSION_IDLE = "iam.session.idle_minutes", SESSION_MAX = "iam.session.max_concurrent", GROUP_MAPPING = "iam.group_mapping.enabled", GROUP_CLAIM = "iam.group_mapping.claim",
            INACTIVE_DAYS = "iam.activity.inactive_days", SCOPE_TYPES = "iam.scope_types.extra", SESSION_DAYS = "iam.session.retention_days", RECERT_DAYS = "iam.recert.retention_days";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(new ConfigKeySpec(SOD_ENFORCE, ConfigKeySpec.ValueType.BOOLEAN,
                "Reject role and user changes that give one person both sides of an active segregation-of-duties rule (ADMIN is exempt and reported separately). Off = report only.", false),
                new ConfigKeySpec(IamAdminIndicator.MINIMUM, ConfigKeySpec.ValueType.NUMBER, "System page: fewer active administrators than this raise a WARNING (0 = never). Two at go-live is the recovery path decided in A-740 (no break-glass account)", 2L),
                new ConfigKeySpec(LOCKED_WARN, ConfigKeySpec.ValueType.NUMBER, "System page: this many locked login accounts (too many failed sign-ins) raise a WARNING (0 = never)", 1L),
                new ConfigKeySpec(LOCKED_CRITICAL, ConfigKeySpec.ValueType.NUMBER, "System page: this many locked login accounts at once raise CRITICAL, possibly a password-guessing attack (0 = never)", 5L),
                new ConfigKeySpec(SESSION_TRACKING, ConfigKeySpec.ValueType.BOOLEAN, "Server-side sessions (PLATFORM-022): every sign-in is recorded, a session can be ended by an administrator or by the user signing out, and an idle session expires. Off = a token is valid until it expires. Switching it on signs everybody out once (tokens issued before are not in the session table)", false),
                new ConfigKeySpec(SESSION_IDLE, ConfigKeySpec.ValueType.NUMBER, "Idle timeout in minutes while iam.session.tracking_enabled is on: a session unused for this long ends (0 = no idle timeout; the token lifetime still applies)", 0L),
                new ConfigKeySpec(SESSION_MAX, ConfigKeySpec.ValueType.NUMBER, "Most sessions one person may have open at the same time while iam.session.tracking_enabled is on (PLATFORM-022); a new sign-in ends the oldest ones beyond the limit (0 = no limit)", 0L),
                new ConfigKeySpec(GROUP_MAPPING, ConfigKeySpec.ValueType.BOOLEAN, "Identity-provider groups assign roles at each sign-in (PLATFORM-019): the roles named in the mapping follow the groups in the token; roles that are not named in the mapping are never touched. ADMIN cannot be mapped. Off = a new user starts with no roles", false),
                new ConfigKeySpec(GROUP_CLAIM, ConfigKeySpec.ValueType.STRING, "Name of the token claim that lists the user's groups (a JSON array of names)", "groups"),
                new ConfigKeySpec(INACTIVE_DAYS, ConfigKeySpec.ValueType.NUMBER, "Users report: an active login that has not signed in for this many days (or never) is listed as inactive (0 = off)", 90L),
                new ConfigKeySpec(SCOPE_TYPES, ConfigKeySpec.ValueType.STRING_LIST, "Further organisational scope dimensions an administrator may assign to a user besides COMPANY_CODE and PLANT, e.g. COST_CENTRE, PROJECT, PURCHASING_ORG, SALES_ORG (upper case). A document rule can require a field to lie within the user's scope", List.of()),
                new ConfigKeySpec(SESSION_DAYS, ConfigKeySpec.ValueType.NUMBER, "Retention of ended server-side sessions in days (0 = keep for ever). Only the retention run deletes, and only when privacy.retention.enabled is on", 90L),
                new ConfigKeySpec(RECERT_DAYS, ConfigKeySpec.ValueType.NUMBER, "Retention of CLOSED access-review campaigns with their items in days (0 = keep for ever). The review is audit evidence: the default keeps it", 0L));
    }
}
