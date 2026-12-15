package com.jueves.asistente;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Los avisos y preguntas de Jueves ("¿Borro esta conversación?", elegir un temporizador…)
 * con el mismo estilo del resto de la app: tarjeta oscura con bordes redondeados, la letra de
 * Jueves, botones grandes en minúscula (el de borrar en rojo) y una entrada suave.
 * Se usa igual que el AlertDialog.Builder de Android, para cambiarlo sin tocar nada más.
 */
final class JDialog {

    private JDialog() {
    }

    static final class Builder {
        private final Context c;
        private CharSequence title, message;
        private CharSequence[] items;
        private DialogInterface.OnClickListener itemsListener;
        private View view;
        private CharSequence posText, negText, neuText;
        private DialogInterface.OnClickListener pos, neg, neu;
        private boolean cancelable = true;
        private DialogInterface.OnDismissListener onDismiss;
        private int icon;
        private int selected = -1;

        Builder(Context c) {
            this.c = c;
        }

        Builder setTitle(CharSequence t) {
            title = t;
            return this;
        }

        Builder setMessage(CharSequence m) {
            message = m;
            return this;
        }

        Builder setItems(CharSequence[] list, DialogInterface.OnClickListener l) {
            items = list;
            itemsListener = l;
            return this;
        }

        /** Marca cuál de las opciones está elegida ahora. */
        Builder setSelected(int i) {
            selected = i;
            return this;
        }

        /** Ícono propio para el círculo de arriba (por ejemplo, un reloj). */
        Builder setIcon(int res) {
            icon = res;
            return this;
        }

        Builder setView(View v) {
            view = v;
            return this;
        }

        Builder setPositiveButton(CharSequence text, DialogInterface.OnClickListener l) {
            posText = text;
            pos = l;
            return this;
        }

        Builder setNegativeButton(CharSequence text, DialogInterface.OnClickListener l) {
            negText = text;
            neg = l;
            return this;
        }

        Builder setNeutralButton(CharSequence text, DialogInterface.OnClickListener l) {
            neuText = text;
            neu = l;
            return this;
        }

        Builder setCancelable(boolean b) {
            cancelable = b;
            return this;
        }

        Builder setOnDismissListener(DialogInterface.OnDismissListener l) {
            onDismiss = l;
            return this;
        }

        Dialog show() {
            Dialog d = build();
            // Si la pantalla ya se cerró (por ejemplo, llegó una respuesta tarde), no se muestra nada.
            if (c instanceof android.app.Activity) {
                android.app.Activity a = (android.app.Activity) c;
                if (a.isFinishing() || a.isDestroyed()) return d;
            }
            try {
                d.show();
            } catch (RuntimeException e) {
                android.util.Log.w("Jueves", "No pude mostrar el aviso", e);
            }
            return d;
        }

        Dialog create() {
            return build();
        }

        // ------------------------------------------------------------------ armado

        private int dp(float v) {
            return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
        }

        /** Borrar, quitar, desinstalar…: lo que no se deshace va en rojo. */
        private static boolean danger(CharSequence t) {
            if (t == null) return false;
            String s = TextTools.norm(t.toString());
            return s.matches(".*\\b(borrar|borra|borrarlo|borrarla|quitar|quita|eliminar|desinstalar|vaciar|olvidar)\\b.*");
        }

        private static GradientDrawable round(int color, float radius, int stroke, int strokeColor) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(color);
            g.setCornerRadius(radius);
            if (stroke > 0) g.setStroke(stroke, strokeColor);
            return g;
        }

        private Dialog build() {
            final Dialog d = new Dialog(c);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            d.setCancelable(cancelable);
            d.setCanceledOnTouchOutside(cancelable);
            if (onDismiss != null) d.setOnDismissListener(onDismiss);

            final int text = c.getColor(R.color.text), muted = c.getColor(R.color.muted),
                    accent = c.getColor(R.color.accent), red = c.getColor(R.color.danger),
                    line = c.getColor(R.color.line);
            final boolean isDanger = danger(posText) || danger(neuText);

            // La tarjeta
            LinearLayout card = new LinearLayout(c);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(22), dp(22), dp(22), dp(18));
            card.setBackground(round(0xF2061520, dp(24), dp(1), (accent & 0x00FFFFFF) | 0x55000000));
            card.setElevation(dp(12));

