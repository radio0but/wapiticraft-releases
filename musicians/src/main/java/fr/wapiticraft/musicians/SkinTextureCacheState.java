package fr.wapiticraft.musicians;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Small thread-safe cache-load state machine shared with no-network GameTests. */
public final class SkinTextureCacheState {
    private final Set<String> pending = new HashSet<>();
    private final Set<String> loaded = new HashSet<>();
    private final Map<String, byte[]> deferredPayloads = new HashMap<>();

    /** Starts a disk read or decode only if there is no existing work/result for this key. */
    public synchronized boolean begin(String id) {
        return !loaded.contains(id) && pending.add(id);
    }

    /** Returns payload bytes for immediate decoding, or stores them behind an in-flight disk load. */
    public synchronized byte[] offerPayload(String id, byte[] bytes) {
        if (loaded.contains(id) || bytes == null) return null;
        if (pending.add(id)) return bytes.clone();
        deferredPayloads.put(id, bytes.clone());
        return null;
    }

    /** Completes an unsuccessful load and atomically hands off any waiting network payload. */
    public synchronized byte[] finish(String id) {
        pending.remove(id);
        byte[] waiting = deferredPayloads.remove(id);
        if (waiting == null || loaded.contains(id)) return null;
        pending.add(id);
        return waiting;
    }

    public synchronized void markLoaded(String id) {
        loaded.add(id);
        pending.remove(id);
        deferredPayloads.remove(id);
    }

    public synchronized boolean isLoaded(String id) { return loaded.contains(id); }
    public synchronized boolean isPending(String id) { return pending.contains(id); }
}
