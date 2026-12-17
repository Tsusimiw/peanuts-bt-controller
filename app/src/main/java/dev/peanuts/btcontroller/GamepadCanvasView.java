package dev.peanuts.btcontroller;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.DashPathEffect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Fullscreen multi-touch Nintendo Switch layout gamepad surface.
 *
 * <p>Left side: ZL, L, Left Stick (+ LS), 8-way D-Pad.
 * Center: Minus, Home, Plus, and an L+R quick-join button.
 * Right side: ZR, R, Face buttons (X top, A right, B bottom, Y left), Right Stick (+ RS).
 */
public final class GamepadCanvasView extends View {

    public interface OnReportListener {
        void onReport(byte[] reportBytes);
    }

    private enum Kind {
        BUTTON,
        COMBO_LR,
        STICK,
        DPAD
    }

    private static final class Control {
        final Kind kind;
        final String label;
        final int bitMask;
        final boolean isLeftStick;
        final boolean round;
        final int accentColor;
        final RectF bounds = new RectF();
        float cx, cy, radius;

        // Live state
        boolean pressed;
        float stickX, stickY; // -1..1
        int hat = GamepadReport.HAT_CENTER;
        float offsetX, offsetY;
        float scale = 1f;

        Control(Kind kind, String label, int bitMask, boolean isLeftStick, boolean round, int accentColor) {
            this.kind = kind;
            this.label = label;
            this.bitMask = bitMask;
            this.isLeftStick = isLeftStick;
            this.round = round;
            this.accentColor = accentColor;
        }
    }

    private final List<Control> controls = new ArrayList<>();
    private final Map<Integer, Control> pointerOwners = new HashMap<>();
    private final GamepadReport report = new GamepadReport();
    private final byte[] reportBytes = new byte[GamepadReport.REPORT_BYTES];

    private OnReportListener listener;
    private boolean hapticsEnabled = true;
    private int lastButtonMask;
    private int lastHat;

    private boolean editMode;
    private Control selectedControl;
    private float dragStartX, dragStartY;
    private float dragStartOffsetX, dragStartOffsetY;
    private ScaleGestureDetector scaleDetector;
    private final Paint editPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final DashPathEffect editDash = new DashPathEffect(new float[]{12f, 8f}, 0f);

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private Control zlBtn, lBtn, zrBtn, rBtn;
    private Control minusBtn, homeBtn, plusBtn, lrJoinBtn;
    private Control btnX, btnA, btnB, btnY;
    private Control lsBtn, rsBtn;
    private Control leftStick, rightStick, dpad;

    public GamepadCanvasView(Context context) {
        super(context);
        init();
    }

    public GamepadCanvasView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setHapticFeedbackEnabled(true);

        zlBtn = add(new Control(Kind.BUTTON, "ZL", GamepadReport.BIT_ZL, false, false, 0xFF3E4656));
        lBtn = add(new Control(Kind.BUTTON, "L", GamepadReport.BIT_L, false, false, 0xFF3E4656));
        zrBtn = add(new Control(Kind.BUTTON, "ZR", GamepadReport.BIT_ZR, false, false, 0xFF3E4656));
        rBtn = add(new Control(Kind.BUTTON, "R", GamepadReport.BIT_R, false, false, 0xFF3E4656));

        minusBtn = add(new Control(Kind.BUTTON, "-", GamepadReport.BIT_MINUS, false, true, 0xFF3A4150));
        homeBtn = add(new Control(Kind.BUTTON, "HOME", GamepadReport.BIT_HOME, false, true, 0xFF3A4150));
        plusBtn = add(new Control(Kind.BUTTON, "+", GamepadReport.BIT_PLUS, false, true, 0xFF3A4150));
        lrJoinBtn = add(new Control(Kind.COMBO_LR, "L+R", GamepadReport.BIT_L | GamepadReport.BIT_R, false, false, 0xFF2D5B88));

