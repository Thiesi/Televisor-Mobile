package de.networkxxiii.fernseher.planner

import androidx.compose.ui.platform.LocalContext
import de.networkxxiii.fernseher.core.data.FernseherData
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.Done
import de.networkxxiii.fernseher.core.data.Selection
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

object AccountPageTags {
    const val BACK = "account_page_back"
    const val PROBLEM = "account_page_problem"
    const val SIGNED_OUT = "account_page_signed_out"
    const val RELOAD = "account_page_reload"
}

/** A refused action and what it was about (null: the page). */
data class Refusal(val about: Long?, val no: Done.No)

/**
 * The actions of a page on the account (past plans, kept searches), in the view model's scope so they
 * outlive a turned screen: one at a time per item, and what was refused.
 */
class AccountActions(private val scope: CoroutineScope) {
    private val _refusal = MutableStateFlow<Refusal?>(null)
    val refusal: StateFlow<Refusal?> = _refusal.asStateFlow()

    private val _busy = MutableStateFlow<Set<Long>>(emptySet())

    /** Items with an action under way: their buttons wait. */
    val busy: StateFlow<Set<Long>> = _busy.asStateFlow()

    fun refuse(about: Long?, no: Done.No) {
        _refusal.value = Refusal(about, no)
    }

    fun <T> run(about: Long, call: suspend () -> Done<T>, then: suspend (T) -> Unit = {}) {
        if (about in _busy.value) return
        _busy.value += about
        _refusal.value = null
        scope.launch {
            try {
                when (val done = call()) {
                    is Done.Ok -> then(done.value)
                    is Done.No -> _refusal.value = Refusal(about, done)
                }
            } finally {
                _busy.value -= about
            }
        }
    }
}

/**
 * What a refused action says, in the app's language: the codes of past plans and kept searches have
 * the website's own sentences here (the server writes these in English only).
 */
@Composable
fun Done.No.say(): String = when {
    offline -> stringResource(R.string.library_offline)
    code == "planner_full" -> stringResource(R.string.planner_full, Selection.MAX.toString())
    code == "too_short" -> stringResource(R.string.kept_too_short)
    code == "too_many" -> stringResource(
        R.string.kept_too_many,
        (FernseherData.get(LocalContext.current).keptSearches.latest.value?.maxSearches ?: 20).toString(),
    )
    code == "not_found" -> stringResource(R.string.kept_gone)
    code == "signed_out" -> stringResource(R.string.account_sign_in_needed)
    else -> stringResource(R.string.library_failed)
}

/** The head of a page on top of the planner: ◂ back, the eyebrow "Planner" and the title. */
@Composable
fun PageHead(title: String, onBack: () -> Unit, extra: @Composable ColumnScope.() -> Unit = {}) {
    Column(
        Modifier.padding(start = Spacing.L, end = Spacing.L, top = Spacing.S, bottom = Spacing.M),
        verticalArrangement = Arrangement.spacedBy(Spacing.S),
    ) {
        val back = stringResource(R.string.library_back)
        // "◂ Planner" back as one 48 dp target.
        Row(
            Modifier
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onBack)
                .semantics(mergeDescendants = true) { contentDescription = back }
                .testTag(AccountPageTags.BACK)
                .padding(end = Spacing.S),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.S),
        ) {
            Text("◂", style = MaterialTheme.typography.titleLarge, color = StationColors.Steel)
            Text(stringResource(R.string.tab_planner).uppercaseForUi(), style = MonoSmall, color = StationColors.Steel)
        }
        Text(title.uppercaseForUi(), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        extra()
    }
}
