package com.tanukimao.top.hotfix;

import android.content.Context;

/**
 * Host-side contract for a Tinker-style hotfix backend.
 *
 * <p>For now this is intentionally an interface only. The Tinker runtime
 * library is on the classpath, but there is no ApplicationLike bootstrap,
 * no Tinker initialization, no patch download and no loader caller yet.
 * Nothing in the running app references this contract.</p>
 *
 * <p>When the debugging phase starts, a Tinker-backed implementation should
 * own the ApplicationLike / patch-listener / result-service wiring. A patch
 * must be signature- and hash-checked before {@link #applyPatch(Context, String)}
 * is allowed to queue it.</p>
 */
public interface HotfixManager {

    /** True when the Tinker runtime has been installed for this process. */
    boolean isInitialized();

    /**
     * Queue a locally downloaded, verified patch for the next cold start.
     *
     * @param patchPath absolute path of the patch file in app-private storage
     * @return true when the backend accepted the patch for later loading
     */
    boolean applyPatch(Context context, String patchPath);

    /** Remove loaded and pending patch data, returning to the base APK. */
    void cleanPatch(Context context);

    /** True when this process is running with a patch loaded. */
    boolean isPatchLoaded(Context context);

    /** Current patch version, or the base version when no patch is loaded. */
    String currentPatchVersion(Context context);
}
