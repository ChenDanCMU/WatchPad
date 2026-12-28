package watch.pad;

import android.app.Instrumentation;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Inject into an isolated pad so no real clicks reach the paired desktop. */
public final class GestureChecks extends Instrumentation {
    private final List<String> events = new ArrayList<>();
    private final List<Integer> scrolls = new ArrayList<>();
    private TouchPad pad;
    private long start;

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    private void touch(int action, int y, int count) {
        touchAt(140, action, y, count);
    }

    private void touchAt(int x, int action, int y, int count) {
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) start = now;
        MotionEvent.PointerProperties[] ids = new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] points = new MotionEvent.PointerCoords[count];
        for (int i=0;i<count;i++) {
            ids[i] = new MotionEvent.PointerProperties();
            ids[i].id = i;
            ids[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            points[i] = new MotionEvent.PointerCoords();
            points[i].x = x+i*120;
            points[i].y = y;
        }
        MotionEvent event = MotionEvent.obtain(start, now, action, count, ids, points,
                0,0,1,1,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0);
        pad.onTouchEvent(event);
        event.recycle();
    }

    private void check(String expected) {
        if (events.isEmpty() || !events.stream().allMatch(expected::equals))
            throw new AssertionError(expected+" got "+events);
        events.clear();
    }

    private int iconX() { return pad.getWidth()/2; }
    private int iconY() { return pad.getHeight()-48; }

    private void iconTap() {
        touchAt(iconX(),MotionEvent.ACTION_DOWN,iconY(),1);
        touchAt(iconX(),MotionEvent.ACTION_UP,iconY(),1);
        check("keyboard");
    }

    private void iconSwipe() {
        touchAt(iconX(),MotionEvent.ACTION_DOWN,iconY(),1);
        touchAt(iconX(),MotionEvent.ACTION_MOVE,iconY()-60,1);
        check("dx");
        touchAt(iconX(),MotionEvent.ACTION_UP,iconY()-60,1);
        if (!events.isEmpty()) throw new AssertionError("icon swipe: "+events);
    }

    private void rightTap() {
        touch(MotionEvent.ACTION_DOWN,200,1);
        touch(MotionEvent.ACTION_POINTER_DOWN | 256,200,2);
        touch(MotionEvent.ACTION_POINTER_UP | 256,200,2);
        touch(MotionEvent.ACTION_UP,200,1);
        check("rightclick");
    }

    private void twoFingerScroll(int from, int to) {
        touch(MotionEvent.ACTION_DOWN,from,1);
        touch(MotionEvent.ACTION_POINTER_DOWN | 256,from,2);
        touch(MotionEvent.ACTION_MOVE,to,2);
        touch(MotionEvent.ACTION_POINTER_UP | 256,to,2);
        int lift = to + (to >= from ? 50 : -50);
        touch(MotionEvent.ACTION_MOVE,lift,1);
        touch(MotionEvent.ACTION_UP,lift,1);
        check("scroll");
        if (scrolls.size() != 1) throw new AssertionError("scroll count: "+scrolls);
        int dy = scrolls.remove(0);
        if (to > from ? dy <= 0 : dy >= 0)
            throw new AssertionError("scroll "+(to > from ? "down" : "up")+" dy: "+dy);
    }

    private static void hostChoice() {
        require(null, HostChoice.choose(null, Collections.emptyList()), "no trusted devices");
        require("a", HostChoice.choose("", Collections.singletonList("a")), "single trusted upgrade");
        require(null, HostChoice.choose("", Arrays.asList("a","b")), "multiple trusted without record");
        require("b", HostChoice.choose("b", Arrays.asList("a","b")), "remembered last host");
        require(null, HostChoice.choose("stale", Arrays.asList("a","b")), "stale record with multiple trusted");
        require("a", HostChoice.choose("stale", Collections.singletonList("a")), "stale record with single trusted");
    }

    private static void require(String expected, String actual, String label) {
        if (expected == null ? actual != null : !expected.equals(actual))
            throw new AssertionError(label+": expected "+expected+" got "+actual);
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        runOnMainSync(() -> {
            try {
                hostChoice();
                pad = new TouchPad(getTargetContext(),1, fields -> {
                    String name = (String) fields[0];
                    events.add(name);
                    if ("scroll".equals(name)) scrolls.add((Integer) fields[3]);
                }, () -> events.add("keyboard"), () -> events.add("leave"));
                pad.layout(0,0,408,502);
                twoFingerScroll(200,290);
                twoFingerScroll(290,200);
                rightTap();
                touch(MotionEvent.ACTION_DOWN,200,1);
                touch(MotionEvent.ACTION_CANCEL,200,1);
                if (!events.isEmpty()) throw new AssertionError("cancel: "+events);
                touch(MotionEvent.ACTION_DOWN,200,1);
                touch(MotionEvent.ACTION_UP,200,1);
                check("singleclick");
                iconTap();
                iconSwipe();
                touchAt(iconX(),MotionEvent.ACTION_DOWN,iconY(),1);
                if (!events.isEmpty()) throw new AssertionError("icon hold early: "+events);
            } catch (Throwable t) { result.putString("error",t.toString()); }
        });
        if (!result.containsKey("error")) {
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout()+100);
            runOnMainSync(() -> {
                try {
                    check("leave");
                    touchAt(iconX(),MotionEvent.ACTION_UP,iconY(),1);
                    if (!events.isEmpty()) throw new AssertionError("icon hold: "+events);
                    result.putString("checks","PASS: scroll both directions with staggered lift, right tap, cancel, left tap, icon tap, icon swipe, icon hold, host choice");
                } catch (Throwable t) { result.putString("error",t.toString()); }
            });
        }
        finish(result.containsKey("error") ? 0 : -1,result);
    }
}
