package harness;

import com.alphaxine.alphavyne.platform.iam.internal.IamStore;
import com.alphaxine.alphavyne.platform.iam.internal.MfaGate;
import java.util.Set;

/** Harness-only: the browser suites for non-MFA screens sign in with a password alone. The MFA suite starts the harness with harness.mfa=on (real PolicyMfaGate). */
public final class HarnessNoMfa implements MfaGate {
    @Override public boolean required(IamStore.User user, Set<String> permissions) { return false; }
}
