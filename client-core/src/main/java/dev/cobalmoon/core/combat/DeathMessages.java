/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.combat;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Who killed whom, as far as the server says it: vanilla death messages ({@code death.attack.player}, {@code
 * death.attack.player.item}, {@code death.fell.assist}…) are translatable chat lines whose first argument is the
 * victim and whose second, when there is one, is the killer. They are read as they arrive in chat; nothing is asked
 * of the server.
 *
 * <p>Not every server sends them: the {@code showDeathMessages} game rule can turn them off, and some servers replace
 * them with their own plain-text lines, which are not parsed (their wording is anyone's guess). Then the answer is
 * {@link Verdict#UNKNOWN} and the caller decides what to do.
 */
public final class DeathMessages {
    public enum Verdict { BY_YOU, BY_OTHER, UNKNOWN }

    /** One death line: victim, killer (null when nobody is named) and when it arrived (ms). */
    record Death(String victim, String killer, long at) {}

    private static final Deque<Death> RECENT = new ArrayDeque<>();
    private static final long KEEP_MS = 10_000;

    private DeathMessages() {}

    /** Called for every chat line shown (from the chat mixin). Cheap: only translatable "death.*" lines are kept. */
    public static void observe(Component message) {
        if (!(message.getContents() instanceof TranslatableContents tc)) return;
        Death d = parse(tc.getKey(), tc.getArgs(), System.currentTimeMillis());
        if (d == null) return;
        synchronized (RECENT) {
            RECENT.addLast(d);
            while (RECENT.size() > 32) RECENT.removeFirst();
        }
    }

    /** A death line from its translation key and arguments, or null when it is not one. Tested. */
    static Death parse(String key, Object[] args, long now) {
        if (key == null || !key.startsWith("death.") || args == null || args.length == 0) return null;
        String victim = text(args[0]);
        String killer = args.length > 1 ? text(args[1]) : null;
        return victim.isEmpty() ? null : new Death(victim, killer == null || killer.isEmpty() ? null : killer, now);
    }

    private static String text(Object arg) {
        return arg instanceof Component c ? c.getString() : String.valueOf(arg);
    }

    /**
     * Whether the server said that {@code victim} was killed by you ({@code you}: your name or display name) within the
     * last {@code withinMs}. Tested.
     */
    public static Verdict verdict(String victim, String yourName, String yourDisplay, long now, long withinMs) {
        synchronized (RECENT) {
            RECENT.removeIf(d -> now - d.at() > KEEP_MS);
            for (var it = RECENT.descendingIterator(); it.hasNext(); ) {
                Death d = it.next();
                if (now - d.at() > withinMs || !d.victim().equals(victim)) continue;
                if (d.killer() == null) return Verdict.BY_OTHER; // fell, burnt, ... with nobody named: not your kill
                return d.killer().equals(yourName) || d.killer().equals(yourDisplay) ? Verdict.BY_YOU : Verdict.BY_OTHER;
            }
        }
        return Verdict.UNKNOWN;
    }

    /** Forgets everything (leaving a world). */
    public static void clear() {
        synchronized (RECENT) {
            RECENT.clear();
        }
    }

    /** For tests: records a death line directly. */
    static void record(String victim, String killer, long at) {
        synchronized (RECENT) {
            RECENT.addLast(new Death(victim, killer, at));
        }
    }
}
