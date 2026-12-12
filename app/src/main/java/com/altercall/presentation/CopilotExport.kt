package com.altercall.presentation

import android.content.Intent
import android.provider.CalendarContract
import com.altercall.ai.copilot.ActionItem
import com.altercall.presentation.ui.model.CallItemUi

/**
 * Copilot export without any sync of Callion's own: the calendar app's "new event" editor opens with the action item
 * filled in, and the user saves it (to a phone-only calendar if they want it to stay offline). No calendar permission.
 */
object CopilotExport {

    fun calendar(item: CallItemUi, action: ActionItem, now: Long = System.currentTimeMillis()): Intent {
        // No time in the item: the next full hour, so the editor opens on something sensible the user can change.
        val start = action.dueAt ?: ((now / HOUR) + 1) * HOUR
        val from = listOfNotNull(item.title, item.number?.takeIf { it != item.title }).joinToString(" · ")
        return Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, action.title(item.title.takeIf { item.isContact || item.title != item.number }))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 30 * 60_000L)
            .putExtra(CalendarContract.Events.DESCRIPTION, "${action.text}\n\nFrom a call with $from (Callion, made on this phone)")
    }

    private const val HOUR = 3_600_000L
}
