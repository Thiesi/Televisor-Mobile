package de.networkxxiii.fernseher.tv

import android.app.Application
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import de.networkxxiii.fernseher.core.api.ApiException
import de.networkxxiii.fernseher.core.api.ApiPairStart
import de.networkxxiii.fernseher.core.data.AccountState
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.PairOutcome
import de.networkxxiii.fernseher.core.data.SignInProblem
import de.networkxxiii.fernseher.core.data.deviceLabel
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.StationFonts
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import androidx.activity.compose.LocalActivity
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable

/** Where pairing this TV stands. */
sealed interface TvPairing {
    data object Idle : TvPairing
    data object Starting : TvPairing
    /** The code is shown and the TV asks the server every few seconds whether it was confirmed. */
    data class Showing(val pairing: ApiPairStart) : TvPairing
    data class Problem(val text: Int, val detail: String? = null) : TvPairing
}

/**
 * The TV's sign-in by pairing (M6.3): a code from Televisor, confirmed while signed in on the website
 * (typed, or opened from the QR code); the TV then collects its own app token.
 */
class TvAccountViewModel(app: Application) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)
    val state: StateFlow<AccountState> = data.account.state

    private val _pairing = MutableStateFlow<TvPairing>(TvPairing.Idle)
    val pairing: StateFlow<TvPairing> = _pairing.asStateFlow()

    private var job: Job? = null

    fun start(language: String) {
        job?.cancel()
        job = viewModelScope.launch {
            _pairing.value = TvPairing.Starting
            val pairing = try {
                data.account.pairStart(deviceLabel(), language)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                _pairing.value = TvPairing.Problem(if (e.status == 429) R.string.tv_pair_busy else R.string.tv_pair_failed)
                return@launch
            } catch (_: IOException) {
                _pairing.value = TvPairing.Problem(R.string.tv_pair_offline)
                return@launch
            } catch (_: Exception) {
                _pairing.value = TvPairing.Problem(R.string.tv_pair_failed)
                return@launch
            }
            _pairing.value = TvPairing.Showing(pairing)
            // The server asks for its interval between polls (and refuses faster ones). It also says when the
            // code has expired; the TV's own clock may be wrong, so it only bounds the polls by their count.
            val every = Duration.ofSeconds(pairing.interval.coerceAtLeast(1).toLong())
            val most = MAX_PAIRING.toMillis() / every.toMillis() + 1
            for (i in 0 until most) {
                delay(every.toMillis())
                // A poll under way finishes even if the pairing is left meanwhile: the server hands the
                // token out only once, and it must be kept (or given back), never dropped.
                val outcome = withContext(NonCancellable) { data.account.pairPoll(pairing, language) }
                when (outcome) {
                    PairOutcome.Pending, PairOutcome.Offline -> continue
                    PairOutcome.SignedIn -> {
                        _pairing.value = TvPairing.Idle
                        return@launch
                    }
                    PairOutcome.Declined -> _pairing.value = TvPairing.Problem(R.string.tv_pair_declined)
                    PairOutcome.Expired -> _pairing.value = TvPairing.Problem(R.string.tv_pair_expired)
                    is PairOutcome.Failed -> _pairing.value = when (val p = outcome.problem) {
                        is SignInProblem.Disabled -> TvPairing.Problem(R.string.tv_pair_failed, p.message)
                        is SignInProblem.NoAccess -> TvPairing.Problem(R.string.tv_pair_failed, p.message)
                        else -> TvPairing.Problem(R.string.tv_pair_failed)
                    }
                }
                return@launch
            }
            _pairing.value = TvPairing.Problem(R.string.tv_pair_expired)
        }
    }

    /** Leaves the pairing: no more polls; the code expires by itself on the server. */
    fun cancel() {
        job?.cancel()
        job = null
        _pairing.value = TvPairing.Idle
    }

    fun signOut() = data.signOut()

    private companion object {
        /** Codes are valid for ten minutes; a little longer covers a slow clock on either side. */
        val MAX_PAIRING: Duration = Duration.ofMinutes(11)
    }
}

/** The account in the TV's settings: who is signed in, or signing this TV in by code. */
@Composable
fun TvAccountSection(vm: TvAccountViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val pairing by vm.pairing.collectAsStateWithLifecycle()
    val lang = tvLanguage()
    // Leaving the settings ends a pairing under way; a configuration change (a remote or keyboard
    // connecting) does not, the code may be half typed on the phone.
    val activity = LocalActivity.current
    DisposableEffect(Unit) { onDispose { if (activity?.isChangingConfigurations != true) vm.cancel() } }
    // The focused button goes away as the section changes (signed in, cancelled, a problem): once the
    // person has acted here, focus moves to the section's main button rather than being lost.
    val primary = remember { FocusRequester() }
    var refocus by remember { mutableStateOf(false) }
    LaunchedEffect(state, pairing) { if (refocus) runCatching { primary.requestFocus() } }
    TvSectionHeading(stringResource(R.string.tv_account))
    when (val s = state) {
        is AccountState.SignedIn -> {
            Text(
                stringResource(R.string.tv_account_signed_in, s.name.ifEmpty { s.email }),
                style = MaterialTheme.typography.bodyLarge,
                color = StationColors.Text,
                modifier = Modifier.testTag(TvTags.SIGNED_IN),
            )
            if (s.name.isNotEmpty() && s.email.isNotEmpty()) {
                Text(s.email, style = MaterialTheme.typography.bodyMedium, color = StationColors.TextMuted)
            }
            TvButton(
                stringResource(R.string.tv_account_sign_out),
                onClick = { refocus = true; vm.signOut() },
                modifier = Modifier.focusRequester(primary).testTag(TvTags.SIGN_OUT),
            )
        }
        AccountState.SignedOut -> TvPairingPanel(
            pairing,
            primary,
            onStart = { refocus = true; vm.start(lang) },
            onCancel = { refocus = true; vm.cancel() },
        )
    }
}