        btnX = add(new Control(Kind.BUTTON, "X", GamepadReport.BIT_X_TOP, false, true, 0xFF3B82F6));
        btnA = add(new Control(Kind.BUTTON, "A", GamepadReport.BIT_A_RIGHT, false, true, 0xFFEF4444));
        btnB = add(new Control(Kind.BUTTON, "B", GamepadReport.BIT_B_BOTTOM, false, true, 0xFFF59E0B));
        btnY = add(new Control(Kind.BUTTON, "Y", GamepadReport.BIT_Y_LEFT, false, true, 0xFF10B981));

        lsBtn = add(new Control(Kind.BUTTON, "LS", GamepadReport.BIT_LS, false, true, 0xFF3A4150));
        rsBtn = add(new Control(Kind.BUTTON, "RS", GamepadReport.BIT_RS, false, true, 0xFF3A4150));

        leftStick = add(new Control(Kind.STICK, "L-STICK", 0, true, true, 0xFF4F8EF7));
        rightStick = add(new Control(Kind.STICK, "R-STICK", 0, false, true, 0xFFE05353));
        dpad = add(new Control(Kind.DPAD, "DPAD", 0, false, true, 0xFF475569));

        strokePaint.setStyle(Paint.Style.STROKE);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setFakeBoldText(true);

        subTextPaint.setColor(0xFFB8C1D1);
        subTextPaint.setTextAlign(Paint.Align.CENTER);

