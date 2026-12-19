package com.twelvetesters.sdk.sample

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.TextView
import com.twelvetesters.sdk.DailyVerification
import com.twelvetesters.sdk.TwelveTesters
import com.twelvetesters.sdk.VerificationListener
import java.text.DateFormat
import java.util.Date

class MainActivity : Activity() {
    private lateinit var statusText: TextView
    private lateinit var deviceText: TextView
    private lateinit var todayText: TextView
    private lateinit var eventsText: TextView
    private lateinit var historyText: TextView

    private val timeFormat = DateFormat.getTimeInstance(DateFormat.MEDIUM)
    private var lastLoggedSummary = ""
    private val listener = VerificationListener { today ->
        render(today)
        logSummary(today)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applySystemBarPadding(findViewById(R.id.root))

        statusText = findViewById(R.id.status_text)
        deviceText = findViewById(R.id.device_text)
        todayText = findViewById(R.id.today_text)
        eventsText = findViewById(R.id.events_text)
        historyText = findViewById(R.id.history_text)

        findViewById<Button>(R.id.start_button).setOnClickListener {
            TwelveTesters.startVerification()
            renderLatest()
        }
        findViewById<Button>(R.id.stop_button).setOnClickListener {
            TwelveTesters.stopVerification()
            renderLatest()
        }
        findViewById<Button>(R.id.second_screen_button).setOnClickListener {
            startActivity(Intent(this, SecondActivity::class.java))
        }
        findViewById<Button>(R.id.clear_button).setOnClickListener {
            TwelveTesters.clearLocalData()
            renderLatest()
        }

        deviceText.text = TwelveTesters.deviceInfo()?.let {
            """
            Manufacturer:    ${it.manufacturer}
            Model:           ${it.model}
            Android version: ${it.androidVersion}
            API level:       ${it.apiLevel}
            Device type:     ${it.deviceType}
            """.trimIndent()
        } ?: "SDK not initialized"
    }

    override fun onStart() {
        super.onStart()
        TwelveTesters.addListener(listener)
    }

    override fun onStop() {
        TwelveTesters.removeListener(listener)
        super.onStop()
    }

    private fun renderLatest() {
        TwelveTesters.todayVerification()?.let(::render)
    }

    private fun render(today: DailyVerification) {
        statusText.text = "Initialized: ${TwelveTesters.isInitialized}\n" +
            "Verification active: ${TwelveTesters.isVerificationActive()}"

        todayText.text = """
            Day:               ${today.dayKey} (${today.timeZoneId})
            Qualifying time:   ${today.qualifyingSeconds} s of ${today.requiredSeconds} s
            Completed:         ${if (today.isCompleted) "yes at ${time(today.completedAtMillis)}" else "no"}
            Active periods:    ${today.activePeriods}
            First active:      ${time(today.firstActiveAtMillis)}
            Last active:       ${time(today.lastActiveAtMillis)}
            Check-in status:   ${today.reportStatus}
        """.trimIndent()

        eventsText.text = today.events
            .takeLast(MAX_EVENTS_SHOWN)
            .reversed()
            .joinToString("\n") { "${time(it.atMillis)}  ${it.type}" }
            .ifEmpty { "None yet" }

        historyText.text = TwelveTesters.verificationHistory()
            .joinToString("\n") {
                "${it.dayKey}  ${it.qualifyingSeconds}s  " +
                    "${if (it.isCompleted) "complete" else "incomplete"}  ${it.reportStatus}"
            }
            .ifEmpty { "No days recorded" }
    }

    /** Mirrors the on-screen state to Logcat so the sample can be checked with `adb logcat`. */
    private fun logSummary(today: DailyVerification) {
        val summary = "active=${TwelveTesters.isVerificationActive()} day=${today.dayKey} " +
            "seconds=${today.qualifyingSeconds}/${today.requiredSeconds} completed=${today.isCompleted} " +
            "periods=${today.activePeriods} status=${today.reportStatus} " +
            "lastEvent=${today.events.lastOrNull()?.type}"
        if (summary != lastLoggedSummary) {
            lastLoggedSummary = summary
            Log.i(LOG_TAG, summary)
        }
    }

    private fun time(millis: Long?): String = millis?.let { timeFormat.format(Date(it)) } ?: "-"

    private companion object {
        const val MAX_EVENTS_SHOWN = 15
        const val LOG_TAG = "TwelveTestersSample"
    }
}
