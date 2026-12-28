package com.basic.spendai.ui.checkin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.basic.spendai.ai.AiResult
import com.basic.spendai.ai.QuickEntryItem
import com.basic.spendai.data.Category
import com.basic.spendai.data.DetectedTransaction
import com.basic.spendai.data.Expense
import com.basic.spendai.reminders.CheckIn
import com.basic.spendai.ui.components.ClayButton
import com.basic.spendai.ui.components.ClayOutlinedButton
import com.basic.spendai.ui.components.DuplicateDialog
import com.basic.spendai.ui.detected.DetectedItem
import com.basic.spendai.ui.detected.EditTitleDialog
import com.basic.spendai.ui.home.QuickEntryInput
import com.basic.spendai.ui.home.QuickEntryReview
import com.basic.spendai.ui.home.QuickRow
import com.basic.spendai.util.LocalCurrency
import com.basic.spendai.util.formatCurrency
import kotlinx.coroutines.launch
import java.text.DecimalFormat

/** Everything the check-in screen shows, worked out from the user's data. */
data class CheckInUi(
    /** Today's and yesterday's SMS spends still waiting, newest first. */
    val recentSms: List<DetectedTransaction> = emptyList(),
    /** Every waiting SMS spend, older ones included. */
    val pendingCount: Int = 0,
    val smsFromToday: Boolean = false,
    val todayCount: Int = 0,
    val todayTotal: Double = 0.0,
    val offerYesterday: Boolean = false,
    /** Where "yesterday" spends are saved: the start of that day. */
    val yesterday: Long = 0,
    val laterLeft: Int = CheckIn.MAX_LATER,
    /** False close to midnight, when "Later" would fall on the next day. */
    val laterComesBack: Boolean = true,
)

class CheckInActions(
    val onParse: suspend (String) -> AiResult<List<QuickEntryItem>>,
    val findDuplicate: suspend (amount: Double, timestamp: Long) -> Expense?,
    val onAdd: (QuickEntryItem, timestamp: Long) -> Unit,
    val onAccept: (DetectedTransaction, Category) -> Unit,
    val onDismissSms: (DetectedTransaction) -> Unit,
    val onRename: (DetectedTransaction, String, Boolean) -> Unit,
    /** The user has dealt with today, so "Done" can be offered. */
    val onHandled: () -> Unit,
    val onDone: () -> Unit,
    val onNothingToday: () -> Unit,
    val onNothingYesterday: () -> Unit,
    val onLater: () -> Unit,
    val onReviewAll: () -> Unit,
    val onSettings: () -> Unit,
    val onClose: () -> Unit,
)

@Composable
fun CheckInScreen(
    ui: CheckInUi,
    titles: Map<Long, String>,
    handled: Boolean,
    finished: Boolean,
    budgetNote: String?,
    actions: CheckInActions,
) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .wrapContentWidth(Alignment.CenterHorizontally)
                .widthIn(max = 600.dp),
        ) {
            if (finished) AllSet(ui, budgetNote, actions.onClose) else Questions(ui, titles, handled, budgetNote, actions)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Questions(ui: CheckInUi, titles: Map<Long, String>, handled: Boolean, budgetNote: String?, actions: CheckInActions) {
    val scope = rememberCoroutineScope()
    val currency = LocalCurrency.current
    var renaming by remember { mutableStateOf<DetectedTransaction?>(null) }
    val duplicates = remember { mutableStateListOf<Pair<Expense, () -> Unit>>() }

    fun add(items: List<QuickEntryItem>, timestamp: Long?) {
        scope.launch {
            // Every check runs before anything is saved, so two alike in one note aren't each other's duplicate.
            val at = timestamp ?: System.currentTimeMillis()
            val checked = items.map { it to actions.findDuplicate(it.amount, at) }
            checked.forEach { (item, existing) ->
                val save = { actions.onAdd(item, at) }
                if (existing == null) save() else duplicates += existing to save
            }
            actions.onHandled()
        }
    }

    // Answering the last SMS spend finishes the list; accepting any counts as adding.
    fun answered(added: Boolean) {
        if (added || ui.recentSms.size <= 1) actions.onHandled()
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Today's spending", style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (ui.todayCount == 0) "Nothing logged yet. It takes a few seconds." else "${formatCurrency(ui.todayTotal, currency)} logged so far.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            budgetNote?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }

            if (ui.recentSms.isNotEmpty()) {
                Text("From your bank SMS", style = MaterialTheme.typography.titleMedium)
                ui.recentSms.take(CheckIn.MAX_SMS).forEach { sms ->
                    key(sms.id) {
                        DetectedItem(
                            detection = sms,
                            title = titles[sms.id] ?: sms.merchant,
                            hiddenMode = false,
                            onAccept = { category ->
                                scope.launch {
                                    val existing = actions.findDuplicate(sms.amount, sms.timestamp)
                                    val accept = {
                                        actions.onAccept(sms, category)
                                        answered(added = true)
                                    }
                                    if (existing == null) accept() else duplicates += existing to accept
                                }
                            },
                            onDismiss = {
                                actions.onDismissSms(sms)
                                answered(added = false)
                            },
                            onRestore = {},
                            onRename = { renaming = sms },
                        )
                    }
                }
                if (ui.pendingCount > minOf(ui.recentSms.size, CheckIn.MAX_SMS)) {
                    TextButton(onClick = actions.onReviewAll) { Text("Review all ${ui.pendingCount} in the app") }
                }
            }

            QuickAdd(
                heading = if (ui.todayCount == 0 && ui.recentSms.isEmpty()) "What did you spend today?" else "What else did you spend today?",
                saver = "today",
                onParse = actions.onParse,
                onSave = { add(it, null) },
            )

            if (ui.offerYesterday) {
                QuickAdd(
                    heading = "Yesterday is empty too",
                    saver = "yesterday",
                    onParse = actions.onParse,
                    onSave = { add(it, ui.yesterday) },
                    onNothing = actions.onNothingYesterday,
                )
            }
        }

        // Out of the way while typing, so small screens keep room for the text box.
        if (!WindowInsets.isImeVisible) Exits(ui, handled, actions)
    }

    duplicates.firstOrNull()?.let { (existing, save) ->
        DuplicateDialog(
            existing = existing,
            onAddAnyway = {
                save()
                duplicates.removeAt(0)
            },
            onSkip = { duplicates.removeAt(0) },
        )
    }

    renaming?.let { sms ->
        EditTitleDialog(
            initial = (titles[sms.id] ?: sms.merchant).orEmpty(),
            canRemember = sms.merchant != null || sms.rawMerchant != null,
            onSave = { title, remember ->
                actions.onRename(sms, title, remember)
                renaming = null
            },
            onCancel = { renaming = null },
        )
    }
}

