package au.jaso.naglab;

/** Pure-Java unit tests for SemiAutoBeam (Stalk-Aware Semi-Auto High Beam). */
public class SemiAutoBeamTest {
    private static void eq(Object a, Object b, String msg) {
        if (a == null ? b != null : !a.equals(b)) {
            throw new AssertionError(msg + ": expected=" + a + " actual=" + b);
        }
    }

    public static void main(String[] args) {
        SemiAutoBeam s = new SemiAutoBeam();

        // Disabled -> no-op
        eq(SemiAutoBeam.CMD_NONE, s.eval(1000, false, 1, 1, true), "disabled");
        eq(false, s.isPaused(), "not paused");

        // First reading seeds lastHighBeam = 1
        eq(SemiAutoBeam.CMD_NONE, s.eval(2000, true, 1, 1, true), "seed HB=1");
        eq(false, s.isPaused(), "still armed");

        // High beam drops 1 -> 0 while Auto High Beam is ON -> CMD_PAUSE
        eq(SemiAutoBeam.CMD_PAUSE, s.eval(3000, true, 1, 0, true), "HB 1->0 pauses auto beam");
        eq(true, s.isPaused(), "now paused");

        // Guard window blocks immediate re-trigger within 1.5s
        eq(SemiAutoBeam.CMD_NONE, s.eval(3500, true, 0, 1, true), "guard blocks immediate rearm");
        eq(true, s.isPaused(), "still paused in guard");

        // Back to 0, then manual HB ON (0 -> 1) after guard -> CMD_REARM
        eq(SemiAutoBeam.CMD_NONE, s.eval(5000, true, 0, 0, true), "HB 0 steady");
        eq(SemiAutoBeam.CMD_REARM, s.eval(6000, true, 0, 1, true), "manual HB 0->1 re-arms");
        eq(false, s.isPaused(), "re-armed");

        // If Auto High Beam was OFF when HB dropped 1 -> 0, do NOT pause
        eq(SemiAutoBeam.CMD_NONE, s.eval(9000, true, 0, 0, true), "autoBeam=0 does not pause");
        eq(false, s.isPaused(), "not paused when autoBeam=0");

        // Headlights turned off clears pause cleanly
        eq(SemiAutoBeam.CMD_NONE, s.eval(11000, true, 1, 1, true), "HB=1");
        eq(SemiAutoBeam.CMD_PAUSE, s.eval(13000, true, 1, 0, true), "paused again");
        eq(true, s.isPaused(), "paused");
        eq(SemiAutoBeam.CMD_NONE, s.eval(15000, true, 0, 0, false), "lamps off clears pause");
        eq(false, s.isPaused(), "pause cleared on lamps off");

        System.out.println("SemiAutoBeamTest: ok");
    }
}
