package com.mnm.filearranger

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Shared look for the app: forest-green theme, rounded cards, icon buttons. */
object Ui {
    val GREEN = Color.parseColor("#1B5E20")
    val GREEN2 = Color.parseColor("#2E7D32")
    val GREEN_LIGHT = Color.parseColor("#E8F5E9")
    val AMBER = Color.parseColor("#FFB300")
    val TEAL = Color.parseColor("#00796B")
    val BG = Color.parseColor("#F3F6F1")
    val TEXT = Color.parseColor("#1C2A1E")
    val MUTED = Color.parseColor("#5F6F62")
    val LINE = Color.parseColor("#D5DED6")

    fun dp(c: Context, v: Number) = (v.toFloat() * c.resources.displayMetrics.density).toInt()

    fun rounded(c: Context, color: Int, radiusDp: Int = 14, stroke: Int? = null, strokeDp: Int = 1) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(c, radiusDp).toFloat()
            if (stroke != null) setStroke(dp(c, strokeDp), stroke)
        }

    private fun ripple(c: Context, bg: Drawable, rippleColor: Int) =
        RippleDrawable(ColorStateList.valueOf(rippleColor), bg, rounded(c, Color.WHITE))

    fun icon(c: Context, res: Int, color: Int, sizeDp: Int = 20): Drawable =
        c.getDrawable(res)!!.mutate().apply {
            setTint(color)
            setBounds(0, 0, dp(c, sizeDp), dp(c, sizeDp))
        }

    /** Green top bar with logo (or back arrow), title and subtitle. */
    fun header(a: Activity, title: String, subtitle: String, onBack: (() -> Unit)? = null): View {
        val bar = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(GREEN)
            setPadding(dp(a, 16), dp(a, 14), dp(a, 16), dp(a, 16))
        }
        val logo = ImageView(a).apply {
            if (onBack != null) {
                setImageDrawable(icon(a, R.drawable.ic_back, Color.WHITE, 26))
                setPadding(dp(a, 4), dp(a, 4), dp(a, 4), dp(a, 4))
                background = ripple(a, rounded(a, Color.TRANSPARENT, 24), Color.parseColor("#33FFFFFF"))
                setOnClickListener { onBack() }
            } else {
                setImageResource(R.mipmap.ic_launcher)
            }
        }
        bar.addView(logo, LinearLayout.LayoutParams(dp(a, 44), dp(a, 44)))
        val texts = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(a, 12), 0, 0, 0) }
        texts.addView(TextView(a).apply {
            text = title; textSize = 21f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
        })
        texts.addView(TextView(a).apply {
            text = subtitle; textSize = 13f; setTextColor(Color.parseColor("#C8E6C9"))
        })
        bar.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        return bar
    }

    /** White rounded card. */
    fun card(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(c, Color.WHITE, 16, LINE)
        elevation = dp(c, 2).toFloat()
        setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14))
    }

    fun cardParams(c: Context) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
        setMargins(dp(c, 14), dp(c, 12), dp(c, 14), 0)
    }

    fun sectionTitle(c: Context, text: String, iconRes: Int? = null) = TextView(c).apply {
        this.text = text
        textSize = 16f
        setTextColor(GREEN)
        setTypeface(typeface, Typeface.BOLD)
        if (iconRes != null) {
            setCompoundDrawablesRelative(icon(c, iconRes, GREEN2, 20), null, null, null)
            compoundDrawablePadding = dp(c, 8)
        }
        setPadding(0, 0, 0, dp(c, 8))
    }

    fun hint(c: Context, text: String) = TextView(c).apply {
        this.text = text; textSize = 13f; setTextColor(MUTED)
    }

    enum class Style { FILLED, OUTLINED, SOFT }

    fun button(c: Context, text: String, iconRes: Int?, style: Style = Style.FILLED, color: Int = GREEN2) =
        Button(c).apply {
            this.text = text
            isAllCaps = false
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            stateListAnimator = null
            minHeight = dp(c, 50)
            val (bg, fg) = when (style) {
                Style.FILLED -> rounded(c, color, 12) to Color.WHITE
                Style.OUTLINED -> rounded(c, Color.WHITE, 12, color, 2) to color
                Style.SOFT -> rounded(c, GREEN_LIGHT, 12) to color
            }
            background = ripple(c, bg, if (style == Style.FILLED) Color.parseColor("#44FFFFFF") else Color.parseColor("#2200A000"))
            setTextColor(fg)
            if (iconRes != null) {
                setCompoundDrawablesRelative(icon(c, iconRes, fg, 20), null, null, null)
                compoundDrawablePadding = dp(c, 6)
            }
            setPadding(dp(c, 14), 0, dp(c, 14), 0)
            gravity = Gravity.CENTER
        }

    /** Big coloured tile: icon in a circle, title and one-line description. */
    fun tile(c: Context, title: String, subtitle: String, iconRes: Int, color: Int): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ripple(c, rounded(c, color, 18), Color.parseColor("#44FFFFFF"))
            elevation = dp(c, 3).toFloat()
            isClickable = true
            setPadding(dp(c, 16), dp(c, 16), dp(c, 16), dp(c, 16))
            addView(ImageView(c).apply {
                setImageDrawable(icon(c, iconRes, color, 26))
                background = rounded(c, Color.WHITE, 26)
                scaleType = ImageView.ScaleType.CENTER
            }, LinearLayout.LayoutParams(dp(c, 50), dp(c, 50)))
            val t = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(c, 14), 0, 0, 0) }
            t.addView(TextView(c).apply {
                text = title; textSize = 17f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
            })
            t.addView(TextView(c).apply {
                text = subtitle; textSize = 13f; setTextColor(Color.parseColor("#EEFFFFFF"))
            })
            addView(t, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(ImageView(c).apply { setImageDrawable(icon(c, R.drawable.ic_chevron, Color.WHITE, 24)) })
        }

    fun styleCheck(c: Context, cb: android.widget.CheckBox) = cb.apply {
        buttonTintList = ColorStateList.valueOf(GREEN2)
        setTextColor(TEXT)
        textSize = 14f
        setPadding(dp(c, 4), dp(c, 6), 0, dp(c, 6))
    }
}
