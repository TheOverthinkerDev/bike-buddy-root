package ovtk.bikebuddy;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Control-centre tile: the on/off switch for drive mode. */
public class DriveTile extends TileService {
    @Override
    public void onStartListening() {
        update();
    }

    private void update() {
        Tile t = getQsTile();
        if (t == null) return;
        boolean on = Cfg.drive();
        t.setLabel("Chạy xe");
        if (DriveMode.busy) {
            t.setState(Tile.STATE_UNAVAILABLE);
            t.setSubtitle("Đang xử lý…");
        } else {
            t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            t.setSubtitle(on ? "Đang bật" : "Tắt");
        }
        t.updateTile();
    }

    @Override
    public void onClick() {
        // Drive mode changes the ringer and stops apps: not from a locked phone.
        if (isLocked()) unlockAndRun(this::toggle);
        else toggle();
    }

    private void toggle() {
        if (DriveMode.busy) return;
        final boolean on = !Cfg.drive();
        DriveMode.setAsync(on, r -> {
            App.toast(r.msg);
            update();
        });
        update();
    }
}
