package app.applepatches.extension.applemusic.lyrics;

import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class LrcRedApiClientTest {

    @Test
    public void parsesSearchHitsAndSkipsInvalidEntries() throws Exception {
        String json = "{"
                + "\"hits\": ["
                + "  {\"isrc\": \"GBUM71029604\", \"title\": \"Bohemian Rhapsody (Remastered 2011)\", \"artist\": \"Queen\", \"album\": \"A Night at the Opera\", \"duration\": 356.52},"
                + "  {\"isrc\": \"\", \"title\": \"Missing ISRC\", \"artist\": \"Nobody\"},"
                + "  {\"isrc\": \"JPP301900716\", \"title\": \"夜に駆ける\", \"artist\": \"YOASOBI\", \"duration\": 261.013}"
                + "],"
                + "\"next\": \"p2\""
                + "}";

        List<LrclibModels.SearchSummary> hits = LrcRedApiClient.parseSearchHits(json);
        assertEquals(2, hits.size());

        LrclibModels.SearchSummary first = hits.get(0);
        assertEquals(LrclibModels.OnlineProvider.LRC_RED, first.provider);
        assertEquals("GBUM71029604", first.externalId);
        assertEquals("Bohemian Rhapsody (Remastered 2011)", first.trackName);
        assertEquals("Queen", first.artistName);
        assertEquals("A Night at the Opera", first.albumName);
        assertEquals(356.52, first.duration, 0.01);
        assertTrue(first.syncUnknown);

        LrclibModels.SearchSummary second = hits.get(1);
        assertEquals("JPP301900716", second.externalId);
        assertEquals("夜に駆ける", second.trackName);
        assertEquals("YOASOBI", second.artistName);
    }

    @Test
    public void validatesIsrcAndFileUrls() {
        assertTrue(LrcRedApiClient.isValidIsrc("GBUM71029604"));
        assertTrue(LrcRedApiClient.isValidIsrc(" JPP301900716 "));
        assertFalse(LrcRedApiClient.isValidIsrc(""));
        assertFalse(LrcRedApiClient.isValidIsrc(null));
        assertFalse(LrcRedApiClient.isValidIsrc("../etc/passwd"));
        assertFalse(LrcRedApiClient.isValidIsrc("GBUM71029604?x=1"));

        assertEquals("https://lrc.red/s/GBUM71029604.ttml",
                LrcRedApiClient.resolveSafeFileUrl("https://lrc.red/s/GBUM71029604.ttml"));
        assertEquals("https://lrc.red/s/GBUM71029604.lrc",
                LrcRedApiClient.resolveSafeFileUrl("/s/GBUM71029604.lrc"));
        assertNull(LrcRedApiClient.resolveSafeFileUrl("https://evil.example/payload.ttml"));
        assertNull(LrcRedApiClient.resolveSafeFileUrl("http://lrc.red/s/GBUM71029604.ttml"));
        assertNull(LrcRedApiClient.resolveSafeFileUrl(""));
    }

    @Test
    public void roundTripsLrcRedRecordAndOverrideJson() throws Exception {
        LrclibModels.LyricsRecord rec = new LrclibModels.LyricsRecord(
                -1L,
                "Bohemian Rhapsody",
                "Queen",
                "A Night at the Opera",
                356.52,
                false,
                true,
                null,
                null,
                null,
                LrclibModels.OnlineProvider.LRC_RED,
                "GBUM71029604",
                "<tt>test</tt>"
        );
        JSONObject recJson = rec.toJson();
        LrclibModels.LyricsRecord parsedRec = LrclibModels.LyricsRecord.fromJson(recJson);
        assertNotNull(parsedRec);
        assertEquals(LrclibModels.OnlineProvider.LRC_RED, parsedRec.provider);
        assertEquals("GBUM71029604", parsedRec.externalId);
        assertEquals("<tt>test</tt>", parsedRec.ttml);
        assertTrue(parsedRec.hasSynced());

        LrclibModels.TrackOverride ov = new LrclibModels.TrackOverride(
                "12345",
                "Bohemian Rhapsody",
                "Queen",
                LrclibModels.OverrideMode.FORCE_LRC_RED_ISRC,
                -1L,
                250,
                1700000000L,
                "",
                false,
                "GBUM71029604"
        );
        JSONObject ovJson = ov.toJson();
        LrclibModels.TrackOverride parsedOv = LrclibModels.TrackOverride.fromJson("12345", ovJson);
        assertNotNull(parsedOv);
        assertEquals(LrclibModels.OverrideMode.FORCE_LRC_RED_ISRC, parsedOv.mode);
        assertEquals("GBUM71029604", parsedOv.lrcRedIsrc);
        assertEquals(250, parsedOv.offsetMs);
        assertFalse(parsedOv.isEmpty());
    }
}
