package com.vedit.core.ui

import java.text.DateFormat
import java.util.Date

/** Local date and time for display. */
fun formatDateTime(ms: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))