@Composable
private fun TvPairingPanel(pairing: TvPairing, primary: FocusRequester, onStart: () -> Unit, onCancel: () -> Unit) {
    when (pairing) {
        TvPairing.Idle -> {
            Text(stringResource(R.string.tv_account_lead), style = MaterialTheme.typography.bodyLarge, color = StationColors.TextMuted, modifier = Modifier.width(720.dp))
            TvButton(stringResource(R.string.tv_account_pair), onClick = onStart, modifier = Modifier.focusRequester(primary).testTag(TvTags.PAIR))
        }
        TvPairing.Starting -> {
            Text(stringResource(R.string.tv_pair_starting), style = MaterialTheme.typography.bodyLarge, color = StationColors.TextMuted)
            // Something to hold the focus while the code is on its way (offline that can take a while).
            TvButton(stringResource(R.string.tv_pair_cancel), onClick = onCancel, modifier = Modifier.focusRequester(primary).testTag(TvTags.PAIR_CANCEL))
        }
        is TvPairing.Showing -> TvPairingCode(pairing.pairing, primary, onCancel)
        is TvPairing.Problem -> {
            Text(
                listOfNotNull(stringResource(pairing.text), pairing.detail).joinToString(" "),
                style = MaterialTheme.typography.bodyLarge,
                color = StationColors.Amber,
                modifier = Modifier.width(720.dp).testTag(TvTags.PAIR_PROBLEM),
            )
            TvButton(stringResource(R.string.tv_pair_again), onClick = onStart, modifier = Modifier.focusRequester(primary).testTag(TvTags.PAIR))
        }
    }
}

/** The code as two groups of four ("47DS-T7V5"), as the website shows it to compare. */
fun pairingCode(code: String): String = if (code.length == 8) code.substring(0, 4) + "-" + code.substring(4) else code

@Composable
private fun TvPairingCode(pairing: ApiPairStart, cancel: FocusRequester, onCancel: () -> Unit) {
    val shown = pairingCode(pairing.code)
    // The page to open, without the code: "televisor.networkxxiii.de/pair".
    val page = pairing.url.substringAfter("://").substringBefore('?')
    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.width(520.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.tv_pair_how, page), style = MaterialTheme.typography.bodyLarge, color = StationColors.Text)
            Text(
                shown,
                style = MaterialTheme.typography.displaySmall.copy(fontFamily = StationFonts.Mono, fontWeight = FontWeight.Normal, fontSize = 48.sp, letterSpacing = 4.sp),
                color = StationColors.Text,
                modifier = Modifier
                    .semantics { contentDescription = shown.toList().joinToString(" ") }
                    .testTag(TvTags.PAIR_CODE),
            )
            Text(stringResource(R.string.tv_pair_until, Formats.hm(pairing.expiresAt)), style = MaterialTheme.typography.bodyMedium, color = StationColors.TextMuted)
            Text(stringResource(R.string.tv_pair_waiting), style = MaterialTheme.typography.bodyMedium, color = StationColors.TextMuted)
            TvButton(stringResource(R.string.tv_pair_cancel), onClick = onCancel, modifier = Modifier.focusRequester(cancel).testTag(TvTags.PAIR_CANCEL))
        }
        QrCode(pairing.url, stringResource(R.string.tv_pair_qr), Modifier.size(200.dp).testTag(TvTags.PAIR_QR))
    }
}

/**
 * A QR code drawn on the device: dark modules on a light field with the quiet zone around (phones'
 * cameras read that way round reliably), in the station's text and background colours.
 */
@Composable
fun QrCode(text: String, description: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { qrMatrix(text) }
    Canvas(modifier.semantics { contentDescription = description }) {
        val quiet = 4
        val cells = matrix.width + 2 * quiet
        val cell = size.minDimension / cells
        drawRect(StationColors.Text, size = Size(cell * cells, cell * cells))
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix[x, y]) {
                drawRect(StationColors.Background, Offset((x + quiet) * cell, (y + quiet) * cell), Size(cell + 0.5f, cell + 0.5f))
            }
        }
    }
}

/** How many modules wide [text]'s QR code is (without the quiet zone). */
fun qrModules(text: String): Int = qrMatrix(text).width

private fun qrMatrix(text: String): BitMatrix = QRCodeWriter().encode(
    text, BarcodeFormat.QR_CODE, 0, 0,
    mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.CHARACTER_SET to "UTF-8"),
)
