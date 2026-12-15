package com.often591.modify;

import android.app.PendingIntent;
import android.content.Intent;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile that turns the dimming layer on or off. */
public final class ExtraDimTileService extends TileService {
    @Override public void onStartListening() { refresh(); }

    @Override public void onClick() {
        if (DimService.running) DimService.stop(this);
        else if (!DimService.start(this)) { openScreen(); return; }
        refresh();
    }

    private void refresh() {
        Tile t = getQsTile();
        if (t == null) return;
        t.setLabel(getString(R.string.dim_tile));
        t.setState(DimService.running ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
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
