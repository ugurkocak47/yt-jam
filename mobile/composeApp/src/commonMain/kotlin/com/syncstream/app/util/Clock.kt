package com.syncstream.app.util

import kotlin.time.TimeSource

private val start = TimeSource.Monotonic.markNow()

/** Monotonik milisaniye saati — AdDetector ve echo penceresi için. */
fun monotonicNowMs(): Long = start.elapsedNow().inWholeMilliseconds
