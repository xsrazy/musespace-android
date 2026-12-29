/*
 * MuseSpace
 * Copyright 2026 Rahmatul Usra (Xsrazy)
 *
 * Created by Rahmatul Usra.
 *
 * Website: https://xsrazy.com
 * GitHub:  https://github.com/xsrazy
 * Email:   email@xsrazy.com
 *
 * Licensed under the Apache License, Version 2.0.
 */
package tech.musespace.app

/**
 * The dashboard's one-at-a-time quota check queue (v1.5.14).
 *
 * Pure logic, no Android types, so the ordering rules can be
 * unit-tested off-device: the dashboard plans a run from its
 * card order (which already sorts pinned accounts first),
 * keeps only accounts that hold a session on this phone, and
 * then works through the list strictly one account at a time -
 * each check boots a whole account process with its own
 * WebView, so two at once would be heavy and three would be a
 * mess. A card pill tap during a run does not start a second
 * check for that account; it moves the account to the front of
 * the pending list instead.
 */
object QuotaQueuePlanner {

    /**
     * Builds the work list for one queue run: [orderedSlots] is
     * the dashboard's display order (pinned first, then the
     * fullest weekly limit, then name - the order the cards are
     * built in), and only slots whose session profile exists on
     * disk are kept, first occurrence wins. Accounts that never
     * signed in on this phone have nothing a check could read,
     * so they are not queued; sleeping accounts ARE queued -
     * the headless read does not wake them.
     */
    fun plan(
        orderedSlots: List<String>,
        hasSession: (String) -> Boolean,
    ): List<String> {
        val seen = HashSet<String>()
        val out = ArrayList<String>()
        for (slot in orderedSlots) {
            if (!seen.add(slot)) continue
            if (!hasSession(slot)) continue
            out.add(slot)
        }
        return out
    }
}

/**
 * The mutable queue the dashboard works through. One slot is
 * [current] (its check is running) and the rest wait in
 * [pending] order. Not thread-safe by design: the dashboard
 * touches it only on the main thread.
 */
class QuotaQueue {

    private val pending = ArrayDeque<String>()

    /** The slot whose check is running right now, if any. */
    var current: String? = null
        private set

    /** True while a check is running or waiting to run. */
    val isActive: Boolean get() = current != null || pending.isNotEmpty()

    /** Slots still waiting, in the order they will run. */
    fun pendingSnapshot(): List<String> = pending.toList()

    fun isPending(slotId: String): Boolean = pending.contains(slotId)

    /**
     * Replaces the waiting list with [slots] (a fresh plan).
     * The running slot is never duplicated into the list, and
     * duplicates inside [slots] collapse to their first spot.
     */
    fun enqueuePlan(slots: List<String>) {
        pending.clear()
        val seen = HashSet<String>()
        for (slot in slots) {
            if (slot == current) continue
            if (!seen.add(slot)) continue
            pending.addLast(slot)
        }
    }

    /**
     * Moves the head of the waiting list into [current] and
     * returns it; returns the running slot unchanged when a
     * check is already running, and null when nothing waits.
     */
    fun startNext(): String? {
        current?.let { return it }
        if (pending.isEmpty()) return null
        val next = pending.removeFirst()
        current = next
        return next
    }

    /** Marks the running check done and clears [current]. */
    fun completeCurrent() {
        current = null
    }

    /**
     * A card pill tap during a run (v1.5.14): the account jumps
     * to the front of the waiting list so it is served next,
     * without ever being checked twice. A tap for the running
     * account changes nothing, and a tap for an account that is
     * not waiting inserts it at the front.
     */
    fun prioritize(slotId: String) {
        if (slotId == current) return
        pending.remove(slotId)
        pending.addFirst(slotId)
    }

    /** Drops every waiting slot (the running one is untouched). */
    fun clearPending() {
        pending.clear()
    }
}
