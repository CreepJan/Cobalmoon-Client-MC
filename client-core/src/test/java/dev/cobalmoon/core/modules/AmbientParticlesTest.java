/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.core.modules.AtmosphereModules.AmbientParticles;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AmbientParticlesTest {
    @Test
    void coversThreeByThreeChunks() {
        assertEquals(48, AmbientParticles.HALF * 2, 1e-9, "3 chunks across");
        assertEquals(1, AmbientParticles.weight(0, 0));
        assertEquals(1, AmbientParticles.weight(15, -15), "the chunks next to you are full");
        assertTrue(AmbientParticles.weight(23.9, 0) > 0.2, "still some at the far edge");
        assertEquals(0, AmbientParticles.weight(24, 0));
    }

    @Test
    void edgeThinsWithoutSteps() {
        double prev = 1;
        for (double d = 0; d < AmbientParticles.HALF; d += 0.25) {
            double w = AmbientParticles.weight(d, d * 0.5);
            assertTrue(w <= prev + 1e-12, "never grows outwards");
            assertTrue(prev - w < 0.06, "no sudden drop at " + d);
            prev = w;
        }
    }

    @Test
    void boundedWork() {
        assertEquals(4, AmbientParticles.tries(1));
        assertEquals(48, AmbientParticles.tries(12));
        assertEquals(48, AmbientParticles.tries(99), "never more than the maximum");
    }

    @Test
    void fillMatchesALifetimeOfSpawning() {
        assertEquals(20, AmbientParticles.fillTicks(5), "short-lived particles: at least a second");
        assertEquals(66, AmbientParticles.fillTicks(66));
        assertEquals(120, AmbientParticles.fillTicks(600), "long-lived particles: a bounded burst");
        assertEquals(48 * 120, AmbientParticles.tries(12) * AmbientParticles.fillTicks(600), "the largest fill ever made");
        assertEquals(1.0, AmbientParticles.fillShare(net.minecraft.server.level.ParticleStatus.ALL));
        assertTrue(AmbientParticles.fillShare(net.minecraft.server.level.ParticleStatus.MINIMAL)
                < AmbientParticles.fillShare(net.minecraft.server.level.ParticleStatus.DECREASED));
    }
}
