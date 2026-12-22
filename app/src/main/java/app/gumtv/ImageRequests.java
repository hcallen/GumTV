package app.gumtv;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/** Changing a target and dropping an unwanted job must never race. */
final class ImageRequests<T> {
    private final WeakHashMap<T, String> targets = new WeakHashMap<>();
    /** What each target has on it now; asking for anything else clears it. */
    private final WeakHashMap<T, String> shown = new WeakHashMap<>();
    private final Set<String> loading = new HashSet<>();

    synchronized boolean bind(T target, String key, boolean fetch) {
        targets.put(target, key);
        shown.remove(target);
        return fetch && loading.add(key);
    }

    synchronized void show(T target, String key) {
        shown.put(target, key);
    }

    synchronized boolean shows(T target, String key) {
        return key.equals(shown.get(target));
    }

    synchronized boolean needed(String key) {
        if (targets.containsValue(key)) return true;
        loading.remove(key);
        return false;
    }

    synchronized List<T> finish(String key) {
        loading.remove(key);
        List<T> waiting = new ArrayList<>();
        targets.forEach((target, value) -> {
            if (key.equals(value)) waiting.add(target);
        });
        return waiting;
    }
}
