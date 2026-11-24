package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StreamerModeTest {
    @Test
    void positionLinesOfF3AreMasked() {
        assertEquals("XYZ: •••", StreamerMode.maskF3("XYZ: 12.500 / 64.00000 / -300.700", "•••"));
        assertEquals("Block: •••", StreamerMode.maskF3("Block: 12 64 -301 [12 0 3]", "•••"));
        assertEquals("Targeted Block: ***", StreamerMode.maskF3("Targeted Block: 1, 2, 3", "***"));
        assertEquals("Facing: north (Towards negative Z)", StreamerMode.maskF3("Facing: north (Towards negative Z)", "•••"));
        assertEquals("Minecraft 26.3 (vanilla)", StreamerMode.maskF3("Minecraft 26.3 (vanilla)", "•••"));
    }

    @Test
    void serverNamesThatGiveTheAddressAwayAreReplaced() {
        assertEquals("Hypixel", StreamerMode.serverLabel(StreamerMode.ServerShow.NAME, "Hypixel", "mc.hypixel.net", "Server"));
        assertEquals("Server", StreamerMode.serverLabel(StreamerMode.ServerShow.NAME, "mc.hypixel.net", "mc.hypixel.net", "Server"));
        assertEquals("Server", StreamerMode.serverLabel(StreamerMode.ServerShow.NAME, "My 192.168.1.20 box", "192.168.1.20:25565", "Server"));
        assertEquals("Server", StreamerMode.serverLabel(StreamerMode.ServerShow.CUSTOM, "Hypixel", "mc.hypixel.net", " "), "blank text: a plain word");
        assertEquals("PvP", StreamerMode.serverLabel(StreamerMode.ServerShow.CUSTOM, "Hypixel", "mc.hypixel.net", "PvP"));
        assertNull(StreamerMode.serverLabel(StreamerMode.ServerShow.NOTHING, "Hypixel", "mc.hypixel.net", "PvP"));
        assertTrue(StreamerMode.looksLikeAddress("play.example.net", ""));
        assertFalse(StreamerMode.looksLikeAddress("Survival with friends", "play.example.net"));
    }

    @Test
    void streamingProgramsAreRecognised() {
        List<String> apps = StreamerMode.appList("OBS64, Streamlabs OBS.exe ,, xsplit.core");
        assertEquals(List.of("obs64", "streamlabs obs", "xsplit.core"), apps);
        assertTrue(StreamerMode.isApp("C:\\Program Files\\obs-studio\\bin\\64bit\\obs64.exe", apps));
        assertTrue(StreamerMode.isApp("/usr/bin/OBS64", apps));
        assertFalse(StreamerMode.isApp("C:\\Games\\obs64-helper.exe", apps));
    }
}
