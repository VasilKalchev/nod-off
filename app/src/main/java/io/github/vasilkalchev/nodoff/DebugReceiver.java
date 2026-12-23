package io.github.vasilkalchev.nodoff;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Sets the turn-off time to any length, below what the settings offer, to watch a real
 * turn-off without waiting. Only adb can send it (the manifest requires the DUMP permission):
 *   adb shell am broadcast -n io.github.vasilkalchev.nodoff/.DebugReceiver --el off_after_ms 10000
 * Without the extra it only logs the current values (tag NodOff).
 */
public class DebugReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        Log.i("NodOff", "off_after_ms=" + Config.offAfter(c) + " warning_ms=" + Config.warning(c));
        if (!i.hasExtra("off_after_ms")) return;
        long ms = i.getLongExtra("off_after_ms", -1);
        Config.setOffAfter(c, ms);
        Log.i("NodOff", "set off_after_ms=" + Config.offAfter(c) + " warning_ms=" + Config.warning(c));
    }
}
