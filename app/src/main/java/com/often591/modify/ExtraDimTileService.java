package com.often591.modify;

import android.app.PendingIntent;
import android.content.Intent;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile that turns extra dim on or off. */
public final class ExtraDimTileService extends TileService {
    @Override public void onStartListening() { refresh(); }

    @Override public void onClick() {
        if (!ExtraDim.supported() || !ExtraDim.permitted(this)) { openScreen(); return; }
        if (!ExtraDim.setActive(this, !ExtraDim.active(this))) openScreen();
        refresh();
    }

    private void refresh() {
        Tile t = getQsTile();
        if (t == null) return;
        boolean ok = ExtraDim.supported() && ExtraDim.permitted(this);
        t.setLabel(getString(R.string.dim_tile));
        t.setState(!ok ? Tile.STATE_INACTIVE : ExtraDim.active(this) ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.updateTile();
    }

    @SuppressWarnings("deprecation")
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    private void openScreen() {
        Intent i = new Intent(this, ExtraDimActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (android.os.Build.VERSION.SDK_INT >= 34)
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE));
        else startActivityAndCollapse(i);
    }
}
