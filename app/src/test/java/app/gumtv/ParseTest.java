package app.gumtv;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

public class ParseTest {
    private static String video(String id, String name, String extra) {
        return "{'type':'file','id':'" + id + "','file_name':'" + name + "','stream_url':'/s/tok/" + id + "','duration':600,'thumbnail_url':null" + extra + "}";
    }

    private static JSONObject json(String s) throws Exception {
        return new JSONObject(s.replace('\'', '"'));
    }

    @Test
    public void readsPageDataFromAttribute() throws Exception {
        Parse.Page p = Parse.page("<meta name=\"csrf-token\" content=\"a+b==\" inertia=\"x\"><div id=\"app\" data-page=\"{&quot;component&quot;:&quot;Library/Index&quot;,"
                + "&quot;props&quot;:{&quot;n&quot;:&quot;Tom &amp;amp; Jo&#39;s \\&quot;x\\&quot;&quot;}}\"></div>");
        assertEquals("Library/Index", p.component);
        assertEquals("a+b==", p.csrf);
        assertEquals("Tom &amp; Jo's \"x\"", p.props.getString("n"));
    }

    @Test
    public void readsPageDataFromScript() throws Exception {
        assertEquals("A", Parse.page("<script data-page=\"app\" type=\"application/json\">{\"component\":\"A\",\"props\":{}}</script>").component);
    }

    @Test
    public void readsLibrary() throws Exception {
        Parse.Library lib = Parse.library(json("{'pagination':{'page':1,'pages':3},'results':["
                + "{'product':{'name':'Course','creator':{'name':'Ada'},'thumbnail_url':null},'purchase':{'id':'p1','download_url':'https://gumroad.com/d/abc123','variants':null}},"
                + "{'product':{'name':'No access','creator':null},'purchase':{'id':'p2','download_url':null}}]}"));
        assertEquals(3, lib.pages);
        assertEquals(1, lib.products.size());
        assertEquals("Ada", lib.products.get(0).creator);
        assertEquals("", lib.products.get(0).thumb);
        assertEquals("", lib.products.get(0).variants);
    }

    @Test
    public void keepsTheCreatorsOrderAndFolders() throws Exception {
        Content c = Parse.content(json("{'token':'tok','purchase':{'product_name':'Course','seller_name':'Ada'},'content':{"
                + "'content_items':[" + video("a", "One", "") + "," + video("b", "Two", "") + "," + video("c", "Three", "") + ",{'type':'file','id':'pdf','file_name':'Notes','stream_url':null}],"
                + "'rich_content_pages':[{'title':'Week 1','description':{'type':'doc','content':[{'type':'paragraph'},{'type':'fileEmbed','attrs':{'id':'b'}},"
                + "{'type':'fileEmbedGroup','attrs':{'name':'Extras'},'content':[{'type':'fileEmbed','attrs':{'id':'a'}},{'type':'fileEmbed','attrs':{'id':'pdf'}}]}]}},"
                + "{'title':'Reading','description':{'type':'doc','content':[{'type':'fileEmbed','attrs':{'id':'pdf'}}]}}],"
                + "'posts':[{'id':'x','name':'News','view_url':'https://ada.gumroad.com/p/news?purchase_id=1'}]}}"), null);
        assertEquals("Week 1[Two Extras[One]] Three Updates News", tree(c.entries));
        assertEquals("Course", c.title);
        assertEquals("b", c.videos().get(0).id);
    }

    /** Folders as Name[contents]. */
    private static String tree(java.util.List<Content.Entry> entries) {
        StringBuilder s = new StringBuilder();
        for (Content.Entry e : entries) {
            s.append(s.length() > 0 ? " " : "").append(e.title);
            if (e.type == Content.FOLDER) s.append('[').append(tree(e.inside)).append(']');
        }
        return s.toString();
    }

    @Test
    public void skipsAFolderThatHoldsEverything() throws Exception {
        String folder = "{'type':'fileEmbedGroup','attrs':{'name':%s},'content':[{'type':'fileEmbed','attrs':{'id':'%s'}}]}";
        String start = "{'token':'tok','content':{'content_items':[" + video("a", "One", "") + "," + video("b", "Two", "") + "],'rich_content_pages':[{'title':null,'description':{'type':'doc','content':[";
        Content two = Parse.content(json(start + String.format(folder, "null", "a") + "," + String.format(folder, "'B'", "b") + "]}}]}}"), "T");
        assertEquals("Untitled[One] B[Two]", tree(two.entries));
        assertEquals(two.entries, Content.listing(two.entries));
        Content one = Parse.content(json("{'token':'tok','content':{'content_items':[{'type':'folder','name':'All','children':[" + video("a", "One", "") + "]}]}}"), "T");
        assertEquals("One", tree(Content.listing(one.entries)));
    }

