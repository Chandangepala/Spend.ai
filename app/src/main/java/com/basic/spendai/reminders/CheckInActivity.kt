package com.basic.spendai.reminders

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.basic.spendai.ui.ExpenseViewModel
import com.basic.spendai.ui.checkin.CheckInActions
import com.basic.spendai.ui.checkin.CheckInScreen
import com.basic.spendai.ui.motion.LocalReducedMotion
import com.basic.spendai.ui.motion.reducedMotion
import com.basic.spendai.ui.theme.SpendaiTheme
import com.basic.spendai.util.LocalCurrency
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * The full-screen daily check-in, opened over other apps by [ReminderReceiver]. Never shown over the
 * lock screen: it holds the user's spending, so it waits behind it until the phone is unlocked.
 */
class CheckInActivity : ComponentActivity() {
    private val viewModel: ExpenseViewModel by viewModels()

    /** The user has dealt with today, so closing or leaving needs no follow-up. */
    private var handled by mutableStateOf(false)
    private var finished by mutableStateOf(false)
    private lateinit var day: LocalDate

    /** We opened something ourselves (the speech recognizer), so being covered isn't "leaving". */
    private var openedOther = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shownAt = System.currentTimeMillis()
        handled = savedInstanceState?.getBoolean(KEY_HANDLED) ?: false
        finished = savedInstanceState?.getBoolean(KEY_FINISHED) ?: false
        day = savedInstanceState?.getString(KEY_DAY)?.let(LocalDate::parse) ?: LocalDate.now()
        enableEdgeToEdge()
        setContent {
            SpendaiTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                val checkIn by viewModel.checkIn.collectAsStateWithLifecycle()
                val titles by viewModel.detectionTitles.collectAsStateWithLifecycle()
                var budgetNote by remember { mutableStateOf<String?>(null) }
                // This screen's additions can cross a budget; the nudge is only ever raised once, so show it here.
                LaunchedEffect(viewModel) { viewModel.nudges.collect { budgetNote = it } }
                // Back doesn't skip the check-in; "Later" does. Once finished, it closes as usual.
                BackHandler { if (finished) finish() }

                CompositionLocalProvider(LocalCurrency provides state.currency, LocalReducedMotion provides reducedMotion(this)) {
                    checkIn?.let { ui ->
                        CheckInScreen(
                            ui = ui,
                            titles = titles,
                            handled = handled,
                            finished = finished,
                            budgetNote = budgetNote,
                            actions = actions,
                        )
                    }
                }
            }
        }
    }

    private val actions by lazy {
        CheckInActions(
            onParse = viewModel::parseQuickEntry,
            findDuplicate = viewModel::findDuplicate,
            onAdd = { item, timestamp -> viewModel.addExpense(item.title, item.amount, item.category, timestamp) },
            onAccept = viewModel::acceptDetection,
            onDismissSms = viewModel::dismissDetection,
            onRename = viewModel::renameDetection,
            onHandled = { handled = true },
            onDone = { finished = true },
            onNothingToday = {
                handled = true
                viewModel.markSpentNothing(day)
                finish()
            },
            onNothingYesterday = { viewModel.markSpentNothing(day.minusDays(1)) },
            onLater = { followUp(CheckIn.Event.LATER) },
            onReviewAll = { openApp(ReminderTarget.REVIEW) },
            onSettings = { openApp(ReminderTarget.SETTINGS) },
            onClose = ::finish,
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        shownAt = System.currentTimeMillis()
    }

    override fun onStart() {
        super.onStart()
        openedOther = false
        // Left waiting past midnight, or sorted out in the app meanwhile: nothing to ask any more.
        if (day != LocalDate.now()) return finish()
        lifecycleScope.launch { if (!handled && !ReminderReceiver.facts(this@CheckInActivity).needsCheckIn) finish() }
    }

    override fun onResume() {
        super.onResume()
        inFront = true
        ReminderReceiver.dismiss(this)
        viewModel.scanSms()
    }

    override fun onPause() {
        inFront = false
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (isFinishing || isChangingConfigurations || openedOther) return
        // The screen went off or the phone is locked: still waiting here at the next unlock.
        val awake = getSystemService(PowerManager::class.java).isInteractive
        if (!awake || getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        if (handled) finish() else followUp(CheckIn.Event.LEFT)
    }

    @Deprecated("Deprecated in Java")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        openedOther = true
        @Suppress("DEPRECATION")
        super.startActivityForResult(intent, requestCode, options)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_HANDLED, handled)
        outState.putBoolean(KEY_FINISHED, finished)
        outState.putString(KEY_DAY, day.toString())
    }

    private fun followUp(event: CheckIn.Event) {
        ReminderReceiver.followUp(applicationContext, event)
        // Out of the way either way. Left with Home, it stays in the background so typed text isn't lost.
        if (event == CheckIn.Event.LATER) moveTaskToBackQuietly()
    }

    /** "Later": keep what was typed for when it comes back, without counting this as leaving. */
    private fun moveTaskToBackQuietly() {
        openedOther = true
        if (!moveTaskToBack(true)) finish()
    }

    private fun openApp(target: ReminderTarget) {
        handled = true
        startActivity(ReminderReceiver.appIntent(this, target))
        finish()
    }

    companion object {
        private const val KEY_HANDLED = "handled"
        private const val KEY_FINISHED = "finished"
        private const val KEY_DAY = "day"

        /** When the screen last really opened: Android gives no error when it blocks a launch. */
        @Volatile
        internal var shownAt = 0L
            private set

        @Volatile
        internal var inFront = false
            private set

        fun intent(context: Context): Intent =
            Intent(context, CheckInActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
