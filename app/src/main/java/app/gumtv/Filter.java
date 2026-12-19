package app.gumtv;

import java.util.Locale;

/** Which purchases the library shows, by what's in them. */
enum Filter {
    AUDIO("Audio", 2), VIDEO("Video", 1), BOTH("Audio and video", 3), ALL("All", 0);

    /** Added to the kinds found in a purchase once all of it has been looked through, so the rest are known to be missing. */
    static final int LOOKED = 4;

    final String label;
    final int kinds;

    Filter(String label, int kinds) {
        this.label = label;
        this.kinds = kinds;
    }

    static Filter now() {
        String name = Store.prefs().getString("filter", "");
        for (Filter f : values()) if (f.name().equals(name)) return f;
        return BOTH;
    }

    void choose() {
        Store.prefs().edit().putString("filter", name()).apply();
    }

    static int kind(boolean audio) {
        return (audio ? AUDIO : VIDEO).kinds;
    }

    static int kinds(Content c) {
        int found = 0;
        for (Video v : c.videos()) found |= kind(v.audio);
        return found;
    }

    boolean shows(boolean audio) {
        return this == ALL || (kinds & kind(audio)) != 0;
    }

    /** Whether something with these kinds in it has what this filter shows. Null when it hasn't all been looked through. */
    Boolean in(int found) {
        return this == ALL || (found & kinds) != 0 ? Boolean.TRUE : (found & LOOKED) != 0 ? Boolean.FALSE : null;
    }

    /** "audio or video" */
    String any() {
        return label.toLowerCase(Locale.ROOT).replace(" and ", " or ");
    }
}