@Composable
private fun Exits(ui: CheckInUi, handled: Boolean, actions: CheckInActions) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (handled) {
            ClayButton(onClick = actions.onDone, modifier = Modifier.fillMaxWidth()) {
                Text("Done", style = MaterialTheme.typography.labelLarge)
            }
        }
        // An honest way out: without it, people make up a spend to get past the screen.
        if (ui.todayCount == 0 && !ui.smsFromToday) {
            ClayOutlinedButton(onClick = actions.onNothingToday, modifier = Modifier.fillMaxWidth()) {
                Text("I spent nothing today", style = MaterialTheme.typography.labelLarge)
            }
        }
        if (!handled && ui.laterLeft > 0) {
            TextButton(onClick = actions.onLater) { Text(if (ui.laterComesBack) "Later (about 15 min)" else "Not today") }
        }
        TextButton(onClick = actions.onSettings) {
            Text("Change or turn off", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A quick-entry box that turns into an editable list to confirm, for one day. */
@Composable
private fun QuickAdd(
    heading: String,
    saver: String,
    onParse: suspend (String) -> AiResult<List<QuickEntryItem>>,
    onSave: (List<QuickEntryItem>) -> Unit,
    onNothing: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var text by rememberSaveable(key = "check-in-$saver") { mutableStateOf("") }
    var parsing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var fromAi by remember { mutableStateOf(false) }
    val rows = remember { mutableStateListOf<QuickRow>() }
    val amountFormat = remember { DecimalFormat("0.##") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(heading, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (onNothing != null && rows.isEmpty()) TextButton(onClick = onNothing) { Text("Nothing yesterday") }
        }
        if (rows.isEmpty()) {
            QuickEntryInput(
                text = text,
                onTextChange = {
                    text = it
                    error = null
                },
                parsing = parsing,
                error = error,
                onSplit = {
                    parsing = true
                    scope.launch {
                        val result = onParse(text)
                        parsing = false
                        fromAi = result.fromAi
                        if (result.value.isEmpty()) error = "No amounts found. Try \"200 chai, 450 auto\"."
                        rows += result.value.map { QuickRow(it.title, amountFormat.format(it.amount), it.category) }
                    }
                },
            )
        } else {
            QuickEntryReview(rows, fromAi, onRowChange = { i, row -> rows[i] = row }, onRemove = { rows.removeAt(it) })
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                ClayOutlinedButton(onClick = { rows.clear() }) { Text("Back", style = MaterialTheme.typography.labelLarge) }
                ClayButton(
                    onClick = {
                        onSave(rows.map { QuickEntryItem(it.title.trim(), it.amount!!, it.category) })
                        rows.clear()
                        text = ""
                    },
                    enabled = rows.all { it.valid },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (rows.size == 1) "Add 1 expense" else "Add ${rows.size} expenses", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun AllSet(ui: CheckInUi, budgetNote: String?, onClose: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("You're set for today", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            "Today: ${formatCurrency(ui.todayTotal, LocalCurrency.current)}",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
        )
        budgetNote?.let { Text(it, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
        Spacer(Modifier.height(8.dp))
        ClayButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Close", style = MaterialTheme.typography.labelLarge) }
    }
}
