package au.jaso.naglab;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java decision & follow-up state machine for moving Wireless CarPlay and Wireless Android Auto
 * to a driver's phone (adapted from chrisfriday/build-your-profiles v1.0.2–v1.0.5, MIT).
 *
 * Rules:
 * - Never sends blind when the car didn't report which phone is currently active.
 * - If the target phone is connected & ready, disconnects the active phone (if another), waits up
 *   to 20 s for idle, requests the target phone, and waits up to 60 s for arrival.
 * - If the target phone is listed & supports wireless CarPlay but is NOT connected (common when
 *   another phone already holds CarPlay, because it never connects by itself), waits 10 s then asks
 *   for it once anyway; if it does not arrive within 60 s, gives CarPlay back to the phone that had it.
 * - Follows a phone that connects late (up to 4 min, continuing even after the car sets off),
 *   stopping immediately if superseded by a newer driver switch (generation mismatch).
 * - Privacy-safe logging: never writes phone names or full MACs (only "phone N").
 */
final class ProjectionSwitch {
    static final int IDLE_STEPS = 20;
    static final long IDLE_STEP_MS = 1_000L;
    static final int ARRIVE_STEPS = 40;
    static final long ARRIVE_STEP_MS = 1_500L;
    static final long FOLLOW_MAX_MS = 4 * 60_000L;
    static final long FOLLOW_POLL_MS = 5_000L;
    /** Wait 10 s for an offline wireless-CarPlay phone before asking anyway once (build-your-profiles v1.0.5). */
    static final long ASK_ANYWAY_MS = 10_000L;

    static final class Phone {
        final String id, mac;
        final boolean connected, wirelessCarPlay, wirelessAndroidAuto;

        Phone(String id, String mac, boolean connected, boolean wirelessCarPlay, boolean wirelessAndroidAuto) {
            this.id = id;
            this.mac = mac;
            this.connected = connected;
            this.wirelessCarPlay = wirelessCarPlay;
            this.wirelessAndroidAuto = wirelessAndroidAuto;
        }

        boolean is(String addr) {
            return mac != null && addr != null && mac.equalsIgnoreCase(addr);
        }

        boolean readyFor(boolean carPlay) {
            return connected && (carPlay ? wirelessCarPlay : wirelessAndroidAuto);
        }
    }

    enum Step {
        GO,
        ALREADY_ON,
        NOT_HERE,
        UNKNOWN
    }

    enum Outcome {
        ARRIVED,
        ALREADY_ON,
        NO_SERVICE,
        UNKNOWN,
        NOT_HERE,
        REFUSED,
        DID_NOT_ARRIVE,
        STOPPED
    }

    static final class Result {
        final Outcome outcome;
        final String detail;

        Result(Outcome outcome, String detail) {
            this.outcome = outcome;
            this.detail = detail;
        }
    }

    interface Env {
        List<Phone> phones();
        boolean activeKnown();
        String activeMac();
        boolean letGo(Phone phone);
        boolean connect(Phone phone);
        String failure();
        void log(String line);
        boolean sleep(long ms);
        boolean cancelled();
        long nowMs();
    }

    private ProjectionSwitch() {}

    static Step decide(List<Phone> phones, String wantMac, boolean carPlay, boolean activeKnown, String activeMac) {
        if (!activeKnown) return Step.UNKNOWN;
        if (phones == null || wantMac == null) return Step.NOT_HERE;
        for (Phone p : phones) {
            if (!p.is(wantMac)) continue;
            if (p.is(activeMac)) return Step.ALREADY_ON;
            return p.readyFor(carPlay) ? Step.GO : Step.NOT_HERE;
        }
        return Step.NOT_HERE;
    }

    static Phone find(List<Phone> phones, String mac) {
        if (phones == null || mac == null) return null;
        for (Phone p : phones) if (p.is(mac)) return p;
        return null;
    }

    static String number(List<Phone> phones, Phone p) {
        if (phones == null || p == null) return "phone ?";
        int idx = phones.indexOf(p);
        return idx >= 0 ? ("phone " + (idx + 1)) : "phone ?";
    }