    @Test
    public void keysEverythingInAPurchase() throws Exception {
        Content c = Parse.content(json("{'token':'tok','content':{'content_items':[" + video("a", "One", "") + ",{'type':'folder','name':'F','children':[" + video("b", "Two", "")
                + "]}],'posts':[{'name':'News','view_url':'https://ada.gumroad.com/p/news?purchase_id=1'}]}}"), "T");
        assertEquals("[a, b, /p/news]", News.keys(c.entries).keySet().toString());
        assertEquals("/d/abc", News.key("https://gumroad.com/d/abc"));
    }

    @Test
    public void listsFoldersWithoutPages() throws Exception {
        Content c = Parse.content(json("{'token':'tok','content':{'rich_content_pages':null,'content_items':[{'type':'folder','id':'f','name':'Part 1','children':["
                + video("a", "One", ",'latest_media_location':{'location':90,'unit':'seconds','timestamp':'2026-01-02T03:04:05.678Z'}") + "]}," + video("b", "Two", "") + "]}}"), "Given");
        assertEquals("Part 1[One] Two", tree(c.entries));
        assertEquals(90, c.videos().get(0).remotePosSec);
        assertEquals("2026-01-02T03:04:05.000Z", Parse.iso(c.videos().get(0).remoteTime));
        assertEquals("Given", c.title);
    }

    @Test
    public void findsAudioTheTvCanPlay() throws Exception {
        StringBuilder items = new StringBuilder();
        for (String ext : new String[]{"MP3", "aac", "WAV", "M4A", "FLAC", "WMA", "PDF", "ZIP"})
            items.append("{'type':'file','id':'").append(ext).append("','file_name':'").append(ext).append("','extension':'").append(ext).append("','stream_url':null,'duration':75},");
        Content c = Parse.content(json("{'token':'tok','content':{'content_items':[" + items + video("v", "Film", "") + "]}}"), "T");
        assertEquals("MP3 aac WAV M4A FLAC Film", tree(c.entries));
        assertTrue(c.videos().get(0).audio);
        assertEquals(75, c.videos().get(0).durationSec);
        assertFalse(c.videos().get(5).audio);
    }

    @Test
    public void picksStreamSources() throws Exception {
        JSONObject props = json("{'url_redirect_id':'u','purchase_id':'p','playlist':["
                + "{'external_id':'a','guid':'REAL','sources':['/r/tok/a/index.m3u8','https://files.example/attachments/ef64f2fef0d6c776a337050020423fc0/original/v.mp4?Sig=1'],"
                + "'tracks':[{'file':'/r/tok/a/s/captions.vtt','label':'English','kind':'captions'}]},"
                + "{'external_id':'b','guid':null,'sources':['/r/tok/b/stream.smil','https://files.example/b.mp4?x=1']}]}");
        Parse.Stream a = Parse.stream(props, "a");
        assertEquals("/r/tok/a/index.m3u8", a.hls);
        assertEquals("https://files.example/attachments/REAL/original/v.mp4?Sig=1", a.file);
        assertEquals("English", a.captions.get(0)[1]);
        Parse.Stream b = Parse.stream(props, "b");
        assertEquals("", b.hls);
        assertEquals("https://files.example/b.mp4?x=1", b.file);
        assertNull(Parse.stream(props, "zzz"));
    }

    @Test
    public void followsGumroadsFinishedRule() throws Exception {
        assertFalse(Parse.finished(560, 600));
        assertTrue(Parse.finished(570, 600));
        assertFalse(Parse.finished(94, 100));
        assertTrue(Parse.finished(95, 100));
        assertFalse(Parse.finished(10, 0));
    }

    @Test
    public void findsTokens() throws Exception {
        assertEquals("abc_1", Parse.token("https://gumroad.com/d/abc_1?x=1"));
        assertEquals("", Parse.token("https://ada.gumroad.com/p/news"));
    }
}
