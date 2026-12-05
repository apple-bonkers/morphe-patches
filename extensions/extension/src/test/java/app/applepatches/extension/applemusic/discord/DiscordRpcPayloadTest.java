package app.applepatches.extension.applemusic.discord;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public final class DiscordRpcPayloadTest {

    @Test
    public void buildsFullPlayingPresenceWithAllOptionsEnabled() throws Exception {
        DiscordGatewayClient.PresenceData data = new DiscordGatewayClient.PresenceData(
                "Bohemian Rhapsody",
                "Queen",
                "A Night at the Opera",
                355_000L,
                45_000L,
                true,
                "mp:external/abc/https/is1-ssl.mzstatic.com/cover.jpg",
                "https://music.apple.com/song/1440806041"
        );
        DiscordGatewayClient.Options opts = new DiscordGatewayClient.Options(true, true, true, true, true);

        JSONObject root = DiscordGatewayClient.buildPresenceJson(data, opts, 1_700_000_000_000L);
        assertEquals(3, root.getInt("op"));
        JSONObject d = root.getJSONObject("d");
        JSONArray activities = d.getJSONArray("activities");
        assertEquals(1, activities.length());

        JSONObject act = activities.getJSONObject(0);
        assertEquals("Apple Music", act.getString("name"));
        assertEquals(2, act.getInt("type"));
        assertEquals("Bohemian Rhapsody", act.getString("details"));
        assertEquals("Queen", act.getString("state"));

        JSONObject ts = act.getJSONObject("timestamps");
        assertEquals(1_700_000_000_000L - 45_000L, ts.getLong("start"));
        assertEquals(1_700_000_000_000L - 45_000L + 355_000L, ts.getLong("end"));

        JSONObject assets = act.getJSONObject("assets");
        assertEquals("mp:external/abc/https/is1-ssl.mzstatic.com/cover.jpg", assets.getString("large_image"));
        assertEquals("A Night at the Opera", assets.getString("large_text"));

        assertEquals("Listen on Apple Music", act.getJSONArray("buttons").getString(0));
        assertEquals("https://music.apple.com/song/1440806041",
                act.getJSONObject("metadata").getJSONArray("button_urls").getString(0));
    }

    @Test
    public void clearsOrShowsPausedBasedOnClearOnPauseOption() throws Exception {
        DiscordGatewayClient.PresenceData paused = new DiscordGatewayClient.PresenceData(
                "Creep",
                "Radiohead",
                "Pablo Honey",
                238_000L,
                60_000L,
                false,
                "mp:external/xyz/cover.jpg",
                ""
        );

        JSONObject cleared = DiscordGatewayClient.buildPresenceJson(
                paused, new DiscordGatewayClient.Options(true, true, true, true, true), 1_700_000_000_000L);
        assertEquals(0, cleared.getJSONObject("d").getJSONArray("activities").length());

        JSONObject kept = DiscordGatewayClient.buildPresenceJson(
                paused, new DiscordGatewayClient.Options(false, false, true, false, false), 1_700_000_000_000L);
        JSONArray activities = kept.getJSONObject("d").getJSONArray("activities");
        assertEquals(1, activities.length());
        JSONObject act = activities.getJSONObject(0);
        assertEquals("Radiohead (Paused)", act.getString("state"));
        assertFalse(act.has("timestamps"));
        assertFalse(act.has("assets"));
        assertFalse(act.has("buttons"));
        assertNotNull(act);
        assertTrue(act.has("details"));
    }
}
