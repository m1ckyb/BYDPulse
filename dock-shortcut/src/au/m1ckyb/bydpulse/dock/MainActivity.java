package au.m1ckyb.bydpulse.dock;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Tiny permanent dock shortcut ("Pulse Pin") that stays pinned on BYD's stock bottom dock
 * across BYD Pulse updates. BydCarSystemUI removes any pinned package on ACTION_PACKAGE_REMOVED
 * without checking EXTRA_REPLACING, so keeping this separate stub never updated avoids unpinning.
 */
public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            Intent i = new Intent();
            i.setComponent(new ComponentName("au.m1ckyb.bydpulse", "au.jaso.naglab.LauncherActivity"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(this, "BYD Pulse is not installed or needs update", Toast.LENGTH_SHORT).show();
        }
        finish();
    }
}
