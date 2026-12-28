package watch.pad;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

final class TouchPad extends View {
    interface Sender { void send(Object... fields); }
    private enum Mode { IDLE, TAP, ICON_HOLD, MOVE, DRAG, TWO, SCROLL, RIGHT_PENDING }
    private Mode mode = Mode.IDLE;
    private final Sender sender;
    private final Runnable keyboard;
    private final Runnable leave;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float scale;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hold = this::startHold;
    private float x,y,x2,y2,wheel;
    private int first;

    TouchPad(Context context,float scale,Sender sender,Runnable keyboard,Runnable leave) {
        super(context);
        this.sender = sender;
        this.scale = scale;
        this.keyboard = keyboard;
        this.leave = leave;
    }

    private void startHold() {
        if (mode!=Mode.TAP) return;
        if (onKeyboard(x,y)) {
            mode = Mode.ICON_HOLD;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            leave.run();
            return;
        }
        mode = Mode.DRAG;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        sender.send("singlehold",true);
    }

    void release() {
        handler.removeCallbacks(hold);
        boolean held = mode==Mode.DRAG;
        mode = Mode.IDLE;
        if (held) sender.send("singlerelease",true);
    }

    private boolean outsideSlop(float dx,float dy) {
        return dx*dx+dy*dy > 36*scale*scale;
    }

    private void single(MotionEvent e) {
        float dx = e.getX()-x, dy = e.getY()-y;
        if (mode==Mode.RIGHT_PENDING) {
            if (outsideSlop(dx,dy)) release();
            return;
        }
        if (mode==Mode.TAP) {
            if (!outsideSlop(dx,dy)) return;
            handler.removeCallbacks(hold);
            mode = Mode.MOVE;
        }
        if (mode!=Mode.MOVE && mode!=Mode.DRAG) return;
        x = e.getX(); y = e.getY();
        dx /= scale; dy /= scale;
        if (dx!=0 || dy!=0) {
            float gain = 1.5f + Math.min(3f,(float)Math.hypot(dx,dy)/7);
            sender.send("dx",Math.round(dx*gain),"dy",Math.round(dy*gain));
        }
    }

    private void pair(MotionEvent e) {
        if (mode!=Mode.TWO && mode!=Mode.SCROLL) return;
        int a = e.findPointerIndex(first), b = 1-a;
        if (a<0) { release(); return; }
        float ay = e.getY(a), by = e.getY(b);
        if (mode==Mode.TWO) {
            if (!outsideSlop(e.getX(a)-x,ay-y) && !outsideSlop(e.getX(b)-x2,by-y2)) return;
            mode = Mode.SCROLL;
        }
        // Reversed direction: two fingers moving down send a positive wheel delta.
        wheel += ((ay-y)+(by-y2))/(2*scale);
        y = ay; y2 = by;
        int steps = (int)(wheel/32);
        wheel -= steps*32;
        if (steps!=0) sender.send("scroll",true,"dy",steps*120);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                release();
                mode = Mode.TAP;
                x = e.getX(); y = e.getY();
                handler.postDelayed(hold,ViewConfiguration.getLongPressTimeout());
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                handler.removeCallbacks(hold);
                if (e.getPointerCount()!=2 || (mode!=Mode.TAP && mode!=Mode.MOVE)) {
                    release();
                    break;
                }
                int b = e.getActionIndex(), a = 1-b;
                first = e.getPointerId(a);
                boolean tap = mode==Mode.TAP && !outsideSlop(e.getX(a)-x,e.getY(a)-y);
                mode = tap ? Mode.TWO : Mode.SCROLL;
                x = e.getX(a); y = e.getY(a);
                x2 = e.getX(b); y2 = e.getY(b);
                wheel = 0;
                break;
            case MotionEvent.ACTION_MOVE:
                if (e.getPointerCount()==1) single(e);
                else if (e.getPointerCount()==2) pair(e);
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getPointerCount()!=2) { release(); break; }
                pair(e);
                // Never turn the remaining contact into a new mouse gesture.
                if (mode==Mode.TWO) {
                    int remaining = 1-e.getActionIndex();
                    x = e.getX(remaining); y = e.getY(remaining);
                    mode = Mode.RIGHT_PENDING;
                } else release();
                break;
            case MotionEvent.ACTION_UP:
                single(e);
                Mode end = mode;
                release();
                if (end==Mode.ICON_HOLD
                        || e.getEventTime()-e.getDownTime() >= ViewConfiguration.getLongPressTimeout()) break;
                if (end==Mode.RIGHT_PENDING) sender.send("rightclick",true);
                else if (end==Mode.TAP) {
                    if (onKeyboard(x,y) && onKeyboard(e.getX(),e.getY())) keyboard.run();
                    // Two immediate clicks let the desktop apply its own double-click interval.
                    else sender.send("singleclick",true);
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                release();
                break;
        }
        return true;
    }

    // Bottom center avoids both rounded corners and the system back edges.
    private float iconY() { return getHeight()-48*scale; }
    private boolean onKeyboard(float x,float y) {
        return Math.abs(x-getWidth()/2f)<=40*scale && Math.abs(y-iconY())<=34*scale;
    }

    @Override protected void onDraw(Canvas c) {
        c.translate(getWidth()/2f,iconY());
        c.scale(scale,scale);
        paint.setColor(0xff65efcb);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3);
        c.drawRoundRect(-24,-15,24,15,5,5,paint);
        paint.setStyle(Paint.Style.FILL);
        for (int i=-16;i<=16;i+=8) {
            c.drawCircle(i,-7,2,paint);
            c.drawCircle(i,0,2,paint);
        }
        c.drawRoundRect(-11,5,11,9,2,2,paint);
    }
}
