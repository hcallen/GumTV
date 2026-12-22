package app.gumtv;

import static org.junit.Assert.assertEquals;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/** What a purchase's page lists and plays under each filter. */
public class ContentFilterTest {
    private static Content.Entry file(String id, boolean audio) {
        Video v = new Video(id, id);
        v.audio = audio;
        return Content.Entry.video(v);
    }

    private static String tree(List<Content.Entry> entries) {
        StringBuilder b = new StringBuilder();
        for (Content.Entry e : entries) {
            b.append(b.length() > 0 ? " " : "").append(e.type == Content.HEADER ? "#" : "").append(e.title);
            if (e.type == Content.FOLDER) b.append('(').append(tree(e.inside)).append(')');
        }
        return b.toString();
    }

    private static Content purchase() {
        Content c = new Content();
        c.entries.addAll(Arrays.asList(
                Content.Entry.header("Films"), file("film1", false), file("film2", false),
                Content.Entry.header("Songs"), file("song1", true),
                Content.Entry.folder("Both", Arrays.asList(file("film3", false), file("song2", true))),
                Content.Entry.folder("OnlyFilms", Arrays.asList(file("film4", false)))));
        return c;
    }

    @Test
    public void listsOnlyWhatTheFilterShows() {
        List<Content.Entry> all = purchase().entries;
        assertEquals("#Songs song1 Both(song2)", tree(Content.shown(all, Filter.AUDIO, key -> 0)));
        // the folders come under the second heading, so it stays for them
        assertEquals("#Films film1 film2 #Songs Both(film3) OnlyFilms(film4)", tree(Content.shown(all, Filter.VIDEO, key -> 0)));
        String everything = "#Films film1 film2 #Songs song1 Both(film3 song2) OnlyFilms(film4)";
        assertEquals(everything, tree(Content.shown(all, Filter.BOTH, key -> 0)));
        assertEquals(everything, tree(Content.shown(all, Filter.ALL, key -> 0)));
    }

    @Test
    public void anUpdateIsHiddenOnlyOnceItIsKnownToHaveNone() {
        List<Content.Entry> updates = Arrays.asList(Content.Entry.link("film", "https://x/d/film"),
                Content.Entry.link("song", "https://x/d/song"), Content.Entry.link("unopened", "https://x/d/unopened"));
        int film = Filter.kind(false) | Filter.LOOKED, song = Filter.kind(true) | Filter.LOOKED;
        assertEquals("song unopened", tree(Content.shown(updates, Filter.AUDIO,
                key -> key.equals(News.key("https://x/d/film")) ? film : key.equals(News.key("https://x/d/song")) ? song : 0)));
    }

    private static String playlist(String from, Filter filter) {
        StringBuilder b = new StringBuilder();
        for (Video v : purchase().playlist(from, filter)) b.append(v.id).append(' ');
        return b.toString().trim();
    }

    @Test
    public void theNextSongIsNotAVideo() {
        assertEquals("song1 song2", playlist("song1", Filter.AUDIO));
        assertEquals("film1 film2 film3 film4", playlist("film1", Filter.VIDEO));
        assertEquals("film1 film2 song1 film3 song2 film4", playlist("song1", Filter.BOTH));
        assertEquals("a file the filter hides still plays", "film1 film2 song1 film3 song2 film4", playlist("film1", Filter.AUDIO));
    }

    @Test
    public void anotherFilterKeepsTheOpenFolder() {
        Content c = purchase();
        List<Content.Entry> open = Arrays.asList(c.entries.get(5));
        assertEquals("Both(song2)", tree(Content.reopen(Content.shown(c.entries, Filter.AUDIO, key -> 0), open)));
        List<Content.Entry> films = Arrays.asList(c.entries.get(6));
        assertEquals("a folder the filter empties is left", "", tree(Content.reopen(Content.shown(c.entries, Filter.AUDIO, key -> 0), films)));
    }

    @Test
    public void foldersInsideFoldersReopenInOrder() {
        Content.Entry inner = Content.Entry.folder("Inner", Arrays.asList(file("a", false)));
        Content.Entry outer = Content.Entry.folder("Outer", Arrays.asList(file("b", false), inner));
        List<Content.Entry> all = Arrays.asList(file("c", false), outer);
        assertEquals("Outer(b Inner(a)) Inner(a)", tree(Content.reopen(all, Arrays.asList(outer, inner))));
        assertEquals("Inner isn't at the top", "", tree(Content.reopen(all, Arrays.asList(inner))));
    }

    private static JSONObject untitled(String type, String file) throws Exception {
        return new JSONObject().put("type", "folder").put("name", "").put("children", new JSONArray().put(
                new JSONObject().put("id", file).put("file_name", file).put(type, "mp3".equals(type) ? "" : "/s/" + file).put("extension", type)));
    }

    @Test
    public void theSecondUnnamedFolderReopensAsItself() throws Exception {
        JSONObject props = new JSONObject().put("content", new JSONObject().put("content_items",
                new JSONArray().put(untitled("stream_url", "film")).put(untitled("mp3", "song")).put(untitled("mp3", "tune"))));
        List<Content.Entry> before = Parse.content(props, "").entries, after = Parse.content(props, "").entries;
        assertEquals("Untitled(film) Untitled(song) Untitled(tune)", tree(before));
        assertEquals("Untitled(song)", tree(Content.reopen(after, Arrays.asList(before.get(1)))));
        assertEquals("Untitled(film)", tree(Content.reopen(after, Arrays.asList(before.get(0)))));
        List<Content.Entry> audio = Content.shown(after, Filter.AUDIO, key -> 0);
        assertEquals("also when a filter hides the first", "Untitled(song)", tree(Content.reopen(audio, Arrays.asList(before.get(1)))));
        assertEquals("the first isn't there to go back to", "", tree(Content.reopen(audio, Arrays.asList(before.get(0)))));
        assertEquals("and back to everything", "Untitled(song)", tree(Content.reopen(after, Arrays.asList(audio.get(0)))));
    }
}
