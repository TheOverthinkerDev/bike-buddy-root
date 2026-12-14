package ovtk.bikebuddy;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * After a reboot, bring the service back if drive mode was left on, and set the kernel switches
 * again: the kernel starts with its own defaults. After an update of the app, only the service:
 * installing stopped it, but the kernel kept its values.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(i.getAction());
        if (!boot && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) return;
        CoreService.sync(c);
        if (boot && Cfg.drive()) App.io.execute(Ki::applyWanted);
    }
}
