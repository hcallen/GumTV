package app.gumtv;

import java.util.function.Consumer;

/** Owns a single delayed task for the visible portion of an activity's lifecycle. */
final class VisibleTask implements Runnable {
    private final Consumer<Runnable> schedule, cancel;
    private final Runnable work;
    private boolean visible;

    VisibleTask(Consumer<Runnable> schedule, Consumer<Runnable> cancel, Runnable work) {
        this.schedule = schedule;
        this.cancel = cancel;
        this.work = work;
    }

    void visible(boolean value) {
        if (visible == value) return;
        visible = value;
        if (value) schedule.accept(this);
        else cancel.accept(this);
    }

    @Override public void run() {
        if (!visible) return;
        work.run();
        if (visible) schedule.accept(this);
    }
}
