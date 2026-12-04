package HenryJayZ.CelSuite.Cellium.ui

import android.content.Context
import android.view.ContextThemeWrapper
import com.google.android.material.button.MaterialButton
import HenryJayZ.CelSuite.Cellium.R

/** Programmatic buttons that actually pick up the 2026 theme
 * (bare `Button(ctx)` renders 2007 gray - never use it). */
fun celButton(
    ctx: Context,
    text: String,
    style: Int = R.style.Widget_Cellium_Button,
): MaterialButton = MaterialButton(ContextThemeWrapper(ctx, style)).apply {
    this.text = text
}
