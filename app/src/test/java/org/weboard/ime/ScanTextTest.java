package org.weboard.ime;

import android.app.Application;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.text.SpannableString;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ScanTextTest {
    @Test public void lensLaunchHasNoTextOrImagePayload() {
        Application app = RuntimeEnvironment.getApplication();
        String lensPackage = "com.google.ar.lens";
        ResolveInfo resolution = new ResolveInfo();
        resolution.activityInfo = new ActivityInfo();
        resolution.activityInfo.applicationInfo = new ApplicationInfo();
        resolution.activityInfo.packageName = lensPackage;
        resolution.activityInfo.applicationInfo.packageName = lensPackage;
        resolution.activityInfo.name = "ExampleActivity";
        resolution.activityInfo.exported = true;
        Shadows.shadowOf(app.getPackageManager()).addResolveInfoForIntent(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                        .setPackage(lensPackage), resolution);
        ScanText.open(app);
        Intent lens = Shadows.shadowOf(app).getNextStartedActivity();
        assertEquals(Intent.ACTION_MAIN, lens.getAction());
        assertTrue(lens.hasCategory(Intent.CATEGORY_LAUNCHER));
        assertEquals(lensPackage, lens.getComponent().getPackageName());
        assertNull(lens.getData());
        assertNull(lens.getExtras());
        assertNull(lens.getClipData());
    }

    @Test public void signboardRequiresSelectedTextAndShowsOnlyThatText() {
        Application app = RuntimeEnvironment.getApplication();
        ScanText.sign(app, null);
        assertNull(Shadows.shadowOf(app).getNextStartedActivity());
        ScanText.sign(app, new SpannableString("שלום"));
        Intent launch = Shadows.shadowOf(app).getNextStartedActivity();
        assertEquals(SignboardActivity.class.getName(), launch.getComponent().getClassName());
        assertEquals("שלום", launch.getStringExtra(Intent.EXTRA_TEXT));
        try (ActivityController<SignboardActivity> controller =
                     Robolectric.buildActivity(SignboardActivity.class, launch).setup()) {
            SignboardActivity activity = controller.get();
            assertTrue((activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
            ViewGroup content = activity.findViewById(android.R.id.content);
            TextView sign = (TextView) content.getChildAt(0);
            assertEquals("שלום", sign.getText().toString());
            sign.performClick();
            assertTrue(activity.isFinishing());
        }
    }
}
