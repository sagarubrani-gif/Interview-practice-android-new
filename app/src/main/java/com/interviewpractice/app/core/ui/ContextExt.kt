package com.interviewpractice.app.core.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

/**
 * Walks the ContextWrapper chain to the Activity.
 *
 * Compose's LocalContext is not guaranteed to be an Activity, but Credential Manager requires one
 * to render its sheet over. Unwrapping is the standard workaround.
 */
fun Context.findActivity(): Activity {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    error("No Activity found in context chain")
}