            // Ícono redondo arriba: basurero en rojo si borra algo, si no una campanita celeste
            if (title != null) {
                FrameLayout badge = new FrameLayout(c);
                int tint = isDanger ? red : accent;
                badge.setBackground(round((tint & 0x00FFFFFF) | 0x26000000, dp(22), 0, 0));
                ImageView icon = new ImageView(c);
                icon.setImageResource(isDanger ? R.drawable.ic_trash : this.icon != 0 ? this.icon
                        : items != null ? R.drawable.ic_chevron : R.drawable.ic_bell);
                icon.setImageTintList(ColorStateList.valueOf(tint));
                badge.addView(icon, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
                if (items != null && this.icon == 0 && !isDanger) icon.setRotation(90);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(44), dp(44));
                blp.bottomMargin = dp(14);
                card.addView(badge, blp);

                TextView t = new TextView(c);
                t.setText(title);
                t.setTextColor(text);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
                t.setTypeface(Fonts.medium(c));
                t.setLineSpacing(0, 1.1f);
                card.addView(t);
            }

            // El cuerpo va en un ScrollView por si el texto o la lista son largos
            LinearLayout body = new LinearLayout(c);
            body.setOrientation(LinearLayout.VERTICAL);
            if (message != null) {
                TextView m = new TextView(c);
                m.setText(message);
                m.setTextColor(muted);
                m.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
                m.setLineSpacing(dp(3), 1f);
                m.setPadding(0, title != null ? dp(8) : 0, 0, 0);
                body.addView(m);
            }
            if (items != null) {
                for (int i = 0; i < items.length; i++) {
                    final int which = i;
                    TextView row = new TextView(c);
                    row.setText(items[i]);
                    row.setTextColor(text);
                    row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
                    row.setTypeface(Fonts.medium(c));
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setMinHeight(dp(52));
                    row.setPadding(dp(16), dp(10), dp(16), dp(10));
                    boolean sel = i == selected;
                    if (sel) row.setTextColor(0xFF27DDEE);
                    row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3327DDEE),
                            round(sel ? 0xFF123241 : 0xFF0A1F29, dp(16), dp(sel ? 1.5f : 1), sel ? 0xFF27DDEE : line), null));
                    row.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        d.dismiss();
                        if (itemsListener != null) itemsListener.onClick(d, which);
                    });
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.topMargin = dp(i == 0 ? (message != null || title != null ? 16 : 0) : 8);
                    body.addView(row, rlp);
                }
            }
            if (view != null) {
                if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
                LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                vlp.topMargin = dp(12);
                body.addView(view, vlp);
            }
            if (body.getChildCount() > 0) {
                ScrollView sv = new ScrollView(c);
                sv.setVerticalScrollBarEnabled(false);
                sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
                sv.addView(body);
                // Que abra desde arriba: sin esto, el foco salta al primer campo de texto
                // y la hoja aparece un poco bajada, con la primera parte escondida.
                body.setFocusableInTouchMode(true);
                body.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
                body.requestFocus();
                sv.post(() -> sv.scrollTo(0, 0));
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
                slp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                slp.weight = 0;
                card.addView(sv, slp);
                // que una lista muy larga no tape toda la pantalla
                sv.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                    int max = (int) (c.getResources().getDisplayMetrics().heightPixels * 0.55f);
                    if (sv.getHeight() > max) {
                        sv.getLayoutParams().height = max;
                        sv.requestLayout();
                    }
                });
            }

            // Botones: el principal a la derecha (relleno), el otro discreto a la izquierda
            int buttons = (posText != null ? 1 : 0) + (negText != null ? 1 : 0) + (neuText != null ? 1 : 0);
            if (buttons > 0) {
                LinearLayout bar = new LinearLayout(c);
                bar.setOrientation(buttons == 3 ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                barLp.topMargin = dp(20);
                card.addView(bar, barLp);
                if (buttons == 3) {
                    addButton(bar, d, posText, pos, DialogInterface.BUTTON_POSITIVE, danger(posText) ? 2 : 1, true);
                    addButton(bar, d, neuText, neu, DialogInterface.BUTTON_NEUTRAL, danger(neuText) ? 3 : 0, true);
                    addButton(bar, d, negText, neg, DialogInterface.BUTTON_NEGATIVE, 0, true);
                } else {
                    if (negText != null) addButton(bar, d, negText, neg, DialogInterface.BUTTON_NEGATIVE, 0, false);
                    if (neuText != null) addButton(bar, d, neuText, neu, DialogInterface.BUTTON_NEUTRAL, danger(neuText) ? 3 : 0, false);
                    if (posText != null) {
                        addButton(bar, d, posText, pos, DialogInterface.BUTTON_POSITIVE,
                                danger(posText) ? 2 : negText == null && neuText == null && items != null ? 0 : 1, false);
                    }
                }
            }

            // Ventana: sin el fondo gris de Android, con la pantalla de atrás oscurecida
            FrameLayout root = new FrameLayout(c);
            root.setPadding(dp(20), dp(24), dp(20), dp(24));
            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            root.addView(card, clp);
            d.setContentView(root);
            Window w = d.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                int width = Math.min(c.getResources().getDisplayMetrics().widthPixels, dp(460));
                w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
                w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                w.setDimAmount(0.62f);
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                    w.getAttributes().setBlurBehindRadius(dp(18));
                }
                if (view == null) w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
                else w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }

            // Entrada suave: crece un poquito y aparece
            d.setOnShowListener(x -> {
                card.setAlpha(0f);
                card.setScaleX(0.93f);
                card.setScaleY(0.93f);
                card.setTranslationY(dp(14));
                card.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0)
                        .setDuration(240).setInterpolator(new DecelerateInterpolator(2.2f)).start();
                if (isDanger) card.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            });
            return d;
        }

        /**
         * style: 0 discreto (borde), 1 principal (celeste), 2 peligro (rojo), 3 peligro discreto (texto rojo).
         */
        private void addButton(LinearLayout bar, Dialog d, CharSequence label, DialogInterface.OnClickListener l,
                               int which, int style, boolean stacked) {
            TextView b = new TextView(c);
            b.setText(label);
            b.setAllCaps(false);
            b.setGravity(Gravity.CENTER);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            b.setTypeface(Fonts.medium(c));
            b.setSingleLine(true);
            b.setPadding(dp(14), 0, dp(14), 0);
            int line = c.getColor(R.color.line), red = c.getColor(R.color.danger);
            GradientDrawable shape;
            int ripple;
            switch (style) {
                case 1:
                    shape = round(c.getColor(R.color.accent), dp(26), 0, 0);
                    b.setTextColor(0xFF021418);
                    ripple = 0x33FFFFFF;
                    break;
                case 2:
                    shape = round(red, dp(26), 0, 0);
                    b.setTextColor(0xFF1E0707);
                    ripple = 0x33FFFFFF;
                    break;
                case 3:
                    shape = round(0x00000000, dp(26), dp(1), (red & 0x00FFFFFF) | 0x66000000);
                    b.setTextColor(red);
                    ripple = 0x33FF5A66;
                    break;
                default:
                    shape = round(0x00000000, dp(26), dp(1), line);
                    b.setTextColor(c.getColor(R.color.text));
                    ripple = 0x2227DDEE;
                    break;
            }
            b.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), shape, null));
            b.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                d.dismiss();
                if (l != null) l.onClick(d, which);
            });
            LinearLayout.LayoutParams lp = stacked
                    ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50))
                    : new LinearLayout.LayoutParams(0, dp(50), 1f);
            if (bar.getChildCount() > 0) {
                if (stacked) lp.topMargin = dp(8);
                else lp.leftMargin = dp(10);
            }
            bar.addView(b, lp);
        }
    }

    /**
     * Un Spinner que, al tocarlo, abre la lista en una hoja de Jueves en vez del
     * menú desplegable de Android. El Spinner sigue guardando la opción y avisando.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    static void asSheet(android.widget.Spinner sp, String title) {
        if (sp == null) return;
        sp.setOnTouchListener((v, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_UP) {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                android.widget.SpinnerAdapter ad = sp.getAdapter();
                if (ad == null || ad.getCount() == 0) return true;
                CharSequence[] list = new CharSequence[ad.getCount()];
                for (int i = 0; i < list.length; i++) list[i] = String.valueOf(ad.getItem(i));
                new Builder(sp.getContext())
                        .setTitle(title)
                        .setItems(list, (d, which) -> sp.setSelection(which))
                        .setSelected(sp.getSelectedItemPosition())
                        .setNegativeButton("Cerrar", null)
                        .show();
            }
            return true;
        });
    }
}
