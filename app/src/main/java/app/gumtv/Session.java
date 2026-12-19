package app.gumtv;

import java.util.concurrent.Callable;

/** Carry the submitting account across executor boundaries, including nested work. */
final class Session {
    private static int count;
    private static volatile Session active = new Session();
    private static final ThreadLocal<Session> owner = new ThreadLocal<>();
    private final int id = ++count;

    private Session() {}

    /** A name for work in progress that the next account won't wait for: work still queued at sign-out never runs. */
    String key(String name) {
        return id + ":" + name;
    }

    static Session current() {
        Session bound = owner.get();
        return bound == null ? active : bound;
    }

    boolean valid() {
        return this == active;
    }

    static synchronized void invalidate() {
        active = new Session();
    }

    // Only local publication belongs here. Never hold this lock over a network request.
    static synchronized void publish(Runnable write) {
        if (current().valid()) write.run();
    }

    static <T> Callable<T> task(Callable<T> work) {
        Session submitted = current();
        return () -> {
            Session previous = owner.get();
            owner.set(submitted);
            try {
                if (!submitted.valid()) throw new java.io.IOException("Signed out");
                return work.call();
            } finally {
                if (previous == null) owner.remove();
                else owner.set(previous);
            }
        };
    }

    static Runnable bind(Runnable work) {
        Callable<Void> bound = task(java.util.concurrent.Executors.callable(work, null));
        return () -> {
            try {
                bound.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception stale) {
                // The account changed while this work was queued.
            }
        };
    }
}
