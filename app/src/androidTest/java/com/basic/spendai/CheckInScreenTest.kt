package com.basic.spendai

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.basic.spendai.ai.AiResult
import com.basic.spendai.ai.QuickEntryItem
import com.basic.spendai.data.AppCurrency
import com.basic.spendai.data.Category
import com.basic.spendai.data.DetectedTransaction
import com.basic.spendai.data.Expense
import com.basic.spendai.ui.checkin.CheckInActions
import com.basic.spendai.ui.checkin.CheckInScreen
import com.basic.spendai.ui.checkin.CheckInUi
import com.basic.spendai.ui.theme.SpendaiTheme
import com.basic.spendai.util.LocalCurrency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The full-screen check-in with made-up data. No database involved. */
@RunWith(AndroidJUnit4::class)
class CheckInScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val calls = mutableListOf<String>()
    private val added = mutableListOf<Pair<QuickEntryItem, Long>>()
    private var duplicate: Expense? = null
    private var ui by mutableStateOf(CheckInUi())
    private var handled by mutableStateOf(false)
    private var finished by mutableStateOf(false)
    private var width by mutableStateOf(411.dp)
    private var fontScale by mutableStateOf(1f)

    private val sms = DetectedTransaction(
        id = 1, smsKey = "k", sender = "JD-DCBANK-S", body = "INR 250 debited to Swiggy", amount = 250.0,
        merchant = "Swiggy", suggestedCategory = Category.Food, timestamp = 0,
    )

    private val actions = CheckInActions(
        onParse = { AiResult(listOf(QuickEntryItem("Lunch", 250.0, Category.Food)), fromAi = false) },
        findDuplicate = { _, _ -> duplicate },
        onAdd = { item, at -> added += item to at },
        onAccept = { d, c -> calls += "accept ${d.id} $c" },
        onDismissSms = { calls += "dismiss ${it.id}" },
        onRename = { _, title, _ -> calls += "rename $title" },
        onHandled = { handled = true },
        onDone = { finished = true },
        onNothingToday = { calls += "nothing today" },
        onNothingYesterday = { calls += "nothing yesterday" },
        onLater = { calls += "later" },
        onReviewAll = { calls += "review" },
        onSettings = { calls += "settings" },
        onClose = { calls += "close" },
    )

    private fun show(state: CheckInUi) {
        ui = state
        composeRule.setContent {
            CompositionLocalProvider(
                LocalCurrency provides AppCurrency.INR,
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
            ) {
                SpendaiTheme {
                    Box(Modifier.width(width).height(600.dp)) {
                        CheckInScreen(ui, emptyMap(), handled, finished, null, actions)
                    }
                }
            }
        }
    }

    private fun tap(text: String) = composeRule.onNodeWithText(text).performClick()

    @Test
    fun emptyDay_offersHonestAndLaterExits_butNotDone() {
        show(CheckInUi())
        composeRule.onNodeWithText("Done").assertDoesNotExist()
        composeRule.onNodeWithText("Yesterday is empty too").assertDoesNotExist()
        tap("I spent nothing today")
        tap("Later (about 15 min)")
        tap("Change or turn off")
        assertEquals(listOf("nothing today", "later", "settings"), calls)
    }

    @Test
    fun laterRunsOut_andIsHonestNearMidnight() {
        show(CheckInUi(laterLeft = 0))
        composeRule.onNodeWithText("Later (about 15 min)").assertDoesNotExist()
        ui = CheckInUi(laterComesBack = false)
        composeRule.onNodeWithText("Later (about 15 min)").assertDoesNotExist()
        composeRule.onNodeWithText("Not today").assertIsDisplayed()
    }

    @Test
    fun typingASpend_savesItAndOffersDone() {
        show(CheckInUi())
        composeRule.onNode(hasSetTextAction()).performTextInput("lunch 250")
        composeRule.onNodeWithText("Split into expenses").performScrollTo().performClick()
        composeRule.onNodeWithText("Add 1 expense").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { handled }
        assertEquals("Lunch", added.single().first.title)
        assertTrue("saved now, not at another time", System.currentTimeMillis() - added.single().second < 60_000)
        ui = CheckInUi(todayCount = 1, todayTotal = 250.0)
        composeRule.runOnIdle { finished = true }
        composeRule.onNodeWithText("Today: ₹250.00").assertIsDisplayed()
        tap("Close")
        assertEquals(listOf("close"), calls)
    }

    @Test
    fun yesterdaysSpend_isSavedOnYesterday() {
        show(CheckInUi(todayCount = 1, todayTotal = 80.0, offerYesterday = true, yesterday = 12345))
        composeRule.onNodeWithText("Nothing yesterday").performScrollTo().performClick()
        assertEquals(listOf("nothing yesterday"), calls)
        composeRule.onAllNodes(hasSetTextAction())[1].performScrollTo().performTextInput("lunch 250")
        // This box is low on the screen: the keyboard sliding in would cover the button mid-tap.
        androidx.test.espresso.Espresso.closeSoftKeyboard()
        composeRule.onAllNodes(androidx.compose.ui.test.hasText("Split into expenses"))[1].performScrollTo().performClick()
        composeRule.onNodeWithText("Add 1 expense").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { added.isNotEmpty() }
        assertEquals(12345L, added.single().second)
    }

    @Test
    fun aLikelyDuplicate_isAskedAboutFirst() {
        duplicate = Expense(title = "Lunch", amount = 250.0, category = Category.Food)
        show(CheckInUi())
        composeRule.onNode(hasSetTextAction()).performTextInput("lunch 250")
        composeRule.onNodeWithText("Split into expenses").performScrollTo().performClick()
        composeRule.onNodeWithText("Add 1 expense").performScrollTo().performClick()
        composeRule.onNodeWithText("Looks like a duplicate").assertExists()
        assertTrue(added.isEmpty())
        tap("Add anyway")
        assertEquals(1, added.size)
    }

    @Test
    fun aWaitingSmsFromToday_mustBeAnsweredNotDenied() {
        show(CheckInUi(recentSms = listOf(sms), pendingCount = 27, smsFromToday = true))
        composeRule.onNodeWithText("I spent nothing today").assertDoesNotExist()
        composeRule.onNodeWithText("Review all 27 in the app").performScrollTo().performClick()
        composeRule.onNodeWithText("Add").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { handled }
        assertEquals(listOf("review", "accept 1 Food"), calls)
        composeRule.onNodeWithText("Done").assertIsDisplayed()
    }

    @Test
    fun dismissingOffersDoneOnlyAfterTheLastSms() {
        show(CheckInUi(recentSms = listOf(sms, sms.copy(id = 2)), pendingCount = 2, smsFromToday = true))
        composeRule.onAllNodes(androidx.compose.ui.test.hasText("Dismiss")).onFirst().performScrollTo().performClick()
        composeRule.onNodeWithText("Done").assertDoesNotExist()
        ui = CheckInUi(recentSms = listOf(sms.copy(id = 2)), pendingCount = 1, smsFromToday = true)
        composeRule.onNodeWithText("Dismiss").performScrollTo().performClick()
        composeRule.onNodeWithText("Done").assertIsDisplayed()
    }

    @Test
    fun exitsStayOnScreen_onSmallPhonesAndLargeText() {
        show(CheckInUi(recentSms = List(5) { sms.copy(id = it.toLong()) }, pendingCount = 5, offerYesterday = true))
        for (w in listOf(320.dp, 411.dp)) for (scale in listOf(1f, 1.5f)) {
            width = w
            fontScale = scale
            composeRule.waitForIdle()
            for (exit in listOf("I spent nothing today", "Later (about 15 min)", "Change or turn off")) {
                composeRule.onNodeWithText(exit).assertIsDisplayed()
            }
            composeRule.onAllNodes(hasSetTextAction()).onFirst().performScrollTo().assertIsDisplayed()
        }
    }
}
