package com.ahmad016.tvtube

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

internal class UpdateDialog(private val activity: Activity) {
    private val dialog = Dialog(activity)
    private val panel = LinearLayout(activity)
    private val ink = Color.rgb(241, 241, 241)
    private val dark = Color.rgb(33, 33, 33)
    private fun dp(n: Int) = (n * activity.resources.displayMetrics.density).roundToInt()
    private fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    init {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        panel.orientation = LinearLayout.VERTICAL
        panel.setPadding(dp(30), dp(24), dp(30), dp(22))
        panel.background = shape(dark, 20)
        dialog.setContentView(panel)
        dialog.setCanceledOnTouchOutside(false)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(minOf(dp(466), activity.resources.displayMetrics.widthPixels - dp(48)), ViewGroup.LayoutParams.WRAP_CONTENT)
            setDimAmount(.72f)
        }
    }

    fun show(title: String, subtitle: String, detail: String, vararg actions: Pair<String, () -> Unit>,
             cancelable: Boolean = true): TextView {
        panel.removeAllViews()
        fun label(text: String, size: Float, top: Int): TextView {
            val view = TextView(activity)
            view.text = text
            view.textSize = size
            view.setTextColor(ink)
            view.setPadding(0, dp(top), 0, 0)
            panel.addView(view)
            return view
        }
        label(title, 25f, 0).setTypeface(null, Typeface.BOLD)
        label(subtitle, 17f, 6)
        val status = label(detail, 15f, 14)
        val row = LinearLayout(activity)
        row.gravity = Gravity.START
        row.setPadding(0, dp(18), 0, 0)
        if (actions.isNotEmpty()) panel.addView(row)
        for ((text, action) in actions) {
            val button = Button(activity)
            button.text = text
            button.isAllCaps = false
            button.setPadding(dp(18), 0, dp(18), 0)
            button.stateListAnimator = null
            fun focus(selected: Boolean) {
                button.background = shape(if (selected) ink else Color.DKGRAY, 30)
                button.setTextColor(if (selected) dark else ink)
            }
            focus(false)
            button.setOnFocusChangeListener { _, selected -> focus(selected) }
            button.setOnClickListener { action() }
            row.addView(button, LinearLayout.LayoutParams(-2, dp(42)).apply { marginEnd = dp(10) })
        }
        dialog.setCancelable(cancelable)
        if (!dialog.isShowing) dialog.show()
        row.getChildAt(0)?.requestFocus()
        return status
    }

    fun dismiss() = dialog.dismiss()
}
