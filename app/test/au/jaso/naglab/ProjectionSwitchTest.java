package au.jaso.naglab;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class ProjectionSwitchTest {
    private static int fails;

    public static void main(String[] args) {
        ProjectionSwitch.Phone p1 = new ProjectionSwitch.Phone("d1", "AA:BB:CC:DD:EE:01", true, true, false);
        ProjectionSwitch.Phone p2 = new ProjectionSwitch.Phone("d2", "AA:BB:CC:DD:EE:02", true, true, false);
        ProjectionSwitch.Phone p3Offline = new ProjectionSwitch.Phone("d3", "AA:BB:CC:DD:EE:03", false, true, true);
        ProjectionSwitch.Phone p4Aa = new ProjectionSwitch.Phone("d4", "AA:BB:CC:DD:EE:04", true, false, true);
        List<ProjectionSwitch.Phone> all = Arrays.asList(p1, p2, p3Offline, p4Aa);

        // Decision matrix
        eq(ProjectionSwitch.decide(all, p2.mac, true, false, null), ProjectionSwitch.Step.UNKNOWN);
        eq(ProjectionSwitch.decide(all, p1.mac, true, true, p1.mac), ProjectionSwitch.Step.ALREADY_ON);
        eq(ProjectionSwitch.decide(all, p2.mac, true, true, p1.mac), ProjectionSwitch.Step.GO);
        eq(ProjectionSwitch.decide(all, p3Offline.mac, true, true, p1.mac), ProjectionSwitch.Step.NOT_HERE);
        eq(ProjectionSwitch.decide(all, p4Aa.mac, true, true, p1.mac), ProjectionSwitch.Step.NOT_HERE);
        eq(ProjectionSwitch.decide(all, p4Aa.mac, false, true, null), ProjectionSwitch.Step.GO);

        // Move CarPlay from p1 -> p2: disconnects p1, waits idle, connects p2, confirms arrival
        FakeEnv env = new FakeEnv(Arrays.asList(p1, p2), p1.mac);
        ProjectionSwitch.Result r = ProjectionSwitch.follow(env, p2.mac, true);
        eq(r.outcome, ProjectionSwitch.Outcome.ARRIVED);
        eq(env.letGoCalls, 1);
        eq(env.connectCalls, 1);
        eq(env.activeMac, p2.mac);

        // Follow phone that comes online late (e.g. after setting off)
        FakeEnv late = new FakeEnv(Arrays.asList(p1, p3Offline), p1.mac);
        late.bringOnlineAtStep = 1;
        late.onlineTarget = new ProjectionSwitch.Phone("d3", p3Offline.mac, true, true, true);
        ProjectionSwitch.Result rLate = ProjectionSwitch.follow(late, p3Offline.mac, true);
        eq(rLate.outcome, ProjectionSwitch.Outcome.ARRIVED);
        eq(late.connectCalls, 1);

        // v1.0.5: offline wireless-CarPlay phone while p1 holds CarPlay -> asks anyway after 10 s and succeeds
        FakeEnv awayOk = new FakeEnv(Arrays.asList(p1, p3Offline), p1.mac);
        ProjectionSwitch.Result rAwayOk = ProjectionSwitch.follow(awayOk, p3Offline.mac, true);
        eq(rAwayOk.outcome, ProjectionSwitch.Outcome.ARRIVED);
        eq(awayOk.letGoCalls, 1);
        eq(awayOk.connectCalls, 1);
        eq(awayOk.activeMac, p3Offline.mac);

        // v1.0.5: offline wireless-CarPlay phone NOT in the car -> asks once after 10 s, times out, gives CarPlay back to p1
        FakeEnv awayMiss = new FakeEnv(Arrays.asList(p1, p3Offline), p1.mac);
        awayMiss.refuseArrivalForMac = p3Offline.mac;
        ProjectionSwitch.Result rAwayMiss = ProjectionSwitch.follow(awayMiss, p3Offline.mac, true);
        eq(rAwayMiss.outcome, ProjectionSwitch.Outcome.DID_NOT_ARRIVE);
        eq(awayMiss.letGoCalls, 1);
        eq(awayMiss.connectCalls, 2); // 1 attempt for p3 + 1 give-back to p1
        eq(awayMiss.activeMac, p1.mac);

        // Follow superseded by newer driver switch -> STOPPED immediately
        FakeEnv cancelled = new FakeEnv(Arrays.asList(p1, p3Offline), p1.mac);
        cancelled.cancelAfterSleeps = 1;
        ProjectionSwitch.Result rStop = ProjectionSwitch.follow(cancelled, p3Offline.mac, true);
        eq(rStop.outcome, ProjectionSwitch.Outcome.STOPPED);
        eq(cancelled.connectCalls, 0);

        // Privacy-safe LogRing never overflows
        ProjectionSwitch.LogRing ring = new ProjectionSwitch.LogRing(3);
        ring.add("a"); ring.add("b"); ring.add("c"); ring.add("d");
        eq(ring.snapshot().size(), 3);
        eq(ring.snapshot().get(0), "b");

        if (fails > 0) {
            System.out.println("ProjectionSwitchTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("ProjectionSwitchTest: ok");
    }

    private static final class FakeEnv implements ProjectionSwitch.Env {
        List<ProjectionSwitch.Phone> list;
        String activeMac;
        int letGoCalls, connectCalls, sleeps;
        int bringOnlineAtStep = -1, cancelAfterSleeps = -1;
        String refuseArrivalForMac;
        ProjectionSwitch.Phone onlineTarget;
        long now = 10_000;
        final List<String> logs = new ArrayList<>();

        FakeEnv(List<ProjectionSwitch.Phone> list, String activeMac) {
            this.list = new ArrayList<>(list);
            this.activeMac = activeMac;
        }

        @Override public List<ProjectionSwitch.Phone> phones() { return list; }
        @Override public boolean activeKnown() { return true; }
        @Override public String activeMac() { return activeMac; }
        @Override public boolean letGo(ProjectionSwitch.Phone p) { letGoCalls++; activeMac = null; return true; }
        @Override public boolean connect(ProjectionSwitch.Phone p) {
            connectCalls++;
            if (refuseArrivalForMac == null || !p.is(refuseArrivalForMac)) activeMac = p.mac;
            return true;
        }
        @Override public String failure() { return null; }
        @Override public void log(String line) { logs.add(line); }
        @Override public boolean sleep(long ms) {
            sleeps++;
            now += ms;
            if (bringOnlineAtStep > 0 && sleeps == bringOnlineAtStep && onlineTarget != null) {
                for (int i = 0; i < list.size(); i++) {
                    if (list.get(i).is(onlineTarget.mac)) list.set(i, onlineTarget);
                }
            }
            return cancelAfterSleeps < 0 || sleeps < cancelAfterSleeps;
        }
        @Override public boolean cancelled() { return cancelAfterSleeps >= 0 && sleeps >= cancelAfterSleeps; }
        @Override public long nowMs() { return now; }
    }

    private static void eq(Object got, Object want) {
        if (want == null ? got != null : !want.equals(got)) {
            fails++;
            System.out.println("FAIL want " + want + " got " + got);
        }
    }
}