    static String describe(List<Phone> phones, String activeMac, String protoLabel) {
        if (phones == null) return "no phone list";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < phones.size(); i++) {
            Phone p = phones.get(i);
            if (i > 0) sb.append("; ");
            sb.append("phone ").append(i + 1);
            if (p.is(activeMac)) sb.append(" (on ").append(protoLabel).append(')');
            sb.append(": online=").append(p.connected ? "yes" : "no")
                    .append(", cp=").append(p.wirelessCarPlay ? "yes" : "no")
                    .append(", aa=").append(p.wirelessAndroidAuto ? "yes" : "no");
        }
        return sb.toString();
    }

    /**
     * Follow a driver's phone up to FOLLOW_MAX_MS (continues even after setting off),
     * moving projection as soon as the phone is online and ready — or after ASK_ANYWAY_MS
     * once for an offline wireless-CarPlay phone, giving CarPlay back to the previous phone
     * if the target does not arrive.
     */
    static Result follow(Env env, String wantMac, boolean carPlay) {
        String proto = carPlay ? "CarPlay" : "Android Auto";
        long startMs = env.nowMs();
        long deadline = startMs + FOLLOW_MAX_MS;
        boolean askedAway = false;
        String lastSeen = null;
        while (!env.cancelled()) {
            List<Phone> all = env.phones();
            if (all == null) {
                env.log(proto + ": phone service gave no list");
                return new Result(Outcome.NO_SERVICE, "phone service gave no list");
            }
            boolean known = env.activeKnown();
            String activeMac = known ? env.activeMac() : null;
            Step step = decide(all, wantMac, carPlay, known, activeMac);
            Phone wanted = find(all, wantMac);
            String seen = proto + ": wanted " + (wanted == null ? "unlisted" : number(all, wanted))
                    + ", step " + step + ", car lists " + describe(all, activeMac, proto);
            if (!seen.equals(lastSeen)) {
                env.log(seen);
                lastSeen = seen;
            }
            if (step == Step.UNKNOWN) {
                env.log(proto + ": active phone unknown, not asking blind");
                return new Result(Outcome.UNKNOWN, proto + " did not report active phone");
            }
            if (step == Step.ALREADY_ON) {
                return new Result(Outcome.ALREADY_ON, proto + " already on target");
            }
            if (step == Step.GO) {
                return moveNow(env, all, wantMac, activeMac, carPlay, false);
            }
            // v1.0.5: while another phone holds CarPlay, the target phone never connects by itself.
            // Wait 10 s, then ask for it once anyway; if it does not arrive, give CarPlay back.
            boolean canAskAway = carPlay && !askedAway && wanted != null && !wanted.connected
                    && wanted.wirelessCarPlay && (env.nowMs() - startMs) >= ASK_ANYWAY_MS;
            if (canAskAway) {
                askedAway = true;
                env.log(proto + ": target not connected after 10 s, asking for it anyway");
                Result attempt = moveNow(env, all, wantMac, activeMac, true, true);
                if (attempt.outcome == Outcome.ARRIVED || attempt.outcome == Outcome.STOPPED) {
                    return attempt;
                }
            }
            if (env.nowMs() >= deadline) {
                env.log(proto + ": gave up after 4 min (" + describe(all, activeMac, proto) + ")");
                return new Result(askedAway ? Outcome.DID_NOT_ARRIVE : Outcome.NOT_HERE,
                        askedAway ? "target phone did not arrive" : "target phone did not come online");
            }
            if (!env.sleep(FOLLOW_POLL_MS)) {
                return new Result(Outcome.STOPPED, "stopped");
            }
        }
        return new Result(Outcome.STOPPED, "superseded");
    }

    /** Disconnect current active phone (if another), wait for idle, connect target, verify arrival. */
    static Result moveNow(Env env, List<Phone> all, String wantMac, String activeMac, boolean carPlay) {
        return moveNow(env, all, wantMac, activeMac, carPlay, false);
    }

    static Result moveNow(Env env, List<Phone> all, String wantMac, String activeMac,
                          boolean carPlay, boolean giveBackOnMiss) {
        String proto = carPlay ? "CarPlay" : "Android Auto";
        Phone target = find(all, wantMac);
        if (target == null) return new Result(Outcome.NOT_HERE, "target not found");

        // 1. Let go of currently active phone first (BYD keeps a single projection slot)
        Phone current = find(all, activeMac);
        Phone had = (current != null && !current.is(wantMac)) ? current : null;
        if (had != null) {
            env.log(proto + ": letting go of " + number(all, had) + " before moving to " + number(all, target));
            if (!env.letGo(had)) {
                String why = env.failure();
                env.log(proto + ": disconnect refused (" + why + ")");
                return new Result(Outcome.REFUSED, why != null ? why : "disconnect refused");
            }
            for (int i = 0; i < IDLE_STEPS; i++) {
                if (env.cancelled() || !env.sleep(IDLE_STEP_MS)) return new Result(Outcome.STOPPED, "stopped");
                if (env.activeKnown() && env.activeMac() == null) break;
            }
        }

        // 2. Request projection on target phone
        if (env.cancelled()) return new Result(Outcome.STOPPED, "superseded");
        env.log(proto + ": requesting " + number(all, target));
        if (!env.connect(target)) {
            String why = env.failure();
            env.log(proto + ": connect refused (" + why + ")");
            if (giveBackOnMiss) giveBack(env, had, proto);
            return new Result(Outcome.REFUSED, why != null ? why : "connect refused");
        }

        // 3. Wait for projection to arrive (read-back verification)
        String lastActive = null;
        for (int i = 0; i < ARRIVE_STEPS; i++) {
            if (env.cancelled() || !env.sleep(ARRIVE_STEP_MS)) return new Result(Outcome.STOPPED, "stopped");
            if (env.activeKnown()) {
                lastActive = env.activeMac();
                if (target.is(lastActive)) {
                    env.log(proto + ": arrived on " + number(all, target));
                    return new Result(Outcome.ARRIVED, proto + " moved to " + number(all, target));
                }
            }
        }
        String miss = lastActive == null ? (proto + " ended and no phone is on it")
                : (proto + " stayed on another phone");
        env.log(proto + ": " + miss);
        if (giveBackOnMiss) giveBack(env, had, proto);
        return new Result(Outcome.DID_NOT_ARRIVE, miss);
    }

    /** Give projection back to the phone that had it, only when no phone is on it now. */
    private static void giveBack(Env env, Phone had, String proto) {
        if (had == null || env.cancelled()) return;
        if (!env.activeKnown() || env.activeMac() != null) return;
        env.log(proto + ": target did not come, giving it back to previous phone");
        env.connect(had);
    }

    /** Privacy-safe ring buffer of recent projection log lines for Car Report (max 25 lines). */
    static final class LogRing {
        private final List<String> lines = new ArrayList<>();
        private final int max;

        LogRing(int max) { this.max = max; }

        synchronized void add(String line) {
            if (line == null || line.isEmpty()) return;
            lines.add(line);
            while (lines.size() > max) lines.remove(0);
        }

        synchronized List<String> snapshot() {
            return new ArrayList<>(lines);
        }
    }
}
