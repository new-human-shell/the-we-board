package org.weboard.ime;

import android.app.Activity;
import android.inputmethodservice.InputMethodService.Insets;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.weboard.ime.ui.KeyboardPanel;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w384dp-h832dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class FloatingKeyboardTest {
    @Test public void dragMovesTheOnlyTouchableRegionAndDockRestoresHeight() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        KeyboardPanel panel = new KeyboardPanel(activity, new WeboardService());
        AtomicInteger pulses = new AtomicInteger();
        FloatingKeyboard host = new FloatingKeyboard(panel, pulses::incrementAndGet);
        activity.setContentView(host);
        layout(host);
        int docked = host.getMeasuredHeight();
        assertFalse(host.isFloating());
        host.toggle();
        layout(host);
        assertTrue(host.getHeight() > docked);
        assertTrue(panel.getWidth() < host.getWidth());

        Insets insets = new Insets();
        host.applyInsets(insets);
        assertEquals(Insets.TOUCHABLE_INSETS_REGION, insets.touchableInsets);
        assertEquals(host.getRootView().getHeight(), insets.contentTopInsets);
        assertEquals(panel.getWidth(), insets.touchableRegion.getBounds().width());
        int top = insets.touchableRegion.getBounds().top;

        ViewGroup tray = (ViewGroup) panel.getParent();
        View handle = tray.getChildAt(1);
        send(handle, MotionEvent.ACTION_DOWN, 200);
        send(handle, MotionEvent.ACTION_MOVE, 100);
        send(handle, MotionEvent.ACTION_UP, 100);
        layout(host);
        host.applyInsets(insets);
        assertEquals(top - 100, insets.touchableRegion.getBounds().top);
        assertEquals(1, pulses.get());

        assertTrue(handle.performClick());
        assertEquals(2, pulses.get());
        layout(host);
        assertFalse(host.isFloating());
        assertEquals(docked, host.getHeight());
        assertEquals(host.getWidth(), panel.getWidth());
        activity.finish();
    }

    private static void layout(View view) {
        view.measure(View.MeasureSpec.makeMeasureSpec(1152, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2496, View.MeasureSpec.AT_MOST));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
    }

    private static void send(View handle, int action, int y) {
        MotionEvent event = MotionEvent.obtain(0, 20, action, 50, y, 0);
        try { assertTrue(handle.dispatchTouchEvent(event)); }
        finally { event.recycle(); }
    }
}
