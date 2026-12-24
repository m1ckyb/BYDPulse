package au.jaso.naglab;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java decision & follow-up state machine for moving Wireless CarPlay and Wireless Android Auto
 * to a driver's phone (adapted from chrisfriday/build-your-profiles v1.0.2/v1.0.4, MIT).
 *
 * Rules:
 * - Never asks for a phone that is offline or lacks the projection capability (asking for an absent
 *   phone drops the currently active phone).
 * - Never sends blind when the car didn't report which phone is currently active.
 * - Disconnects the currently active projection phone first and waits up to 20 s for idle before
 *   requesting the new phone, then waits up to 60 s for arrival.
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
     * moving projection as soon as the phone is online and ready.
     */
    static Result follow(Env env, String wantMac, boolean carPlay) {
        String proto = carPlay ? "CarPlay" : "Android Auto";
        long deadline = env.nowMs() + FOLLOW_MAX_MS;
        boolean waited = false;
        while (!env.cancelled()) {
            List<Phone> all = env.phones();
            if (all == null) {
                env.log(proto + ": phone service gave no list");
                return new Result(Outcome.NO_SERVICE, "phone service gave no list");
            }
            boolean known = env.activeKnown();
            String activeMac = known ? env.activeMac() : null;
            Step step = decide(all, wantMac, carPlay, known, activeMac);
            if (step == Step.UNKNOWN) {
                env.log(proto + ": active phone unknown, not asking blind");
                return new Result(Outcome.UNKNOWN, proto + " did not report active phone");
            }
            if (step == Step.ALREADY_ON) {
                env.log(proto + ": already on target (" + number(all, find(all, wantMac)) + ")");
                return new Result(Outcome.ALREADY_ON, proto + " already on target");
            }
            if (step == Step.GO) {
                return moveNow(env, all, wantMac, activeMac, carPlay);
            }
            if (env.nowMs() >= deadline) {
                env.log(proto + ": gave up after 4 min (" + describe(all, activeMac, proto) + ")");
                return new Result(Outcome.NOT_HERE, "target phone did not come online");
            }
            if (!waited) {
                waited = true;
                env.log(proto + ": waiting for target phone (" + describe(all, activeMac, proto) + ")");
            }
            if (!env.sleep(FOLLOW_POLL_MS)) {
                return new Result(Outcome.STOPPED, "stopped");
            }
        }
        return new Result(Outcome.STOPPED, "superseded");
    }

    /** Disconnect current active phone (if another), wait for idle, connect target, verify arrival. */
    static Result moveNow(Env env, List<Phone> all, String wantMac, String activeMac, boolean carPlay) {
        String proto = carPlay ? "CarPlay" : "Android Auto";
        Phone target = find(all, wantMac);
        if (target == null) return new Result(Outcome.NOT_HERE, "target not found");

        // 1. Let go of currently active phone first (BYD keeps a single projection slot)
        Phone current = find(all, activeMac);
        if (current != null && !current.is(wantMac)) {
            env.log(proto + ": letting go of " + number(all, current) + " before moving to " + number(all, target));
            if (!env.letGo(current)) {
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
        return new Result(Outcome.DID_NOT_ARRIVE, miss);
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
