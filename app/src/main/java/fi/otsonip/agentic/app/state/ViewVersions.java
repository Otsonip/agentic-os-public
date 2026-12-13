package fi.otsonip.agentic.app.state;

import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.version.DiffEntry;
import fi.otsonip.agentic.core.version.UiVersion;
import fi.otsonip.agentic.core.version.UiVersionManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The bridge between the agent loop and version history: one manager per user (view ids are only
 * unique inside a user), warmed from disk on first touch, written back on every change.
 *
 * <p>Deliberately thin. The rules live in {@link UiVersionManager}; this class only knows who owns
 * which manager and when to persist. Everything here is safe to call from the tool thread.
 */
@Component
public class ViewVersions {

    private final VersionStore store;
    private final Map<String, UiVersionManager> byUser = new ConcurrentHashMap<>();

    public ViewVersions(VersionStore store) {
        this.store = store;
    }

    /** Records a rendered or patched surface as the next version and returns the window. */
    public UiVersionManager.Window record(String userId, String viewId, Surface surface, String reason,
                                          Integer parentVersion) {
        return record(userId, viewId, surface, reason, parentVersion, null);
    }

    /** The Lua door also keeps the module, so events can be replayed against it later. */
    public UiVersionManager.Window record(String userId, String viewId, Surface surface, String reason,
                                          Integer parentVersion, String luaSource) {
        return record(userId, viewId, surface, reason, parentVersion, luaSource, null);
    }

    /** Also remembers the fingerprint of the simulation input the surface was built from. */
    public UiVersionManager.Window record(String userId, String viewId, Surface surface, String reason,
                                          Integer parentVersion, String luaSource, String inputFingerprint) {
        String user = user(userId);
        UiVersionManager manager = loaded(user, viewId);
        UiVersionManager.Window w = manager.create(viewId, surface, UiVersion.Author.ai("agent"),
                reason, parentVersion, UiVersionManager.StateTransfer.PRESERVE_MATCHING, luaSource,
                inputFingerprint);
        store.save(user, w);
        return w;
    }

    /** A human edit: same mechanism, different author, so the timeline tells the truth. */
    public UiVersionManager.Window recordHuman(String userId, String viewId, Surface surface, String reason) {
        String user = user(userId);
        UiVersionManager manager = loaded(user, viewId);
        UiVersionManager.Window w = manager.create(viewId, surface, UiVersion.Author.human(user),
                reason, null, UiVersionManager.StateTransfer.PRESERVE_MATCHING);
        store.save(user, w);
        return w;
    }

    public Optional<UiVersionManager.Window> window(String userId, String viewId) {
        String user = user(userId);
        UiVersionManager manager = loaded(user, viewId);
        return manager.window(viewId);
    }

    public UiVersionManager.Window checkout(String userId, String viewId, int version,
                                            UiVersionManager.StateTransfer mode) {
        String user = user(userId);
        UiVersionManager.Window w = loaded(user, viewId).checkout(viewId, version, mode);
        store.save(user, w);
        return w;
    }

    /** A UI event: state only, same version, new revision. Persisted so a reload keeps the values. */
    public UiVersionManager.Window applyState(String userId, String viewId, String action,
                                              Map<String, Object> inputs) {
        return applyState(userId, viewId, action, inputs, null);
    }

    /** A UI event that rebuilt the surface (Lua {@code on_event}): state and picture move together. */
    public UiVersionManager.Window applyState(String userId, String viewId, String action,
                                              Map<String, Object> inputs, Surface rebuilt) {
        String user = user(userId);
        UiVersionManager.Window w = loaded(user, viewId).applyState(viewId, action, inputs, rebuilt);
        store.save(user, w);
        return w;
    }

    public List<DiffEntry> diff(String userId, String viewId, int from, int to) {
        return loaded(user(userId), viewId).diff(viewId, from, to);
    }

    /** View ids with a saved history for this user. */
    public List<String> views(String userId) {
        return store.list(user(userId));
    }

    private UiVersionManager loaded(String user, String viewId) {
        UiVersionManager manager = byUser.computeIfAbsent(user, u -> new UiVersionManager());
        if (viewId != null && !manager.knows(viewId)) {
            store.load(user, viewId).ifPresent(manager::restore);
        }
        return manager;
    }

    private static String user(String userId) {
        return userId == null || userId.isBlank() ? "anonymous" : userId;
    }
}
