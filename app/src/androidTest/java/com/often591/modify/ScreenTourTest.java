package com.often591.modify;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.Locale;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Layout review aid: opens every screen in several languages and font sizes and writes real
 * emulator screenshots to the app's external files directory (collected by CI). It asserts
 * only that each screen opens and renders; looking at the images is the actual review.
 */
public class ScreenTourTest {
    private static final Class<?>[] SCREENS = {MainActivity.class, ModuleActivity.class, AppsActivity.class,
            PermissionsActivity.class, PreinstalledActivity.class, FilesActivity.class, RecycleActivity.class,
            InstallActivity.class, ConvertActivity.class, MonitorActivity.class,
            com.often591.modify.wifi.ui.MainActivity.class, BluetoothAudioActivity.class, AdbHostActivity.class, CapabilityActivity.class,
            PhotoGradeActivity.class, BugReportActivity.class, IntegrityActivity.class, com.often591.modify.wifi.ui.DownloadActivity.class};

    @Test public void tour() throws Exception {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        Context app = inst.getTargetContext();
        File root = app.getExternalFilesDir(null);
        assertNotNull(root);
        File out = new File(root, "tour");
        assertTrue(out.isDirectory() || out.mkdirs());
        Locale originalLocale=Locale.getDefault();
        Configuration original = new Configuration(app.getResources().getConfiguration());
        String[][] variants = {{"en", "1.0"}, {"zh-TW", "1.0"}, {"zh-CN", "1.0"}, {"en", "1.5"}, {"zh-TW", "1.5"}};
        try {
            for (String[] v : variants) {
                Configuration c = new Configuration(original);
                Locale locale = Locale.forLanguageTag(v[0]);
                Locale.setDefault(locale);
                c.setLocale(locale);
                c.fontScale = Float.parseFloat(v[1]);
                app.getResources().updateConfiguration(c, app.getResources().getDisplayMetrics());
                for (Class<?> screen : SCREENS) {
                    String name=screen==com.often591.modify.wifi.ui.MainActivity.class?"WifiMainActivity":screen.getSimpleName();
                    shoot(inst, app, screen, new File(out, name + "-" + v[0] + "-" + v[1] + ".png"));
                }
            }
        } finally {
            Locale.setDefault(originalLocale);
            app.getResources().updateConfiguration(original, app.getResources().getDisplayMetrics());
        }
    }

    private static void shoot(Instrumentation inst, Context app, Class<?> screen, File file) throws Exception {
        Intent intent = new Intent(app, screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try (ActivityScenario<Activity> scenario = ActivityScenario.launch(intent)) {
            inst.waitForIdleSync();
            Thread.sleep(1200);
            if(screen==MainActivity.class)scenario.onActivity(a->{
                android.view.View root=a.getWindow().getDecorView();
                for(String id:new String[]{"INSTALL","CONVERT","DOWNLOAD","INTEGRITY"}){
                    android.view.View tile=root.findViewWithTag("tool."+id);
                    assertNotNull(id,tile);
                    assertTrue("Collapsed tool tile "+id,tile.isShown() && tile.getHeight()>=Ui.dp(a,96)
                            && tile.getWidth()>=Ui.dp(a,110));
                }
            });
            Bitmap image = inst.getUiAutomation().takeScreenshot();
            assertNotNull("No screenshot for " + screen.getSimpleName(), image);
            try (OutputStream o = new FileOutputStream(file)) {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 90, o));
            } finally { image.recycle(); }
        }
    }
}