        editPaint.setStyle(Paint.Style.STROKE);
        scaleDetector = new ScaleGestureDetector(getContext(),
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScaleBegin(ScaleGestureDetector d) {
                        return editMode && selectedControl != null;
                    }
                    @Override
                    public boolean onScale(ScaleGestureDetector d) {
                        if (selectedControl == null) return false;
                        selectedControl.scale = Math.max(0.3f, Math.min(3f,
                                selectedControl.scale * d.getScaleFactor()));
                        layoutControls(getWidth(), getHeight());
                        invalidate();
                        return true;
                    }
                });
        loadLayout();
    }

    private Control add(Control c) {
        controls.add(c);
        return c;
    }

    public void setOnReportListener(OnReportListener listener) {
        this.listener = listener;
    }

    public void setHapticsEnabled(boolean enabled) {
        this.hapticsEnabled = enabled;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        layoutControls(w, h);
    }

    private void layoutControls(int w, int h) {
        if (w <= 0 || h <= 0) return;
        float padX = Math.max(w * 0.03f, h * 0.04f);
        float topY = h * 0.06f;
        float shoulderW = Math.min(w * 0.14f, h * 0.30f);
        float shoulderH = h * 0.125f;
        float gap = h * 0.025f;

        // Top-left shoulders: ZL, L
        setRect(zlBtn, padX, topY, padX + shoulderW, topY + shoulderH);
        setRect(lBtn, padX + shoulderW + gap, topY, padX + shoulderW * 2f + gap, topY + shoulderH);

        // Top-right shoulders: R, ZR
        setRect(zrBtn, w - padX - shoulderW, topY, w - padX, topY + shoulderH);
        setRect(rBtn, w - padX - shoulderW * 2f - gap, topY, w - padX - shoulderW - gap, topY + shoulderH);

        // Left side: Left Stick (upper) + D-Pad (lower)
        float stickR = Math.min(w * 0.11f, h * 0.21f);
        float leftCenterX = w * 0.165f;
        setCircle(leftStick, leftCenterX, h * 0.41f, stickR);

        float dpadR = Math.min(w * 0.105f, h * 0.20f);
        setCircle(dpad, w * 0.275f, h * 0.74f, dpadR);

        // Right side: Face Buttons (upper) + Right Stick (lower)
        float faceRadius = Math.min(w * 0.046f, h * 0.095f);
        float diamondSpread = faceRadius * 2.05f;
        float faceCx = w * 0.835f;
        float faceCy = h * 0.42f;
        setCircle(btnX, faceCx, faceCy - diamondSpread, faceRadius);
        setCircle(btnA, faceCx + diamondSpread, faceCy, faceRadius);
        setCircle(btnB, faceCx, faceCy + diamondSpread, faceRadius);
        setCircle(btnY, faceCx - diamondSpread, faceCy, faceRadius);

        setCircle(rightStick, w * 0.725f, h * 0.74f, stickR);

        // L3 / R3 click buttons tucked neatly inside
        float thumbBtnR = Math.min(w * 0.032f, h * 0.068f);
        setCircle(lsBtn, leftCenterX - stickR * 0.95f, h * 0.73f, thumbBtnR);
        setCircle(rsBtn, w * 0.835f + stickR * 0.95f - thumbBtnR * 0.3f, h * 0.73f, thumbBtnR);

        // Center row: -, HOME, +, and L+R below
        float sysR = Math.min(w * 0.032f, h * 0.065f);
        float centerY = h * 0.24f;
        setCircle(minusBtn, w * 0.42f, centerY, sysR);
        setCircle(homeBtn, w * 0.50f, centerY, sysR * 1.15f);
        setCircle(plusBtn, w * 0.58f, centerY, sysR);

        float joinW = Math.min(w * 0.12f, h * 0.26f);
        float joinH = h * 0.095f;
        setRect(lrJoinBtn, w * 0.50f - joinW * 0.5f, h * 0.82f, w * 0.50f + joinW * 0.5f, h * 0.82f + joinH);

        for (Control c : controls) {
            if (c.offsetX == 0f && c.offsetY == 0f && c.scale == 1f) continue;
            float dx = c.offsetX * w;
            float dy = c.offsetY * h;
            if (c.round) {
                c.cx += dx;
                c.cy += dy;
                c.radius *= c.scale;
                c.bounds.set(c.cx - c.radius, c.cy - c.radius, c.cx + c.radius, c.cy + c.radius);
            } else {
                float sw = c.bounds.width() * c.scale;
                float sh = c.bounds.height() * c.scale;
                c.cx += dx;
                c.cy += dy;
                c.bounds.set(c.cx - sw / 2f, c.cy - sh / 2f, c.cx + sw / 2f, c.cy + sh / 2f);
                c.radius = Math.min(sw, sh) * 0.5f;
            }
        }
    }

    private static void setRect(Control c, float l, float t, float r, float b) {
        c.bounds.set(l, t, r, b);
        c.cx = c.bounds.centerX();
        c.cy = c.bounds.centerY();
        c.radius = Math.min(c.bounds.width(), c.bounds.height()) * 0.5f;
    }

    private static void setCircle(Control c, float cx, float cy, float r) {
        c.cx = cx;
        c.cy = cy;
        c.radius = r;
        c.bounds.set(cx - r, cy - r, cx + r, cy + r);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(0xFF111318);

        for (Control c : controls) {
            if (c.kind == Kind.STICK) {
                drawStick(canvas, c);
            } else if (c.kind == Kind.DPAD) {
                drawDpad(canvas, c);
            } else {
                drawButton(canvas, c);
            }
        }

        if (editMode) {
            for (Control c : controls) {
                boolean sel = c == selectedControl;
                editPaint.setColor(sel ? 0xFFFFFFFF : 0x80FFFFFF);
                editPaint.setPathEffect(sel ? null : editDash);
                editPaint.setStrokeWidth(sel ? 4f : 2f);
                float pad = 4f;
                if (c.round) {
                    canvas.drawCircle(c.cx, c.cy, c.radius + pad, editPaint);
                } else {
                    float cr = c.bounds.height() * 0.35f;
                    canvas.drawRoundRect(c.bounds.left - pad, c.bounds.top - pad,
                            c.bounds.right + pad, c.bounds.bottom + pad, cr, cr, editPaint);
                }
            }
            textPaint.setTextSize(getHeight() * 0.028f);
            textPaint.setColor(0x80FFFFFF);
            canvas.drawText("EDIT MODE — drag to move, pinch to resize",
                    getWidth() / 2f, getHeight() * 0.97f, textPaint);
        }
    }

    private void drawButton(Canvas canvas, Control c) {
        fillPaint.setColor(c.pressed ? c.accentColor : 0xFF202531);
        strokePaint.setColor(c.pressed ? 0xFFFFFFFF : 0xFF3E475B);
        strokePaint.setStrokeWidth(Math.max(2f, c.radius * 0.06f));

        if (c.round) {
            canvas.drawCircle(c.cx, c.cy, c.radius, fillPaint);
            canvas.drawCircle(c.cx, c.cy, c.radius, strokePaint);
        } else {
            float corner = c.bounds.height() * 0.35f;
            canvas.drawRoundRect(c.bounds, corner, corner, fillPaint);
            canvas.drawRoundRect(c.bounds, corner, corner, strokePaint);
        }

        textPaint.setTextSize(Math.min(c.radius * 0.72f, c.bounds.height() * 0.44f));
        textPaint.setColor(c.pressed ? Color.WHITE : 0xFFE5EAF3);
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float textY = c.cy - (fm.ascent + fm.descent) * 0.5f;
        canvas.drawText(c.label, c.cx, textY, textPaint);
    }

    private void drawStick(Canvas canvas, Control c) {
        // Outer base ring
        fillPaint.setColor(0xFF1B202B);
        canvas.drawCircle(c.cx, c.cy, c.radius, fillPaint);
        strokePaint.setColor(c.pressed ? c.accentColor : 0xFF384154);
        strokePaint.setStrokeWidth(Math.max(2.5f, c.radius * 0.04f));
        canvas.drawCircle(c.cx, c.cy, c.radius, strokePaint);

        // Inner thumb cap
        float maxTravel = c.radius * 0.58f;
        float knobX = c.cx + c.stickX * maxTravel;
        float knobY = c.cy + c.stickY * maxTravel;
        float knobR = c.radius * 0.46f;

        fillPaint.setColor(c.pressed ? c.accentColor : 0xFF31394A);
        canvas.drawCircle(knobX, knobY, knobR, fillPaint);
        strokePaint.setColor(c.pressed ? Color.WHITE : 0xFF5D6B85);
        strokePaint.setStrokeWidth(Math.max(2f, knobR * 0.06f));
        canvas.drawCircle(knobX, knobY, knobR, strokePaint);

        subTextPaint.setTextSize(knobR * 0.42f);
        Paint.FontMetrics fm = subTextPaint.getFontMetrics();
        canvas.drawText(c.isLeftStick ? "L" : "R", knobX, knobY - (fm.ascent + fm.descent) * 0.5f, subTextPaint);
    }

    private void drawDpad(Canvas canvas, Control c) {
        fillPaint.setColor(0xFF1B202B);
        canvas.drawCircle(c.cx, c.cy, c.radius, fillPaint);
        strokePaint.setColor(0xFF384154);
        strokePaint.setStrokeWidth(Math.max(2f, c.radius * 0.035f));
        canvas.drawCircle(c.cx, c.cy, c.radius, strokePaint);

        float arm = c.radius * 0.84f;
        float halfThick = c.radius * 0.27f;

        // Draw cross arms and highlight active directions
        drawDpadArm(canvas, c.cx - halfThick, c.cy - arm, c.cx + halfThick, c.cy - halfThick * 0.6f,
                c.hat == GamepadReport.HAT_N || c.hat == GamepadReport.HAT_NE || c.hat == GamepadReport.HAT_NW);
        drawDpadArm(canvas, c.cx - halfThick, c.cy + halfThick * 0.6f, c.cx + halfThick, c.cy + arm,
                c.hat == GamepadReport.HAT_S || c.hat == GamepadReport.HAT_SE || c.hat == GamepadReport.HAT_SW);
        drawDpadArm(canvas, c.cx - arm, c.cy - halfThick, c.cx - halfThick * 0.6f, c.cy + halfThick,
                c.hat == GamepadReport.HAT_W || c.hat == GamepadReport.HAT_NW || c.hat == GamepadReport.HAT_SW);
        drawDpadArm(canvas, c.cx + halfThick * 0.6f, c.cy - halfThick, c.cx + arm, c.cy + halfThick,
                c.hat == GamepadReport.HAT_E || c.hat == GamepadReport.HAT_NE || c.hat == GamepadReport.HAT_SE);

        fillPaint.setColor(0xFF283040);
        canvas.drawCircle(c.cx, c.cy, halfThick * 0.9f, fillPaint);
    }

    private void drawDpadArm(Canvas canvas, float l, float t, float r, float b, boolean active) {
        fillPaint.setColor(active ? 0xFF4F8EF7 : 0xFF2A3140);
        canvas.drawRoundRect(l, t, r, b, 10f, 10f, fillPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (editMode) return handleEditTouch(event);
        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int idx = event.getActionIndex();
                int pid = event.getPointerId(idx);
                float x = event.getX(idx);
                float y = event.getY(idx);
                Control hit = findControl(x, y);
                if (hit != null) {
                    pointerOwners.put(pid, hit);
                    updateControlForPointer(hit, x, y, true);
                    syncAndNotify();
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                boolean changed = false;
                for (int i = 0; i < event.getPointerCount(); i++) {
                    int pid = event.getPointerId(i);
                    Control owner = pointerOwners.get(pid);
                    if (owner != null && (owner.kind == Kind.STICK || owner.kind == Kind.DPAD)) {
                        updateControlForPointer(owner, event.getX(i), event.getY(i), true);
                        changed = true;
                    }
                }
                if (changed) {
                    syncAndNotify();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int idx = event.getActionIndex();
                int pid = event.getPointerId(idx);
                Control owner = pointerOwners.remove(pid);
                if (owner != null && !pointerOwners.containsValue(owner)) {
                    releaseControl(owner);
                    syncAndNotify();
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                pointerOwners.clear();
                for (Control c : controls) {
                    releaseControl(c);
                }
                syncAndNotify();
                return true;
            }
            default:
                return super.onTouchEvent(event);
        }
    }

    private Control findControl(float x, float y) {
        // Check smaller buttons first so L3/R3 or face buttons win over nearby large rings
        for (Control c : controls) {
            if (c.kind != Kind.STICK && c.kind != Kind.DPAD && hitTest(c, x, y)) {
                return c;
            }
        }
        for (Control c : controls) {
            if ((c.kind == Kind.STICK || c.kind == Kind.DPAD) && hitTest(c, x, y)) {
                return c;
            }
        }
        return null;
    }

    private static boolean hitTest(Control c, float x, float y) {
        if (c.round) {
            float dx = x - c.cx;
            float dy = y - c.cy;
            float hitR = c.radius * 1.18f;
            return dx * dx + dy * dy <= hitR * hitR;
        }
        float pad = Math.min(c.bounds.width(), c.bounds.height()) * 0.12f;
        return x >= c.bounds.left - pad && x <= c.bounds.right + pad
                && y >= c.bounds.top - pad && y <= c.bounds.bottom + pad;
    }

    private static void updateControlForPointer(Control c, float x, float y, boolean down) {
        c.pressed = down;
        if (c.kind == Kind.STICK) {
            float maxTravel = c.radius * 0.58f;
            float dx = x - c.cx;
            float dy = y - c.cy;
            float dist = (float) Math.hypot(dx, dy);
            if (dist > maxTravel && dist > 0f) {
                dx = dx * maxTravel / dist;
                dy = dy * maxTravel / dist;
            }
            c.stickX = Math.max(-1f, Math.min(1f, dx / maxTravel));
            c.stickY = Math.max(-1f, Math.min(1f, dy / maxTravel));
        } else if (c.kind == Kind.DPAD) {
            float dx = x - c.cx;
            float dy = y - c.cy;
            float dist = (float) Math.hypot(dx, dy);
            if (dist < c.radius * 0.18f) {
                c.hat = GamepadReport.HAT_CENTER;
            } else {
                // atan2(dy, dx): 0 is East, -90 is North, +90 is South
                double deg = Math.toDegrees(Math.atan2(dy, dx));
                // Convert to clockwise from North (0 = N, 90 = E, 180 = S, 270 = W)
                double cw = (deg + 90.0 + 360.0) % 360.0;
                int sector = (int) Math.floor((cw + 22.5) / 45.0) % 8;
                c.hat = GamepadReport.HAT_N + sector;
            }
        }
    }

    private static void releaseControl(Control c) {
        c.pressed = false;
        c.stickX = 0f;
        c.stickY = 0f;
        c.hat = GamepadReport.HAT_CENTER;
    }

    private void syncAndNotify() {
        int mask = 0;
        for (Control c : controls) {
            if ((c.kind == Kind.BUTTON || c.kind == Kind.COMBO_LR) && c.pressed) {
                mask |= c.bitMask;
            }
        }

        if (hapticsEnabled) {
            boolean newBtn = (mask & ~lastButtonMask) != 0;
            boolean newHat = dpad.hat != GamepadReport.HAT_CENTER && dpad.hat != lastHat;
            if (newBtn || newHat) {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
        }
        lastButtonMask = mask;
        lastHat = dpad.hat;

        report.buttons = mask;
        report.hat = dpad.hat;
        report.lx = GamepadReport.floatToAxis(leftStick.stickX);
        report.ly = GamepadReport.floatToAxis(leftStick.stickY);
        report.rx = GamepadReport.floatToAxis(rightStick.stickX);
        report.ry = GamepadReport.floatToAxis(rightStick.stickY);
        report.encode(reportBytes);

        invalidate();
        if (listener != null) {
            listener.onReport(reportBytes);
        }
    }

    // --- Edit mode: drag to move, pinch to resize ---

    private boolean handleEditTouch(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        if (scaleDetector.isInProgress()) return true;

        float x = event.getX();
        float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                Control hit = findControl(x, y);
                selectedControl = hit;
                if (hit != null) {
                    dragStartX = x;
                    dragStartY = y;
                    dragStartOffsetX = hit.offsetX;
                    dragStartOffsetY = hit.offsetY;
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (selectedControl != null && event.getPointerCount() == 1) {
                    selectedControl.offsetX = dragStartOffsetX + (x - dragStartX) / getWidth();
                    selectedControl.offsetY = dragStartOffsetY + (y - dragStartY) / getHeight();
                    layoutControls(getWidth(), getHeight());
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                saveLayout();
                return true;
        }
        return true;
    }

    public void setEditMode(boolean editing) {
        this.editMode = editing;
        if (!editing) {
            selectedControl = null;
            saveLayout();
        }
        for (Control c : controls) releaseControl(c);
        pointerOwners.clear();
        syncAndNotify();
    }

    public boolean isEditMode() {
        return editMode;
    }

    public void resetLayout() {
        for (Control c : controls) {
            c.offsetX = 0f;
            c.offsetY = 0f;
            c.scale = 1f;
        }
        getContext().getSharedPreferences("gamepad_layout", Context.MODE_PRIVATE)
                .edit().clear().apply();
        layoutControls(getWidth(), getHeight());
        invalidate();
    }

    private void saveLayout() {
        SharedPreferences.Editor ed = getContext()
                .getSharedPreferences("gamepad_layout", Context.MODE_PRIVATE).edit();
        for (Control c : controls) {
            ed.putFloat(c.label + "_ox", c.offsetX);
            ed.putFloat(c.label + "_oy", c.offsetY);
            ed.putFloat(c.label + "_sc", c.scale);
        }
        ed.apply();
    }

    private void loadLayout() {
        SharedPreferences prefs = getContext()
                .getSharedPreferences("gamepad_layout", Context.MODE_PRIVATE);
        for (Control c : controls) {
            c.offsetX = prefs.getFloat(c.label + "_ox", 0f);
            c.offsetY = prefs.getFloat(c.label + "_oy", 0f);
            c.scale = prefs.getFloat(c.label + "_sc", 1f);
        }
    }
}
