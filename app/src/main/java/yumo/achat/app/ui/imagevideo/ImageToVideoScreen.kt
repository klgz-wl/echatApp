package yumo.achat.app.ui.imagevideo

import yumo.achat.app.ui.theme.AchatSurface
import yumo.achat.app.ui.live.*
import yumo.achat.core.live.*

import android.app.Activity
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.platform.testTag
import android.provider.MediaStore
import android.view.inputmethod.InputMethodManager
import android.view.WindowManager
import android.widget.Toast
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.CachePolicy
import coil.request.ImageRequest
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import java.net.URI
import org.json.JSONArray
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collectLatest
import yumo.achat.app.R
import yumo.achat.app.BuildConfig
import yumo.achat.app.analytics.AchatAnalyticsRuntime
import yumo.achat.app.analytics.GenerationAnalytics
import yumo.achat.app.analytics.GenerationAnalyticsContext
import yumo.achat.core.backend.AchatRepository
import yumo.achat.core.backend.AuthSession
import yumo.achat.core.backend.SignedOutException
import yumo.achat.core.backend.UserProfile
import yumo.achat.core.backend.StoreProduct
import yumo.achat.core.backend.StoreCatalog
import yumo.achat.core.backend.StoreUserInfo
import yumo.achat.core.backend.TemplateLoadResult
import yumo.achat.core.backend.VisualGenerationTask
import yumo.achat.core.backend.VisualTemplate
import yumo.achat.core.backend.WalletTransaction
import yumo.achat.core.backend.hasMore
import yumo.achat.app.ui.components.TransientMessage
import yumo.achat.app.ui.components.TransientMessageHost
import yumo.achat.app.ui.components.TransientMessageTone
import yumo.achat.app.ui.error.diagnosticMessage
import yumo.achat.app.ui.error.diagnosticString
import yumo.achat.app.ui.login.LoginScreen
import yumo.achat.app.ui.login.DeleteAccountDialog
import yumo.achat.app.ui.login.AuthViewModel
import yumo.achat.app.ui.report.MediaReportIconButton
import yumo.achat.app.ui.report.MediaReportSheet
import yumo.achat.app.ui.theme.AchatCyan
import yumo.achat.app.ui.theme.AchatDeepNavy
import yumo.achat.app.ui.theme.AchatMuted
import yumo.achat.app.ui.theme.AchatPink
import yumo.achat.app.ui.theme.AchatTheme

internal enum class ImageToVideoDestination {
    Templates,
    UploadPhoto,
    MyTasks,
    Feedback,
    EditName,
    Subscription,
    ShortDramaPlayer,
}

internal data class BottomNavigationRoute(
    val selectedNavigation: Int,
    val destination: ImageToVideoDestination,
)

internal fun routeFromBottomNavigation(navigationIndex: Int): BottomNavigationRoute {
    require(navigationIndex in 0..6) { "Unsupported bottom navigation index: $navigationIndex" }
    return BottomNavigationRoute(
        selectedNavigation = navigationIndex,
        destination = ImageToVideoDestination.Templates,
    )
}

internal fun routeFromBalanceBadgeClick(): BottomNavigationRoute = routeFromBottomNavigation(2)

internal fun balanceTopUpEntrySource(
    selectedNavigation: Int,
    destination: ImageToVideoDestination = ImageToVideoDestination.Templates,
): String = if (destination == ImageToVideoDestination.UploadPhoto) "generation" else when (selectedNavigation) {
    0, 5 -> "video_balance"
    1 -> "image_balance"
    3 -> "profile_purchase"
    else -> "main"
}

internal fun generationRechargeBusinessSource(modality:String?):String? = when(modality) { "video" -> "video"; "image" -> "image"; else -> null }

internal fun insufficientBalanceTopUpEntrySource(): String = "generation"

internal fun topUpReturnTargetForManualEntry(): BottomNavigationRoute? = null

internal fun topUpReturnTargetForInsufficientBalance(
    selectedNavigation: Int,
    destination: ImageToVideoDestination,
): BottomNavigationRoute = BottomNavigationRoute(
    selectedNavigation = selectedNavigation,
    destination = destination,
)

internal fun restoreTopUpReturnRoute(navigation: Int, destination: String?): BottomNavigationRoute? {
    if (navigation !in 0..6 || destination == null) return null
    val target=runCatching {ImageToVideoDestination.valueOf(destination)}.getOrNull() ?: return null
    return BottomNavigationRoute(navigation,target)
}

internal fun balancePurchaseReturnTarget(navigation: Int, destination: ImageToVideoDestination): BottomNavigationRoute? =
    if (navigation==2) null else BottomNavigationRoute(navigation,destination)

internal fun shouldHandleTopUpBack(destination: ImageToVideoDestination, navigation: Int, returnTarget: BottomNavigationRoute?): Boolean =
    destination==ImageToVideoDestination.Templates && navigation==2 && returnTarget!=null

internal suspend fun completeTopUpSuccess(refreshBalance: suspend () -> Boolean, returnToSource: () -> Unit) {
    returnToSource()
    refreshBalance()
}

internal fun routeAfterTopUpSuccess(returnTarget: BottomNavigationRoute?): BottomNavigationRoute? = returnTarget

internal fun routeAfterGenerationTaskCreated(selectedNavigation: Int): BottomNavigationRoute =
    BottomNavigationRoute(
        selectedNavigation = selectedNavigation,
        destination = ImageToVideoDestination.MyTasks,
    )

internal fun bottomNavigationAnalyticsName(navigationIndex: Int): String = when (navigationIndex) {
    0 -> "home"
    4 -> "short"
    5 -> "video"
    1 -> "image"
    6 -> "live"
    2 -> "purchase"
    3 -> "profile"
    else -> "unknown"
}

internal fun shouldRefreshTopUp(currentNavigation: Int, selectedNavigation: Int): Boolean =
    currentNavigation == 2 && selectedNavigation == 2

internal fun balanceAfterGenerationTaskCreated(currentBalance: Int, diamondCost: Int): Int =
    (currentBalance - diamondCost.coerceAtLeast(0)).coerceAtLeast(0)

internal fun shouldRefreshBalanceForTaskStatus(status: String): Boolean =
    status == "succeeded" || status == "failed"

internal enum class TemplateSection {
    Video,
    Image,
}

internal fun templateSortBy(section: TemplateSection): String =
    if (section == TemplateSection.Video) "hot" else "latest"

internal fun shouldShowTemplateBackendStatus(
    isLoading: Boolean,
    errorMessage: String?,
    hasSelectedTemplate: Boolean,
): Boolean = isLoading || errorMessage != null || !hasSelectedTemplate

internal enum class TemplateRetryAction {
    Startup,
    Section,
}

internal data class AchatBackendUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val profileName: String = "Quiet wanderer",
    val profileId: String = "",
    val profileAvatarUrl: String? = null,
    val isNewProfile: Boolean? = null,
    val isVip: Boolean? = null,
    val diamondBalance: Int = 0,
    val videoTemplates: List<VisualTemplate> = emptyList(),
    val imageTemplates: List<VisualTemplate> = emptyList(),
    val videoTemplatesLoading: Boolean = true,
    val imageTemplatesLoading: Boolean = true,
    val videoTemplateErrorMessage: String? = null,
    val imageTemplateErrorMessage: String? = null,
    val videoTemplatePage: Int = 1,
    val imageTemplatePage: Int = 1,
    val videoTemplatesHasMore: Boolean = false,
    val imageTemplatesHasMore: Boolean = false,
    val videoPaginationLoading: Boolean = false,
    val imagePaginationLoading: Boolean = false,
    val videoPaginationErrorMessage: String? = null,
    val imagePaginationErrorMessage: String? = null,
    val diamondBalanceKnown: Boolean = false,
)

internal fun AchatBackendUiState.liveAvailableBalance(): Long? = diamondBalance.toLong().takeIf { diamondBalanceKnown }

internal fun AchatBackendUiState.withTemplateLoadStarted(section:TemplateSection,append:Boolean=false):AchatBackendUiState = when(section) {
    TemplateSection.Video -> if (append) {
        copy(videoPaginationLoading = true, videoPaginationErrorMessage = null)
    } else copy(
        videoTemplatesLoading = true,
        videoTemplateErrorMessage = null,
        videoPaginationLoading = false,
        videoPaginationErrorMessage = null,
    )
    TemplateSection.Image -> if (append) {
        copy(imagePaginationLoading = true, imagePaginationErrorMessage = null)
    } else copy(
        imageTemplatesLoading = true,
        imageTemplateErrorMessage = null,
        imagePaginationLoading = false,
        imagePaginationErrorMessage = null,
    )
}

internal fun AchatBackendUiState.withTemplateLoadResult(
    modality: String,
    result: TemplateLoadResult,
    append: Boolean = false,
): AchatBackendUiState = when (modality) {
    "video" -> copy(
        videoTemplates = if (result.errorMessage == null) {
            if (append) (videoTemplates + result.templates).distinctBy(VisualTemplate::id) else result.templates
        } else videoTemplates,
        videoTemplatesLoading = if (append) videoTemplatesLoading else false,
        videoTemplateErrorMessage = if (append) videoTemplateErrorMessage else result.errorMessage,
        videoTemplatePage = if (result.errorMessage == null) result.page else videoTemplatePage,
        videoTemplatesHasMore = if (result.errorMessage == null) result.page.toLong() * result.pageSize < result.total else videoTemplatesHasMore,
        videoPaginationLoading = false,
        videoPaginationErrorMessage = if (append) result.errorMessage else null,
    )
    "image" -> copy(
        imageTemplates = if (result.errorMessage == null) {
            if (append) (imageTemplates + result.templates).distinctBy(VisualTemplate::id) else result.templates
        } else imageTemplates,
        imageTemplatesLoading = if (append) imageTemplatesLoading else false,
        imageTemplateErrorMessage = if (append) imageTemplateErrorMessage else result.errorMessage,
        imageTemplatePage = if (result.errorMessage == null) result.page else imageTemplatePage,
        imageTemplatesHasMore = if (result.errorMessage == null) result.page.toLong() * result.pageSize < result.total else imageTemplatesHasMore,
        imagePaginationLoading = false,
        imagePaginationErrorMessage = if (append) result.errorMessage else null,
    )
    else -> error("Unsupported template modality")
}

internal fun AchatBackendUiState.withLoadedProfile(
    profile: yumo.achat.core.backend.UserProfile?,
    fallbackId: String,
    preserveCurrent: Boolean,
): AchatBackendUiState = if (preserveCurrent) {
    copy(isNewProfile = isNewProfile ?: profile?.isNew)
} else {
    copy(
        profileName = profile?.displayName ?: profileName,
        profileId = profile?.id ?: fallbackId,
        profileAvatarUrl = profile?.largeAvatarUrl ?: profile?.avatarUrl,
        isNewProfile = profile?.isNew ?: isNewProfile,
    )
}

internal fun shouldShowLocalTemplateFallback(
    @Suppress("UNUSED_PARAMETER") templates: List<VisualTemplate>,
    @Suppress("UNUSED_PARAMETER") isLoading: Boolean,
    @Suppress("UNUSED_PARAMETER") errorMessage: String?,
): Boolean = false

internal fun templateRetryAction(state: AchatBackendUiState, section: TemplateSection): TemplateRetryAction {
    val sectionHasNoLiveData = when (section) {
        TemplateSection.Video -> state.videoTemplates.isEmpty()
        TemplateSection.Image -> state.imageTemplates.isEmpty()
    }
    return if (state.errorMessage != null && sectionHasNoLiveData) TemplateRetryAction.Startup else TemplateRetryAction.Section
}

internal fun visibleTemplatePrice(template: VisualTemplate?): Int? = template?.displayPrice

internal fun shouldAnimateLiveTemplatePlaceholder(isLoading: Boolean): Boolean = isLoading

internal fun shouldAutoLoadNextTemplatePage(
    hasItems: Boolean,
    atLastItem: Boolean,
    hasMore: Boolean,
    loading: Boolean,
    errorMessage: String?,
): Boolean = hasItems && atLastItem && hasMore && !loading && errorMessage == null

internal fun simulatedFeedbackAcknowledgement(): String = "Thanks for your feedback"

internal fun canSubmitSimulatedFeedback(text: String, hasAttachment: Boolean): Boolean =
    text.isNotBlank() || hasAttachment

internal fun feedbackAttachmentCount(cameraCount: Int, libraryCount: Int): Int =
    cameraCount.coerceAtLeast(0) + libraryCount.coerceAtLeast(0)

internal fun shouldShowFeedbackAttachmentPreview(attachmentCount: Int): Boolean = attachmentCount > 0

internal fun feedbackAttachmentPreviewHeightDp(): Int = 160

internal fun feedbackAttachmentPreviewContentScale(): ContentScale = ContentScale.Fit

internal data class TopUpUiState(
    val isLoading: Boolean = false,
    val catalog: StoreCatalog? = null,
    val transactions: List<WalletTransaction> = emptyList(),
    val errorMessage: String? = null,
    val diamondBalance: Int = 0,
)

internal data class CurrencyBalanceSnapshot(
    val backendState: AchatBackendUiState,
    val topUpState: TopUpUiState,
)

internal fun applyCurrencyBalanceSnapshot(
    backendState: AchatBackendUiState,
    topUpState: TopUpUiState,
    diamondBalance: Int,
    balanceKnown: Boolean = true,
): CurrencyBalanceSnapshot = CurrencyBalanceSnapshot(
    backendState = backendState.copy(diamondBalance = diamondBalance, diamondBalanceKnown = balanceKnown),
    topUpState = topUpState.copy(diamondBalance = diamondBalance),
)

/** Product metadata may finish loading after recharge; its older wallet must not become current. */
internal fun applyCurrencyBalanceSnapshotIfCurrent(
    responseSerial:Long,
    latestSerial:Long,
    backendState:AchatBackendUiState,
    topUpState:TopUpUiState,
    diamondBalance:Int,
    balanceKnown:Boolean=true,
):CurrencyBalanceSnapshot = if(shouldApplyCurrencySnapshot(responseSerial,latestSerial))
    applyCurrencyBalanceSnapshot(backendState,topUpState,diamondBalance,balanceKnown)
else CurrencyBalanceSnapshot(backendState,topUpState.copy(diamondBalance=backendState.diamondBalance))

internal fun topUpHeaderDiamondBalance(
    backendState: AchatBackendUiState,
    topUpState: TopUpUiState,
): Int = topUpState.diamondBalance

internal sealed interface TopUpPurchaseState {
    data object Idle : TopUpPurchaseState
    data class Preparing(val productId: String) : TopUpPurchaseState
    data class OfficialReady(
        val record: yumo.achat.core.payment.PaymentRecord,
    ) : TopUpPurchaseState {
        val productId: String get() = record.productId
        val orderId: String get() = record.orderId.orEmpty()
        val channelCode: String get() = record.initialized?.channelCode.orEmpty()
        val sdkProductId: String get() = record.initialized?.sdkParams?.productId.orEmpty()
    }
    data class ThirdPartyReady(
        val record: yumo.achat.core.payment.PaymentRecord,
    ) : TopUpPurchaseState {
        val productId: String get() = record.productId
        val orderId: String get() = record.orderId.orEmpty()
        val channelCode: String get() = record.initialized?.channelCode.orEmpty()
        val openMode: String get() = record.initialized?.openMode.orEmpty()
        val paymentUrl: String get() = record.initialized?.paymentUrl.orEmpty()
    }
    data class Error(
        val productId: String,
        val message: String,
        val messageRes: Int? = null,
    ) : TopUpPurchaseState
}

internal data class SelectedGenerationTemplate(
    val templateId: String,
    val modality: String,
    val quality: String,
    val title: String,
    val previewMedia: TemplatePreviewMedia,
    val durationSeconds: Int,
    val categoryId: String,
    val source: String,
    val quotedDiamondCost: Int,
    val vip: Boolean = false,
    val catalogContext: yumo.achat.core.backend.HomeCatalogContext? = null,
)

private fun SelectedGenerationTemplate.analyticsContext() = GenerationAnalyticsContext(
    templateId = templateId,
    categoryId = categoryId,
    modality = modality,
    source = source,
    quality = quality,
    quotedDiamondCost = quotedDiamondCost,
    vip = vip,
)

internal data class CreditPack(
    val id: String,
    val credits: Int,
    val description: String,
    val price: String,
    val originalPrice: String?,
    val tier: Int,
    val accentColor: Color,
    val bonus: Int? = null,
    val badgeText: String? = null,
    val iconUrl: String? = null,
    val badgeTextRes: Int? = null,
) {
    val tierLabel: String
        get() = "TIER // ${tier.toString().padStart(2, '0')}"
}

internal fun creditPackHeightDp(selected: Boolean): Int = if (selected) 164 else 126

private val creditPackValidityCopyPattern = Regex("""\bvalid\s+for\b""", RegexOption.IGNORE_CASE)

internal fun StoreProduct.creditPackValidityDescription(): String {
    val trimmedDescription = description.trim()
    return trimmedDescription.takeIf { creditPackValidityCopyPattern.containsMatchIn(it) }.orEmpty()
}

internal fun StoreProduct.toCreditPackPresentation(
    userInfo: StoreUserInfo?,
    displayIndex: Int,
    locale: Locale = Locale.getDefault(),
): CreditPack {
    val firstBuyEligible = isFirstBuyEligible(userInfo)
    val effectivePrice = requireNotNull(effectiveCatalogPrice(userInfo)) { "Missing displayable catalog price" }
    val comparisonPrice = originalPrice?.takeIf { it > effectivePrice }
    val totalBonus = if (firstBuyEligible) firstBuyBonusValue else bonusValue
    val accents = listOf(AchatCyan, AchatPink, Color(0xFF7D55E9), AchatCyan, Color.White)
    return CreditPack(
        id = id,
        credits = value,
        description = creditPackValidityDescription(),
        price = formatStoreMoney(effectivePrice, currency, locale),
        originalPrice = comparisonPrice?.let { formatStoreMoney(it, currency, locale) },
        tier = displayIndex + 1,
        accentColor = accents[displayIndex % accents.size],
        bonus = totalBonus.takeIf { it > 0 },
        badgeText = tags.takeIf { it.isNotBlank() },
        iconUrl = icon.takeIf { it.isNotBlank() },
    )
}

internal fun formatStoreMoney(amount: BigDecimal, currencyCode: String, locale: Locale): String {
    val formatter = NumberFormat.getCurrencyInstance(locale)
    val currency = runCatching { Currency.getInstance(currencyCode) }.getOrNull()
        ?: return "${currencyCode.ifBlank { "?" }} ${amount.setScale(2, java.math.RoundingMode.HALF_UP)}"
    formatter.currency = currency
    val fractionDigits = currency.defaultFractionDigits.coerceAtLeast(0)
    formatter.minimumFractionDigits = fractionDigits
    formatter.maximumFractionDigits = fractionDigits
    formatter.roundingMode = java.math.RoundingMode.HALF_UP
    return formatter.format(amount)
}

@Composable
fun ImageToVideoScreen(
    modifier: Modifier = Modifier,
    onAuthFlowStart: () -> Unit = {},
    onSignedOut: () -> Unit = {},
    onSessionRestored: () -> Unit = {},
) {
    val localContext = LocalContext.current
    val context = localContext.applicationContext
    val authViewModel: AuthViewModel = viewModel()
    val repository = authViewModel.repository
    val attributionRuntime = authViewModel.attribution
    var startup by remember { mutableStateOf<Pair<AuthSession, UserProfile>?>(null) }
    var startupError by remember { mutableStateOf<String?>(null) }
    var startupRetry by remember { mutableIntStateOf(0) }
    var loginRequired by remember { mutableStateOf(false) }
    var loginSubmitting by remember { mutableStateOf(false) }
    var loginError by remember { mutableStateOf<String?>(null) }
    val loginScope = rememberCoroutineScope()
    val sessionInvalidated by authViewModel.sessionInvalidated.collectAsState()
    LaunchedEffect(sessionInvalidated) {
        if (sessionInvalidated) {
            authViewModel.onSignedOut()
            startup = null
            loginRequired = true
            loginError = null
            onSignedOut()
        }
    }
    var automaticSessionRestarts by remember { mutableIntStateOf(0) }
    LaunchedEffect(repository, startupRetry) {
        if (startup != null || loginRequired) return@LaunchedEffect
        startupError = null
        try {
            val restored = authViewModel.authenticateStartup(onSessionRestored)
            if (restored == null) {
                loginRequired = true
            } else {
                startup = restored
            }
        } catch (_: SignedOutException) {
            authViewModel.onSignedOut()
            loginRequired = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            startupError = context.getString(R.string.startup_unavailable)
        }
    }
    fun submitLogin(account: String? = null, password: String? = null) {
        if (loginSubmitting) return
        loginSubmitting = true
        loginError = null
        loginScope.launch {
            try {
                val result = if (account == null) authViewModel.loginAnonymously(onAuthFlowStart)
                    else authViewModel.register(account, requireNotNull(password), onAuthFlowStart)
                startup = result
                loginRequired = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (authViewModel.hasAuthenticatedSession) {
                    loginRequired = false
                    startupError = context.getString(R.string.startup_unavailable)
                } else {
                    authViewModel.pauseForLoginChoice()
                    loginError = context.getString(R.string.login_failed)
                }
            } finally {
                loginSubmitting = false
            }
        }
    }
    val ready = startup
    LaunchedEffect(attributionRuntime, ready?.first?.epoch) {
        if (ready == null || attributionRuntime == null) return@LaunchedEffect
        attributionRuntime.homeGateRevision.collectLatest {
            val currentEpoch = attributionRuntime.currentSessionEpoch()
            if (currentEpoch != null && currentEpoch != ready.first.epoch) {
                startup = null
                startupError = context.getString(R.string.startup_unavailable)
                if (automaticSessionRestarts == 0) {
                    automaticSessionRestarts += 1
                    startupRetry += 1
                }
            }
        }
    }
    if (ready == null) {
        if (loginRequired) {
            LoginScreen(
                submitting = loginSubmitting,
                serverError = loginError,
                onDeviceLogin = { submitLogin() },
                onAccountLogin = { account, password -> submitLogin(account, password) },
                onNavigate = { loginError = null },
            )
        } else {
            StartupSplash(error = startupError, onRetry = { startupRetry += 1 }, modifier = modifier)
        }
        return
    }
    key(ready.first.userId, ready.first.epoch) {
        ImageToVideoHomeScreen(
            repository = repository,
            authViewModel = authViewModel,
            startupSession = ready.first,
            startupProfile = ready.second,
            onSignedOut = {
                startup = null
                authViewModel.pauseForLoginChoice()
                loginRequired = true
                loginError = null
                onSignedOut()
            },
            modifier = modifier,
        )
    }
}

@Composable
private fun StartupSplash(error: String?, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(AchatDeepNavy), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (error == null) CircularProgressIndicator(color = AchatCyan)
            else {
                Text(error, color = Color.White)
                Text(stringResource(R.string.template_feed_retry), color = AchatCyan, modifier = Modifier.clickable(onClick = onRetry))
            }
        }
    }
}

@Composable
internal fun AttributionProfileRetry(required: Boolean, onRetry: () -> Unit) {
    if (!required) return
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.startup_unavailable), color = Color.White,
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        TextButton(onClick = onRetry) {
            Text(stringResource(R.string.template_feed_retry), color = AchatCyan)
        }
    }
}

@Composable
private fun ImageToVideoHomeScreen(
    repository: AchatRepository,
    authViewModel: AuthViewModel,
    startupSession: AuthSession,
    startupProfile: UserProfile,
    onSignedOut: () -> Unit,
    modifier: Modifier,
) {
    val localContext = LocalContext.current
    val context = localContext.applicationContext
    val localTaskStore = remember(context, startupSession.userId) { LocalGenerationTaskStore(context, startupSession.userId) }
    val analytics = remember(context) { AchatAnalyticsRuntime.get(context) }
    val attributionRuntime = authViewModel.attribution
    val homeGateRevision by attributionRuntime?.homeGateRevision?.collectAsState()
        ?: remember { mutableStateOf(0L) }
    val shortMenuEnabled=authViewModel.shortMenuAccess.isB
    val menuLifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(menuLifecycle,authViewModel) {
        fun update()=authViewModel.shortMenuAccess.setForeground(menuLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        val observer=LifecycleEventObserver {_,_->update()}
        menuLifecycle.addObserver(observer);update()
        onDispose {menuLifecycle.removeObserver(observer);authViewModel.shortMenuAccess.setForeground(false)}
    }
    val screenScope = rememberCoroutineScope()
    var accountActionBusy by remember { mutableStateOf(false) }
    var accountActionError by remember { mutableStateOf<String?>(null) }
    var deleteDialogOpen by remember { mutableStateOf(false) }
    fun performAccountAction(delete: Boolean) {
        if (accountActionBusy) return
        accountActionBusy = true
        accountActionError = null
        screenScope.launch {
            try {
                authViewModel.logout(delete, onDeleted = localTaskStore::clear)
                analytics.identify(null)
                onSignedOut()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                accountActionError = context.diagnosticMessage(context.getString(
                    if (delete) R.string.account_delete_failed else R.string.account_logout_failed,
                ), businessOperationDiagnostic(error, if (delete) "E-703" else "E-702"))
            } finally {
                accountActionBusy = false
            }
        }
    }
    var currentTemplate by rememberSaveable { mutableIntStateOf(1) }
    var selectedNavigation by rememberSaveable { mutableIntStateOf(0) }
    var homeHasBeenOpened by rememberSaveable { mutableStateOf(selectedNavigation == 0) }
    val renderedNavigation=if(selectedNavigation==6 && !authViewModel.shortMenuAccess.isB) 0 else resolvedBottomNavigationIndex(selectedNavigation,shortMenuEnabled)
    var selectedDramaId by rememberSaveable(startupSession.userId, startupSession.epoch, homeGateRevision) { mutableStateOf<String?>(null) }
    var selectedDramaEpisodeId by rememberSaveable(startupSession.userId, startupSession.epoch, homeGateRevision) { mutableStateOf<String?>(null) }
    var showLiveHistory by remember(startupSession.userId, startupSession.epoch) { mutableStateOf(false) }
    var showWalletRecords by remember { mutableStateOf(false) }
    var lastLiveSource by rememberSaveable(startupSession.userId, startupSession.epoch) { mutableStateOf("home") }
    var liveEntrySource by rememberSaveable(startupSession.userId, startupSession.epoch) { mutableStateOf("home") }
    val liveAnalytics = remember(startupSession.userId, startupSession.epoch) {
        LiveAnalytics(analytics, { startupSession.userId }, {
            !repository.sessionInvalidated.value && (attributionRuntime == null || attributionRuntime.currentSessionEpoch() == startupSession.epoch)
        }, knownWallet = { yumo.achat.app.analytics.SpreadsheetIdentity.get(localContext).knownWallet(startupSession.userId,startupSession.epoch) })
    }
    var dramaHistorySource by rememberSaveable(startupSession.userId, startupSession.epoch) { mutableStateOf("short") }
    var showDramaHistory by rememberSaveable(startupSession.userId, startupSession.epoch, homeGateRevision) { mutableStateOf(false) }
    var dramaNavigationSerial by rememberSaveable(startupSession.userId, startupSession.epoch, homeGateRevision) { mutableStateOf(0L) }
    val dramaSaveableState=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val creationsSaveableState=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var subscriptionReturnDestination by rememberSaveable { mutableStateOf(ImageToVideoDestination.Templates) }
    val dramaViewModel: ShortDramaPlayerViewModel = viewModel()
    val homeFeedViewModel: HomeFeedViewModel = viewModel()
    val liveViewModel: LiveFeatureViewModel = viewModel()
    val liveMenuEnabled = authViewModel.shortMenuAccess.isB
    var liveSheetId by remember(startupSession.userId, startupSession.epoch) { mutableStateOf<String?>(null) }
    var externalCheckoutActive by remember(startupSession.userId, startupSession.epoch) { mutableStateOf(false) }
    var liveSheetOrderKey by remember { mutableStateOf<String?>(null) }
    var liveSheetRefresh by remember { mutableIntStateOf(0) }
    val dramaOwnerKey = "${startupSession.userId}:${startupSession.epoch}:$homeGateRevision"
    fun createDramaAnalytics() = DramaAnalytics(analytics) { startupSession.userId }.withWallet(
        knownWallet = { yumo.achat.app.analytics.SpreadsheetIdentity.get(localContext).knownWallet(startupSession.userId,startupSession.epoch) },
        invalidateWallet = {
            val identity=yumo.achat.app.analytics.SpreadsheetIdentity.get(localContext)
            if(identity.walletRevision(startupSession.userId,startupSession.epoch)!=null) {
                identity.invalidateWallet(startupSession.userId,startupSession.epoch)
                dramaViewModel.walletInvalidated(dramaOwnerKey)
            }
        },
    ).withOwner {
        !repository.sessionInvalidated.value && (attributionRuntime == null || attributionRuntime.currentSessionEpoch() == startupSession.epoch)
    }
    val dramaAnalytics = rememberSaveable(dramaOwnerKey, saver = androidx.compose.runtime.saveable.listSaver(
        save = { listOf(it.entrySource, it.dramaId.orEmpty(), it.episodeId.orEmpty(), it.source.orEmpty()) },
        restore = { saved -> createDramaAnalytics().apply {
            entrySource = saved[0]; dramaId = saved[1].takeIf(String::isNotBlank); episodeId = saved[2].takeIf(String::isNotBlank); source = saved.getOrNull(3)?.takeIf(String::isNotBlank)
        } },
    )) { createDramaAnalytics() }
    DisposableEffect(dramaOwnerKey) {
        onDispose {
            if ((localContext as? Activity)?.isChangingConfigurations != true) {
                dramaViewModel.releaseOwner(dramaOwnerKey)
                homeFeedViewModel.releaseOwner(dramaOwnerKey)
            }
        }
    }
    var settingsReturnNavigation by rememberSaveable { mutableIntStateOf(0) }
    var backendState by remember(startupSession.userId, startupSession.epoch) { mutableStateOf(AchatBackendUiState()) }
    var startupReloadSerial by remember { mutableIntStateOf(0) }
    var videoTemplateRequestSerial by remember { mutableStateOf(0L) }
    var imageTemplateRequestSerial by remember { mutableStateOf(0L) }
    val templateRequestJobs = remember { arrayOfNulls<Job>(2) }
    DisposableEffect(homeGateRevision) {
        onDispose { templateRequestJobs.forEach { it?.cancel() } }
    }
    val topUpPaymentViewModel: TopUpPaymentViewModel = hiltViewModel()
    val topUpPaymentController = topUpPaymentViewModel.controller
    val walletFallback = remember(startupSession.userId,startupSession.epoch) {
        topUpPaymentController.balanceFallback(startupSession.userId,startupSession.epoch)
    }
    val profileEditingViewModel: ProfileEditingViewModel = viewModel()
    val profileEditingController = profileEditingViewModel.controller
    var topUpState by remember {
        mutableStateOf(
            TopUpUiState(
                isLoading = true,
                diamondBalance = backendState.diamondBalance,
            ),
        )
    }
    var videoRequestStartedAt by remember { mutableStateOf<Long?>(null) }
    var topUpRefreshSerial by remember { mutableIntStateOf(0) }
    var destination by rememberSaveable { mutableStateOf(ImageToVideoDestination.Templates) }
    var pendingTopUpReturnNavigation by rememberSaveable { mutableIntStateOf(-1) }
    var pendingTopUpReturnDestination by rememberSaveable { mutableStateOf<String?>(null) }
    var profileEntrySource by rememberSaveable(startupSession.userId) { mutableStateOf<String?>(null) }
    var subscriptionEntrySource by rememberSaveable { mutableStateOf("profile_page") }
    val subscriptionViewModel: SubscriptionViewModel = hiltViewModel()
    val subscriptionPayment by subscriptionViewModel.purchases.state.collectAsState()
    var templateSubscriptionInitialOrder by rememberSaveable { mutableStateOf<String?>(null) }
    var subscriptionReturnVisit by rememberSaveable(startupSession.userId,startupSession.epoch) { mutableStateOf<SubscriptionReturnVisit?>(null) }
    fun beginSubscriptionReturn(cardId:String?=null,cardType:String?=null,dramaId:String?=null,nextEpisodeId:String?=null,faceSwap:Boolean=false) {
        subscriptionReturnVisit=SubscriptionReturnVisit(startupSession.userId,startupSession.epoch,subscriptionPayment.fulfilledOrderId,
            cardId,cardType,dramaId,nextEpisodeId,profileEntrySource,faceSwap)
    }
    fun subscriptionVisitIsCurrent(visit:SubscriptionReturnVisit?):Boolean = visit!=null && subscriptionReturnVisit?.id==visit.id &&
        !repository.sessionInvalidated.value && yumo.achat.app.analytics.SpreadsheetIdentity.get(localContext).walletRevision(visit.owner,visit.epoch)!=null
    fun canReturnSubscription(visit:SubscriptionReturnVisit?,order:String):Boolean = subscriptionPayment.fulfilledOrderId==order &&
        canCompleteSubscriptionReturn(visit,subscriptionPayment,subscriptionReturnVisit?.id) { _,_ -> subscriptionVisitIsCurrent(visit) }
    fun finishSubscriptionReturn(visit:SubscriptionReturnVisit?,order:String?) {
        if(visit==null || subscriptionReturnVisit?.id!=visit.id)return
        if(order!=null && subscriptionPayment.fulfilledOrderId==order) {
            reportSubscriptionSuccessReturn(analytics,visit,subscriptionPayment,returned=true,activeVisitId=subscriptionReturnVisit?.id) { owner,epoch ->
                !repository.sessionInvalidated.value && yumo.achat.app.analytics.SpreadsheetIdentity.get(localContext).walletRevision(owner,epoch)!=null
            }
        }
        subscriptionReturnVisit=null
    }
    var refreshedSubscriptionOrder by rememberSaveable { mutableStateOf<String?>(null) }
    var subscriptionRefreshRevision by remember { mutableIntStateOf(0) }
    var topUpEntrySource by rememberSaveable { mutableStateOf("main") }
    var topUpOrderContext by rememberSaveable(startupSession.userId,startupSession.epoch) { mutableStateOf<HashMap<String,String>?>(null) }
    var topUpBusinessSource by rememberSaveable(startupSession.userId,startupSession.epoch) { mutableStateOf<String?>(null) }
    var selectedGenerationTemplate by remember { mutableStateOf<SelectedGenerationTemplate?>(null) }
    var showTemplateSubscription by remember { mutableStateOf(false) }
    var vipRequestSerial by remember { mutableStateOf(0L) }
    var sessionTasks by remember { mutableStateOf<List<TrackedGenerationTask>>(emptyList()) }
    var serverHistoryTasks by remember { mutableStateOf<List<TrackedGenerationTask>>(emptyList()) }
    var localTaskStoreLoaded by remember { mutableStateOf(false) }
    var selectedResultTask by remember { mutableStateOf<TrackedGenerationTask?>(null) }
    var isLoadingTaskHistory by remember { mutableStateOf(false) }
    var taskHistoryError by remember { mutableStateOf<String?>(null) }
    var taskHistoryPage by remember { mutableIntStateOf(1) }
    var taskHistoryHasMore by remember { mutableStateOf(false) }
    var taskHistoryPaginationLoading by remember { mutableStateOf(false) }
    var taskHistoryPaginationError by remember { mutableStateOf<String?>(null) }
    var taskHistoryRefreshSerial by remember { mutableIntStateOf(0) }
    var taskHistoryAcceptedRevision by remember { mutableIntStateOf(0) }
    var shouldRefreshUnfinishedTaskStatus by remember { mutableStateOf(false) }
    var templateEdgeHintRes by remember { mutableStateOf<Int?>(null) }
    var templateEdgeHintSerial by remember { mutableIntStateOf(0) }
    var profileMessage by remember { mutableStateOf<TransientMessage?>(null) }
    var profileMessageSerial by remember { mutableStateOf(0L) }
    var profileRevision by remember { mutableStateOf(0L) }
    var localProfileAvatarUri by remember { mutableStateOf<Uri?>(null) }
    var chargedGenerationTaskIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var diamondBalanceRefreshSerial by remember { mutableStateOf(0L) }
    val defaultTaskTitle = stringResource(R.string.default_task_title)
    val generationEvents = remember(analytics) { GenerationAnalytics(analytics, analytics::currentUserId) }
    val trackedTasks = mergeTrackedGenerationTasks(sessionTasks, serverHistoryTasks)
    val homeTaskBadges = homeTaskStatusBadges(sessionTasks)
    val templateEdgeHint = templateEdgeHintRes?.let { messageRes ->
        TransientMessage(
            id = templateEdgeHintSerial.toLong(),
            text = stringResource(messageRes),
        )
    }

    fun applyProfile(profile: yumo.achat.core.backend.UserProfile) {
        profileRevision += 1
        backendState = backendState.copy(
            profileName = profile.displayName,
            profileId = profile.id,
            profileAvatarUrl = profile.largeAvatarUrl ?: profile.avatarUrl,
            isNewProfile = profile.isNew,
        )
    }

    fun walletFactRevision() = runCatching { yumo.achat.app.analytics.SpreadsheetIdentity.get(localContext).walletRevision(startupSession.userId,startupSession.epoch) }.getOrNull()
    fun vipFactRevision() = runCatching { yumo.achat.app.analytics.SpreadsheetIdentity.get(localContext).vipRevision(startupSession.userId,startupSession.epoch) }.getOrNull()
    fun publishAnalyticsWallet(value: Long?, revision:Long?=null) {
        if(value!=null && revision==null)return
        runCatching { yumo.achat.app.analytics.SpreadsheetIdentity.get(localContext).updateWallet(startupSession.userId, startupSession.epoch, value, revision) }
    }
    fun publishAnalyticsVip(value: Boolean?, revision:Long?=null) {
        if(value!=null && revision==null)return
        runCatching { yumo.achat.app.analytics.SpreadsheetIdentity.get(localContext).updateVip(startupSession.userId, startupSession.epoch, value, revision) }
    }

    suspend fun ownsTaskSession(): Boolean = repository.savedSession()?.let {
        it.userId == startupSession.userId && it.epoch == startupSession.epoch
    } == true

    suspend fun refreshVipMembership(): Boolean? {
        val serial = ++vipRequestSerial
        publishAnalyticsVip(null)
        val vipFactsRevision=vipFactRevision()
        if (repository.savedSession()?.epoch != startupSession.epoch) return null
        try {
            val membership = repository.vipInfo().isVip
            if (repository.savedSession()?.epoch != startupSession.epoch || serial != vipRequestSerial) return null
            backendState = backendState.copy(isVip = membership)
            publishAnalyticsVip(membership,vipFactsRevision)
            return membership
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) {
            if (repository.savedSession()?.epoch == startupSession.epoch && serial == vipRequestSerial) {
                backendState = backendState.copy(isVip = null)
            }
            throw error
        }
    }

    // Completion is observed by the host so restoration also refreshes membership outside the paywall.
    LaunchedEffect(subscriptionPayment.fulfilledOrderId, startupSession.epoch, subscriptionRefreshRevision) {
        val order = subscriptionPayment.fulfilledOrderId ?: return@LaunchedEffect
        val returnVisit=subscriptionReturnVisit
        if (refreshedSubscriptionOrder == order || subscriptionPayment.ownerUserId != startupSession.userId) return@LaunchedEffect
        val currencyRevisionAtStart=diamondBalanceRefreshSerial
        suspend fun ownsSession() = repository.savedSession()?.epoch == startupSession.epoch
        if (!ownsSession()) return@LaunchedEffect
        var refreshComplete = true
        try {
            val membership = refreshVipMembership()
            if (membership != true) refreshComplete = false
            if (membership == true && ownsSession() && showTemplateSubscription && order != templateSubscriptionInitialOrder && canReturnSubscription(returnVisit,order)) {
                showTemplateSubscription = false
                finishSubscriptionReturn(returnVisit,order)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { refreshComplete = false }
        try {
            val profile = authViewModel.refreshProfileForShortMenu(startupSession)
            if (ownsSession()) applyProfile(profile)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { refreshComplete = false }
        val currencyFactsRevision=walletFactRevision()
        val calculationQuery=walletFallback.beginQuery()
        try {
            val currency = repository.userCurrencySnapshot()
            if (ownsSession() && shouldApplyCurrencySnapshot(currencyRevisionAtStart,diamondBalanceRefreshSerial) && walletFallback.accept(currency.diamondBalance.toLong(),calculationQuery)) {
                backendState = backendState.copy(diamondBalance = currency.diamondBalance, diamondBalanceKnown = true)
                publishAnalyticsWallet(currency.diamondBalance.toLong(),currencyFactsRevision)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { refreshComplete = false }
        if (ownsSession()) {
            if (refreshComplete) refreshedSubscriptionOrder = order
            if (destination == ImageToVideoDestination.Subscription &&
                subscriptionPayment.stage == yumo.achat.core.billing.SubscriptionPurchaseStage.Success && canReturnSubscription(returnVisit,order)) {
                destination = subscriptionReturnDestination
                finishSubscriptionReturn(returnVisit,order)
            }
        }
    }

    LaunchedEffect(localTaskStore, startupSession.epoch) {
        if (!ownsTaskSession()) return@LaunchedEffect
        sessionTasks = mergeTrackedGenerationTasks(sessionTasks, localTaskStore.read())
        localTaskStoreLoaded = true
    }

    LaunchedEffect(localTaskStore, localTaskStoreLoaded, sessionTasks, startupSession.epoch) {
        if (localTaskStoreLoaded && ownsTaskSession()) {
            localTaskStore.write(sessionTasks)
        }
    }

    fun showProfileMessage(text: String, tone: TransientMessageTone) {
        profileMessageSerial += 1
        profileMessage = TransientMessage(profileMessageSerial, text, tone)
    }

    fun pendingTopUpReturnRoute(): BottomNavigationRoute? =
        restoreTopUpReturnRoute(pendingTopUpReturnNavigation,pendingTopUpReturnDestination)

    fun setPendingTopUpReturnRoute(route: BottomNavigationRoute?) {
        pendingTopUpReturnNavigation = route?.selectedNavigation ?: -1
        pendingTopUpReturnDestination = route?.destination?.name
    }

    val avatarUpdatedMessage = stringResource(R.string.profile_avatar_updated)
    val avatarUpdateFailedMessage = stringResource(R.string.profile_avatar_update_failed)
    val nameUpdatedMessage = stringResource(R.string.profile_name_updated)
    val videoTemplatesFallback = stringResource(R.string.video_templates_error)
    val imageTemplatesFallback = stringResource(R.string.image_templates_error)
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        localProfileAvatarUri = uri
        profileEditingController.saveAvatar(uri)
    }

    fun openAvatarPicker() {
        if (!profileEditingController.canStartAvatarSave()) return
        avatarPicker.launch(
            Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI).apply {
                type = "image/*"
            },
        )
    }

    fun reloadTemplates(
        section: TemplateSection,
        sortBy: String,
        page: Int = 1,
        append: Boolean = false,
    ) {
        if(section == TemplateSection.Video && !append) videoRequestStartedAt = android.os.SystemClock.elapsedRealtime()
        val modality = if (section == TemplateSection.Video) "video" else "image"
        val gateRevisionAtStart = homeGateRevision
        val gateTargetAtStart = attributionRuntime?.currentGateTarget()
        val requestSerial = when (section) {
            TemplateSection.Video -> ++videoTemplateRequestSerial
            TemplateSection.Image -> ++imageTemplateRequestSerial
        }
        backendState = backendState.withTemplateLoadStarted(section,append)
        val jobIndex = if (section == TemplateSection.Video) 0 else 1
        templateRequestJobs[jobIndex]?.cancel()
        templateRequestJobs[jobIndex] = screenScope.launch {
            val result = try {
                authViewModel.loadTemplates {
                    if (attributionRuntime != null && (gateRevisionAtStart != attributionRuntime.homeGateRevision.value ||
                            gateTargetAtStart != attributionRuntime.currentGateTarget())) {
                        throw CancellationException("Home attribution changed")
                    }
                    repository.loadTemplates(
                        modality = modality,
                        sortBy = sortBy,
                        page = page,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                TemplateLoadResult(
                    templates = emptyList(), errorMessage = error.message ?: "Backend unavailable",
                    sessionUnavailable = businessOperationDiagnostic(error, "") == "E-207",
                )
            }
            if (attributionRuntime != null && (gateRevisionAtStart != attributionRuntime.homeGateRevision.value ||
                    gateTargetAtStart != attributionRuntime.currentGateTarget())) return@launch
            val isLatestRequest = when (section) {
                TemplateSection.Video -> requestSerial == videoTemplateRequestSerial
                TemplateSection.Image -> requestSerial == imageTemplateRequestSerial
            }
            if (!isLatestRequest) return@launch
            val fallback = if (section == TemplateSection.Video) videoTemplatesFallback else imageTemplatesFallback
            val errorMessage = result.errorMessage?.let {
                val body = if (append) context.getString(R.string.template_load_more_retry)
                    else apiEnvelopeUserMessage(it, fallback)
                context.diagnosticMessage(body, if (result.sessionUnavailable) "E-207" else "E-501")
            }
            backendState = backendState.withTemplateLoadResult(
                modality = modality,
                result = result.copy(errorMessage = errorMessage),
                append = append,
            )
        }
    }

    fun retryTemplates(section: TemplateSection) {
        if (backendState.errorMessage != null || templateRetryAction(backendState, section) == TemplateRetryAction.Startup) {
            authViewModel.retryHome()
            startupReloadSerial += 1
            return
        }
        reloadTemplates(
            section = section,
            sortBy = templateSortBy(section),
        )
    }

    fun loadNextTemplatePage(section: TemplateSection) {
        val page = when (section) {
            TemplateSection.Video -> backendState.videoTemplatePage
            TemplateSection.Image -> backendState.imageTemplatePage
        }
        val hasMore = when (section) {
            TemplateSection.Video -> backendState.videoTemplatesHasMore
            TemplateSection.Image -> backendState.imageTemplatesHasMore
        }
        val loading = when (section) {
            TemplateSection.Video -> backendState.videoPaginationLoading
            TemplateSection.Image -> backendState.imagePaginationLoading
        }
        val initialLoading = when (section) {
            TemplateSection.Video -> backendState.videoTemplatesLoading
            TemplateSection.Image -> backendState.imageTemplatesLoading
        }
        if (!hasMore || loading || initialLoading) return
        reloadTemplates(
            section = section,
            sortBy = templateSortBy(section),
            page = page + 1,
            append = true,
        )
    }

    fun loadMoreMyTasks() {
        if (!taskHistoryHasMore || taskHistoryPaginationLoading || isLoadingTaskHistory) return
        taskHistoryPaginationLoading = true
        taskHistoryPaginationError = null
        val refreshSerialAtStart = taskHistoryRefreshSerial
        screenScope.launch {
            try {
                if (!ownsTaskSession()) return@launch
                val page = repository.generatedResources(page = taskHistoryPage + 1)
                if (!ownsTaskSession()) return@launch
                if (refreshSerialAtStart != taskHistoryRefreshSerial || destination != ImageToVideoDestination.MyTasks) {
                    return@launch
                }
                serverHistoryTasks = mergeTrackedGenerationTasks(
                    serverHistoryTasks,
                    page.items.map { it.toTrackedGenerationTask(defaultTaskTitle) },
                )
                taskHistoryPage = page.page
                taskHistoryHasMore = page.hasMore
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (refreshSerialAtStart == taskHistoryRefreshSerial && destination == ImageToVideoDestination.MyTasks) {
                    taskHistoryPaginationError = context.diagnosticMessage(
                        context.getString(R.string.task_history_load_more_retry),
                        businessOperationDiagnostic(error, "E-501"),
                    )
                }
            } finally {
                if (refreshSerialAtStart == taskHistoryRefreshSerial) taskHistoryPaginationLoading = false
            }
        }
    }

    fun applyCalculatedWallet(): Int? {
        val calculated=walletFallback.available()
        backendState=backendState.copy(diamondBalance=calculated ?: backendState.diamondBalance,diamondBalanceKnown=false)
        if(calculated!=null)topUpState=topUpState.copy(diamondBalance=calculated)
        return calculated
    }

    fun refreshDiamondBalance() {
        val calculationQuery=walletFallback.beginQuery()
        backendState=backendState.copy(diamondBalanceKnown=false)
        publishAnalyticsWallet(null)
        val currencyFactsRevision=walletFactRevision()
        diamondBalanceRefreshSerial += 1
        val requestSerial = diamondBalanceRefreshSerial
        screenScope.launch {
            try {
                val currency = repository.userCurrencySnapshot()
                if (ownsTaskSession() && shouldApplyCurrencySnapshot(requestSerial, diamondBalanceRefreshSerial)) {
                    if(!walletFallback.accept(currency.diamondBalance.toLong(),calculationQuery)){applyCalculatedWallet();return@launch}
                    val updated = applyCurrencyBalanceSnapshot(
                        backendState = backendState,
                        topUpState = topUpState,
                        diamondBalance = currency.diamondBalance,
                    )
                    backendState = updated.backendState
                    topUpState = updated.topUpState
                    publishAnalyticsWallet(currency.diamondBalance.toLong(),currencyFactsRevision)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if(ownsTaskSession() && shouldApplyCurrencySnapshot(requestSerial,diamondBalanceRefreshSerial))applyCalculatedWallet()
            }
        }
    }

    LaunchedEffect(liveViewModel.walletRevision) {
        if(liveViewModel.walletRevision>0){walletFallback.externalChange();refreshDiamondBalance()}
    }

    LaunchedEffect(dramaViewModel.walletRevision) {
        if (dramaViewModel.walletRevision > 0) { walletFallback.externalChange();refreshDiamondBalance() }
    }

    suspend fun refreshRechargeBalance(): Boolean {
        val calculationQuery=walletFallback.beginQuery()
        backendState=backendState.copy(diamondBalanceKnown=false)
        publishAnalyticsWallet(null)
        val currencyFactsRevision=walletFactRevision()
        diamondBalanceRefreshSerial += 1
        val requestSerial = diamondBalanceRefreshSerial
        val diamondBalance = loadRechargeBalanceWithRetry(
            maxAttempts = 4,
            waitBeforeRetry = { delay(it) },
            loadBalance = { repository.userCurrencySnapshot().diamondBalance },
        )
        if (!ownsTaskSession() || !shouldApplyCurrencySnapshot(requestSerial, diamondBalanceRefreshSerial)) return false
        if(diamondBalance==null)return applyCalculatedWallet()!=null
        if(!walletFallback.accept(diamondBalance.toLong(),calculationQuery))return applyCalculatedWallet()!=null
        val updated = applyCurrencyBalanceSnapshot(
            backendState = backendState,
            topUpState = topUpState,
            diamondBalance = diamondBalance,
        )
        backendState = updated.backendState
        topUpState = updated.topUpState
        publishAnalyticsWallet(diamondBalance.toLong(),currencyFactsRevision)
        return true
    }

    suspend fun loadGenerationWallet(): Int? {
        if(!ownsTaskSession())throw CancellationException("Wallet owner changed")
        val calculationQuery=walletFallback.beginQuery()
        val currencyFactsRevision=walletFactRevision()
        val requestSerial=++diamondBalanceRefreshSerial
        backendState=backendState.copy(diamondBalanceKnown=false)
        publishAnalyticsWallet(null)
        try {
            val currency=repository.userCurrencySnapshot()
            if(!ownsTaskSession())throw CancellationException("Wallet owner changed")
            if(shouldApplyCurrencySnapshot(requestSerial,diamondBalanceRefreshSerial) && walletFallback.accept(currency.diamondBalance.toLong(),calculationQuery)) {
                val updated=applyCurrencyBalanceSnapshot(backendState,topUpState,currency.diamondBalance)
                backendState=updated.backendState;topUpState=updated.topUpState
                publishAnalyticsWallet(currency.diamondBalance.toLong(),currencyFactsRevision)
                return currency.diamondBalance
            }
        } catch(cancelled:CancellationException){throw cancelled}
        catch(_:Exception){ /* The independent confirmed-fact cache is the only fallback. */ }
        if(!ownsTaskSession())throw CancellationException("Wallet owner changed")
        return applyCalculatedWallet()
    }

    fun handleGenerationTaskCreated(task: VisualGenerationTask, trackedTask: TrackedGenerationTask) {
        sessionTasks = upsertTrackedGenerationTask(sessionTasks, trackedTask)
        val route = routeAfterGenerationTaskCreated(selectedNavigation)
        selectedResultTask = null
        isLoadingTaskHistory = true
        taskHistoryError = null
        taskHistoryPaginationLoading = false
        taskHistoryPaginationError = null
        taskHistoryRefreshSerial += 1
        selectedNavigation = route.selectedNavigation
        destination = route.destination
        if (trackedTask.isFinished && trackedTask.requestId.isNotBlank()) {
            generationEvents.terminalResult(
                context = GenerationAnalyticsContext(
                    templateId = trackedTask.templateId,
                    categoryId = trackedTask.categoryId,
                    modality = trackedTask.modality,
                    source = trackedTask.source,
                    quality = trackedTask.quality,
                    quotedDiamondCost = trackedTask.diamondCost,
                    vip = trackedTask.vip,
                ),
                requestId = trackedTask.requestId,
                taskId = trackedTask.taskId,
                status = trackedTask.status,
                quality = trackedTask.quality,
                diamondCost = trackedTask.diamondCost,
                hasDiamondCost = trackedTask.hasDiamondCost,
                debitSnapshot = trackedTask.debitSnapshot,
                submittedAtMillis = trackedTask.submittedAtMillis,
                videoDurationSeconds = trackedTask.videoDurationSeconds,
                ownerUserId = trackedTask.ownerUserId.takeIf(String::isNotBlank) ?: startupSession.userId,
            )
        }
        if (shouldApplyGenerationCharge(task.taskId, chargedGenerationTaskIds)) {
            chargedGenerationTaskIds = chargedGenerationTaskIds + task.taskId
            diamondBalanceRefreshSerial += 1
            applyCalculatedWallet()
        }
        refreshDiamondBalance()
    }

    fun applyTrackedGenerationTaskUpdate(updatedTask: TrackedGenerationTask) {
        sessionTasks = upsertTrackedGenerationTask(sessionTasks, updatedTask)
        if (updatedTask.isFinished && updatedTask.requestId.isNotBlank()) {
            generationEvents.terminalResult(
                context = GenerationAnalyticsContext(
                    templateId = updatedTask.templateId,
                    categoryId = updatedTask.categoryId,
                    modality = updatedTask.modality,
                    source = updatedTask.source,
                    quality = updatedTask.quality,
                    quotedDiamondCost = updatedTask.diamondCost,
                    vip = updatedTask.vip,
                ),
                requestId = updatedTask.requestId,
                taskId = updatedTask.taskId,
                status = updatedTask.status,
                quality = updatedTask.quality,
                diamondCost = updatedTask.diamondCost,
                hasDiamondCost = updatedTask.hasDiamondCost,
                debitSnapshot = updatedTask.debitSnapshot,
                submittedAtMillis = updatedTask.submittedAtMillis,
                videoDurationSeconds = updatedTask.videoDurationSeconds,
                ownerUserId = updatedTask.ownerUserId.takeIf(String::isNotBlank) ?: startupSession.userId,
            )
        }
        if (shouldRefreshBalanceForTaskStatus(updatedTask.status)) {
            refreshDiamondBalance()
        }
    }

    fun openGenerationResult(task: TrackedGenerationTask) {
        sessionTasks = markTrackedGenerationTaskViewed(sessionTasks, task.taskId)
        serverHistoryTasks = markTrackedGenerationTaskViewed(serverHistoryTasks, task.taskId)
        selectedResultTask = task.copy(viewed = true)
    }

    LaunchedEffect(profileEditingController.completionSerial) {
        if (profileEditingController.completionSerial == 0) return@LaunchedEffect
        val operation = profileEditingController.completedOperation ?: return@LaunchedEffect
        val error = profileEditingController.completionError
        if (error == null) {
            profileEditingController.updatedProfile?.let(::applyProfile)
        }
        when (operation) {
            ProfileEditOperation.Name -> if (error == null) {
                destination = ImageToVideoDestination.Templates
                showProfileMessage(nameUpdatedMessage, TransientMessageTone.Success)
            }
            ProfileEditOperation.Avatar -> {
                if (error != null) {
                    localProfileAvatarUri = null
                }
                showProfileMessage(
                    if (error == null) avatarUpdatedMessage else apiEnvelopeUserMessage(error, avatarUpdateFailedMessage),
                    if (error == null) TransientMessageTone.Success else TransientMessageTone.Error,
                )
            }
        }
        profileEditingController.acknowledgeCompletion()
    }

    fun showTemplateEdgeHint(direction: TemplateFeedDirection) {
        templateEdgeHintRes = when (direction) {
            TemplateFeedDirection.Previous -> R.string.template_feed_start
            TemplateFeedDirection.Next -> R.string.template_feed_end
        }
        templateEdgeHintSerial += 1
    }

    fun moveTemplate(direction: TemplateFeedDirection, totalItems: Int) {
        val result = moveTemplateFeedIndex(
            currentIndex = currentTemplate,
            totalItems = totalItems,
            direction = direction,
        )
        currentTemplate = result.index
        if (result.reachedEdge) {
            showTemplateEdgeHint(direction)
        } else {
            templateEdgeHintRes = null
        }
    }

    fun openMyTasks() {
        selectedResultTask = null
        isLoadingTaskHistory = true
        taskHistoryError = null
        taskHistoryPaginationLoading = false
        taskHistoryPaginationError = null
        taskHistoryRefreshSerial += 1
        destination = ImageToVideoDestination.MyTasks
    }

    fun refreshMyTasks(pollUnfinishedTasks: Boolean) {
        shouldRefreshUnfinishedTaskStatus = pollUnfinishedTasks
        isLoadingTaskHistory = true
        taskHistoryError = null
        taskHistoryPaginationLoading = false
        taskHistoryPaginationError = null
        taskHistoryRefreshSerial += 1
    }

    fun liveSource(): String = analyticsSourceTab(selectedNavigation, lastLiveSource)

    fun openLivePersona(persona: LivePersona, source: String) {
        if (persona.id.isBlank() || liveViewModel.room != null) return
        liveEntrySource = source

        walletFallback.externalChange()
        liveViewModel.open(persona, source = source)
    }

    fun navigateFromBottomNavigation(navigationIndex: Int) {
        if(navigationIndex==4 && !shortMenuEnabled)return
        if (navigationIndex == 4) {
            dramaAnalytics.entrySource = "short_bottom_tab"
            dramaAnalytics.source = "short"
            dramaAnalytics.dramaId = null; dramaAnalytics.episodeId = null
        }
        if(navigationIndex==6 && !liveMenuEnabled)return
        lastLiveSource = analyticsSourceTab(navigationIndex, liveSource())
        if (navigationIndex == 0) homeHasBeenOpened = true
        val route = routeFromBottomNavigation(navigationIndex)
        val previousNavigation = selectedNavigation
        if(navigationIndex == 3 && profileEntrySource == null) {
            settingsReturnNavigation = previousNavigation
            profileEntrySource = acceptProfileEntrySource(profileEntrySource, when(previousNavigation) { 5 -> "video_home_setting"; 6 -> "live_home_setting"; 4 -> "short_home_setting"; else -> "home_setting" })
            val event = when(previousNavigation) { 5 -> "video_home_setting_click"; 0 -> "home_setting_click"; else -> null }
            event?.let { analytics.trackProduct(it, mapOf("source" to if(previousNavigation == 0) "home_feed" else profileEntrySource.orEmpty(), "page_name" to if(previousNavigation == 0) "home" else "video_home", "page_variant" to "feed"), startupSession.userId) }
        }
        if(navigationIndex !in setOf(2,3) && previousNavigation in setOf(2,3)) profileEntrySource = null
        setPendingTopUpReturnRoute(topUpReturnTargetForManualEntry())
        if (navigationIndex == 2) { topUpEntrySource = "main";topUpBusinessSource=null;topUpOrderContext=HashMap(orderTriggerContext("main")) }

        if (shouldRefreshTopUp(selectedNavigation, navigationIndex)) {
            topUpRefreshSerial += 1
        } else if (navigationIndex == 2) {
            topUpState = TopUpUiState(
                isLoading = true,
                diamondBalance = backendState.diamondBalance,
            )
        }
        selectedNavigation = route.selectedNavigation
        currentTemplate = 1
        templateEdgeHintRes = null
        selectedResultTask = null
        destination = route.destination
        if ((navigationIndex == 1 || navigationIndex == 5) && previousNavigation == navigationIndex) {
            val section = if (navigationIndex == 1) TemplateSection.Image else TemplateSection.Video
            reloadTemplates(section = section, sortBy = templateSortBy(section))
        }
    }

    fun navigateToBalanceRecharge() {
        lastLiveSource = liveSource()
        val route = routeFromBalanceBadgeClick()
        setPendingTopUpReturnRoute(balancePurchaseReturnTarget(selectedNavigation,destination))
        topUpEntrySource = if(selectedNavigation == 3) "profile_coin" else balanceTopUpEntrySource(selectedNavigation, destination)
        topUpOrderContext=HashMap(orderTriggerContext(topUpEntrySource,details=selectedGenerationTemplate?.let {mapOf("card_id" to it.templateId)}.orEmpty()))
        topUpBusinessSource = if(destination==ImageToVideoDestination.UploadPhoto)generationRechargeBusinessSource(selectedGenerationTemplate?.modality) else null
        if (shouldRefreshTopUp(selectedNavigation, route.selectedNavigation)) {
            topUpRefreshSerial += 1
        } else {
            topUpState = TopUpUiState(
                isLoading = true,
                diamondBalance = backendState.diamondBalance,
            )
        }
        selectedNavigation = route.selectedNavigation
        currentTemplate = 1
        templateEdgeHintRes = null
        selectedResultTask = null
        destination = route.destination
    }

    fun selectCoinPackage(productId: String) {
        if(topUpPaymentController.productSelectionLocked || topUpPaymentController.operationBusy) return
        val catalog=topUpState.catalog
        val product=catalog?.products?.firstOrNull { it.id == productId } ?: return
        val price=product.effectiveCatalogPrice(catalog.userInfo)
        val pack=product.toCreditPackPresentation(catalog.userInfo,0)
        analytics.trackProduct("coin_package_click",buildMap {
            put("package_id",product.id);put("coin_amount",pack.credits);put("currency",product.currency)
            price?.let { put("price",it.toDouble()) };put("source",if(liveSheetId != null) "live_room" else topUpEntrySource);put("pay_type","coin_package")
            put("page_name","coin_purchase");put("page_variant","normal")
        },startupSession.userId)
        topUpPaymentController.selectProduct(productId)
    }
    fun generationCommerceContext(): Map<String,Any> = buildMap {
        selectedGenerationTemplate?.let { put("card_id",it.templateId);put("card_type",if(it.vip) "video_vip" else "video_normal") }
        profileEntrySource?.let { put("origin_source",it) }
        selectedDramaId?.let { put("drama_id",it) }
        selectedDramaEpisodeId?.let { put("next_episode_id",it) }
    }
    fun navigateFromBalanceBadge() {
        if(selectedNavigation == 3) analytics.trackProduct("profile_coin_btn_click", profileButtonProperties("profile_coin", profileEntrySource, backendState.liveAvailableBalance()), startupSession.userId)

        navigateToBalanceRecharge()
    }

    fun openTemplateSubscription(template: SelectedGenerationTemplate) {
        templateSubscriptionInitialOrder = subscriptionPayment.fulfilledOrderId
        beginSubscriptionReturn(cardId=template.templateId,cardType=if(template.modality=="video") {if(template.vip) "video_vip" else "video_normal"} else null,faceSwap=template.modality=="video")
        subscriptionEntrySource = "face_swap_vip_limit"
        showTemplateSubscription = true
    }

    fun useTemplate(template: SelectedGenerationTemplate?) {
        if (template == null) return

        selectedGenerationTemplate = template
        destination = ImageToVideoDestination.UploadPhoto
    }

    fun navigateFromVipBadge() {
        if(selectedNavigation == 3) analytics.trackProduct("profile_vip_btn_click", profileButtonProperties("profile_vip", profileEntrySource), startupSession.userId)
        if (selectedNavigation==0 || selectedNavigation==4) {
            subscriptionReturnDestination=ImageToVideoDestination.Templates
            subscriptionEntrySource=if(selectedNavigation==4) "short" else "home"
            beginSubscriptionReturn()
            destination=ImageToVideoDestination.Subscription
            return
        }
        when (vipBadgeTarget(backendState.isVip)) {
            VipBadgeTarget.Subscription -> {
                subscriptionReturnDestination = ImageToVideoDestination.Templates
                subscriptionEntrySource = when (selectedNavigation) {
                    0, 5 -> "video_templates"
                    4 -> "short"
                    1 -> "image_templates"
                    2 -> "top_up"
                    else -> "profile_vip"
                }
                beginSubscriptionReturn()
                destination = ImageToVideoDestination.Subscription
            }
            null -> Unit
        }
    }

    fun navigateToTopUpForInsufficientBalance() {
        lastLiveSource = liveSource()
        topUpEntrySource = if(destination == ImageToVideoDestination.UploadPhoto) "face_swap_coin_insufficient" else insufficientBalanceTopUpEntrySource()
        topUpOrderContext=HashMap(orderTriggerContext(topUpEntrySource,details=selectedGenerationTemplate?.let {mapOf("card_id" to it.templateId)}.orEmpty()))
        topUpBusinessSource = if(destination==ImageToVideoDestination.UploadPhoto)generationRechargeBusinessSource(selectedGenerationTemplate?.modality) else null
        setPendingTopUpReturnRoute(
            topUpReturnTargetForInsufficientBalance(
                selectedNavigation = selectedNavigation,
                destination = destination,
            ),
        )
        if (shouldRefreshTopUp(selectedNavigation, 2)) {
            topUpRefreshSerial += 1
        } else {
            topUpState = TopUpUiState(
                isLoading = true,
                diamondBalance = backendState.diamondBalance,
            )
        }
        selectedNavigation = 2
        templateEdgeHintRes = null
        selectedResultTask = null
        destination = ImageToVideoDestination.Templates
    }

    fun navigateToDramaTopUp(navigate:()->Unit) {
        val frozen=dramaAnalytics.coinOrderTriggerContext()
        navigate()
        topUpEntrySource="short_drama_unlock"
        topUpOrderContext=HashMap(frozen)
    }

    LaunchedEffect(selectedNavigation, backendState.isLoading) {
        if ((selectedNavigation == 1 || selectedNavigation == 5) && !backendState.isLoading) {
            val section = if (selectedNavigation == 1) TemplateSection.Image else TemplateSection.Video
            reloadTemplates(section, templateSortBy(section))
        }
    }

    suspend fun <T> guardedHomeRequest(block: suspend () -> T): T {
        val revision = homeGateRevision
        val target = attributionRuntime?.currentGateTarget()
        suspend fun owns(): Boolean = ownsTaskSession() && (attributionRuntime == null ||
            (revision == attributionRuntime.homeGateRevision.value && target == attributionRuntime.currentGateTarget()))
        if (!owns()) throw CancellationException("Home owner changed")
        val result = authViewModel.loadTemplates {
            if (!owns()) throw CancellationException("Home owner changed")
            block()
        }
        if (!owns()) throw CancellationException("Home owner changed")
        return result
    }
    val homeFeedGateway = remember(startupSession.epoch, homeGateRevision) {
        object : yumo.achat.core.backend.ShortDramaPlaybackGateway, yumo.achat.core.backend.ShortDramaDiscoveryGateway {
            override suspend fun shortDramas(page: Int, pageSize: Int, sort: String, tag: String) = guardedHomeRequest { repository.shortDramas(page,pageSize,sort,tag) }
            override suspend fun shortDramaHistory(page: Int, pageSize: Int) = guardedHomeRequest { repository.shortDramaHistory(page,pageSize) }
            override suspend fun shortDramaAds() = guardedHomeRequest { repository.shortDramaAds() }
            override suspend fun homeFeed(requestId: String) = guardedHomeRequest {
                repository.homeFeed(requestId).also { batch ->
                    if (BuildConfig.DEBUG) {
                        val knownKinds = setOf("short_drama", "video_template", "image_template", "live_persona")
                        val counts = batch.items.groupingBy { it.kind.takeIf(knownKinds::contains) ?: "unknown" }.eachCount()
                        android.util.Log.d("ZorvHomeFeed", "Received batch resource counts=$counts")
                    }
                }
            }
            override suspend fun acknowledgeHomeFeed(batchId: String, displayedThroughIndex: Int, idempotencyKey: String) =
                guardedHomeRequest { repository.acknowledgeHomeFeed(batchId, displayedThroughIndex, idempotencyKey) }
            override suspend fun resolveDramaPreview(resolverUrl: String) = guardedHomeRequest { repository.resolveDramaPreview(resolverUrl) }
            override suspend fun shortDramaDetail(dramaId: String) = guardedHomeRequest { repository.shortDramaDetail(dramaId) }
            override suspend fun playDramaEpisode(dramaId: String, episodeId: String) = guardedHomeRequest { repository.playDramaEpisode(dramaId, episodeId) }
            override suspend fun refreshDramaGrant(grant: String) = guardedHomeRequest { repository.refreshDramaGrant(grant) }
            override suspend fun resolveDramaMedia(resolverUrl: String) = guardedHomeRequest { repository.resolveDramaMedia(resolverUrl) }
            override suspend fun resolveDramaSubtitle(resolverUrl: String) = guardedHomeRequest { repository.resolveDramaSubtitle(resolverUrl) }
            override suspend fun unlockDramaEpisode(dramaId: String, episodeId: String, confirmedAmount: Int, idempotencyKey: String) =
                guardedHomeRequest { repository.unlockDramaEpisode(dramaId, episodeId, confirmedAmount, idempotencyKey) }
        }
    }

    val liveGateway = remember(startupSession.userId, startupSession.epoch) {
        object : LiveGateway {
            override suspend fun request(method: String, path: String, body: org.json.JSONObject?): org.json.JSONObject {
                if (!ownsTaskSession()) throw CancellationException("Live account changed")
                val response = repository.request(method, path, body)
                if (!ownsTaskSession()) throw CancellationException("Live account changed")
                return response
            }
        }
    }
    DisposableEffect(startupSession.userId, startupSession.epoch) {
        liveViewModel.bind("${startupSession.userId}:${startupSession.epoch}", startupSession.userId, liveGateway, repository, analytics = liveAnalytics)
        onDispose {
            liveSheetId?.let(topUpPaymentController::revokeLivePresentation)
            if ((localContext as? Activity)?.isChangingConfigurations != true) liveViewModel.release()
        }
    }
    DisposableEffect(menuLifecycle,liveViewModel) {
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_RESUME)liveViewModel.retryClosures()}
        menuLifecycle.addObserver(observer)
        onDispose{menuLifecycle.removeObserver(observer)}
    }
    LaunchedEffect(selectedNavigation, liveViewModel.reloadRevision) {
        if (selectedNavigation == 6 && liveMenuEnabled && liveViewModel.personas.isEmpty()) liveViewModel.refresh()
    }
    LaunchedEffect(liveMenuEnabled, selectedNavigation, liveViewModel.room) {
        if ((!liveMenuEnabled && selectedNavigation == 6 && liveViewModel.room == null) ||
            (selectedNavigation == 1 && destination == ImageToVideoDestination.Templates)) {
            homeHasBeenOpened = true; selectedNavigation = 0
        }
    }
    DisposableEffect(destination,selectedNavigation,startupSession.epoch) {
        val key=java.util.UUID.randomUUID().toString()
        val active=destination==ImageToVideoDestination.Templates&&selectedNavigation==2
        if(active)topUpPaymentController.bindLivePresentation(key) {
            destination==ImageToVideoDestination.Templates&&selectedNavigation==2
        }
        onDispose { if(active)topUpPaymentController.revokeLivePresentation(key) }
    }
    LaunchedEffect(liveSheetId, liveSheetRefresh) {
        if (liveSheetId == null) return@LaunchedEffect
        topUpState = TopUpUiState(isLoading = true, diamondBalance = backendState.diamondBalance)
        try {
            val sheet = liveSheetId
            val currencyRevisionAtStart=diamondBalanceRefreshSerial
            val catalog = repository.storeCatalog()
            if (sheet != liveSheetId || !ownsTaskSession()) return@LaunchedEffect
            topUpState = TopUpUiState(catalog = catalog, diamondBalance = if(shouldApplyCurrencySnapshot(currencyRevisionAtStart,diamondBalanceRefreshSerial)) catalog.userInfo?.currentDiamond ?: backendState.diamondBalance else backendState.diamondBalance)
            topUpPaymentController.retainAvailableProducts(catalog.products, catalog.userInfo)
        } catch (c: CancellationException) { throw c }
        catch (_: Exception) { topUpState = TopUpUiState(errorMessage = context.getString(R.string.live_request_error), diamondBalance = backendState.diamondBalance) }
    }
    LaunchedEffect(topUpPaymentController.currentOrderKey, liveSheetId) {
        if (liveSheetId != null && topUpPaymentController.currentSheetId == liveSheetId)
            liveSheetOrderKey = topUpPaymentController.currentOrderKey
    }
    LaunchedEffect(topUpPaymentController.successSerial, liveSheetId) {
        val sheet = liveSheetId ?: return@LaunchedEffect
        if (topUpPaymentController.successSheetId == sheet && liveSheetOrderKey != null &&
            topUpPaymentController.successOrderKey == liveSheetOrderKey) {
          menuLifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (sheet != liveSheetId || !ownsTaskSession()) return@repeatOnLifecycle
            val originalRoom=liveViewModel.room ?: return@repeatOnLifecycle
            val originalOrder=liveSheetOrderKey ?: return@repeatOnLifecycle
            topUpPaymentController.revokeLivePresentation(sheet); liveSheetId = null
            diamondBalanceRefreshSerial += 1
            backendState=backendState.copy(diamondBalanceKnown=false)
            originalRoom.rechargeReturned(originalOrder,topUpPaymentController.successCoinAmount)
            originalRoom.rechargeSettled()
            refreshDiamondBalance()
            awaitCancellation()
          }
        }
    }

    LaunchedEffect(shortMenuEnabled) {analytics.mode(if(shortMenuEnabled)"B" else "A")}
    LaunchedEffect(shortMenuEnabled,selectedNavigation,destination) {
        if(!shortMenuEnabled && selectedNavigation==4 && destination==ImageToVideoDestination.Templates) {
            homeHasBeenOpened=true;selectedNavigation=0
        }
    }
    LaunchedEffect(analytics) {
        analytics.initialize()
    }

    LaunchedEffect(startupSession, startupProfile) {
        analytics.identify(startupSession.userId)
        analytics.mode(if (shortMenuEnabled) "B" else "A")
        applyProfile(startupProfile)
        topUpPaymentViewModel.syncSession(startupSession)
        topUpPaymentViewModel.startReconciliation()
    }

    LaunchedEffect(authViewModel, startupSession) {
        authViewModel.collectAttributionProfiles(startupSession) { profile ->
            if (analytics.currentUserId() == startupSession.userId) {
                applyProfile(profile)
            }
        }
    }

    LaunchedEffect(context, startupReloadSerial, homeGateRevision) {
        withFrameNanos { }
        val currencyFactsRevision=walletFactRevision()
        val calculationQuery=walletFallback.beginQuery()
        val currencyRevisionAtStart=diamondBalanceRefreshSerial
        val profileRevisionAtStart = profileRevision
        val videoRequestSerialAtStart = videoTemplateRequestSerial
        val imageRequestSerialAtStart = imageTemplateRequestSerial
        val gateRevisionAtStart = homeGateRevision
        val gateTargetAtStart = attributionRuntime?.currentGateTarget()
        backendState = backendState.copy(
            isLoading = true,
            errorMessage = null,
            videoTemplatesLoading = true,
            imageTemplatesLoading = true,
            videoTemplateErrorMessage = null,
            imageTemplateErrorMessage = null,
        )
        try {
            videoRequestStartedAt = android.os.SystemClock.elapsedRealtime()
            val homeData = authViewModel.loadHome {
                if (attributionRuntime != null && (gateRevisionAtStart != attributionRuntime.homeGateRevision.value ||
                        gateTargetAtStart != attributionRuntime.currentGateTarget())) {
                    throw CancellationException("Home attribution changed")
                }
                withTimeout(BuildConfig.STARTUP_TIMEOUT_MS.toLong()) {
                    repository.loadHomeData(startupSession, startupProfile)
                }
            }
            if (attributionRuntime != null && (gateRevisionAtStart != attributionRuntime.homeGateRevision.value ||
                    gateTargetAtStart != attributionRuntime.currentGateTarget())) return@LaunchedEffect
            if(!ownsTaskSession())return@LaunchedEffect
            val applyStartupVideo = videoRequestSerialAtStart == videoTemplateRequestSerial
            val applyStartupImage = imageRequestSerialAtStart == imageTemplateRequestSerial
            val applyWallet=shouldApplyCurrencySnapshot(currencyRevisionAtStart,diamondBalanceRefreshSerial)
            val walletAccepted=applyWallet && homeData.currency?.let {walletFallback.accept(it.diamondBalance.toLong(),calculationQuery)}==true
            if(applyWallet)publishAnalyticsWallet(homeData.currency?.diamondBalance?.toLong().takeIf {walletAccepted},currencyFactsRevision)
            backendState = backendState.withLoadedProfile(
                profile = homeData.profile,
                fallbackId = homeData.session.userId,
                preserveCurrent = profileRevision != profileRevisionAtStart,
            ).copy(
                isLoading = false,
                diamondBalance = if(applyWallet) (if(walletAccepted)homeData.currency?.diamondBalance else walletFallback.available()) ?: backendState.diamondBalance else backendState.diamondBalance,
                diamondBalanceKnown = if(applyWallet)walletAccepted else backendState.diamondBalanceKnown,
                videoTemplates = if (applyStartupVideo) homeData.videoTemplates else backendState.videoTemplates,
                imageTemplates = if (applyStartupImage) homeData.imageTemplates else backendState.imageTemplates,
                videoTemplatePage = if (applyStartupVideo) homeData.videoTemplatePage else backendState.videoTemplatePage,
                videoTemplatesHasMore = if (applyStartupVideo) homeData.videoTemplatesHasMore else backendState.videoTemplatesHasMore,
                imageTemplatePage = if (applyStartupImage) homeData.imageTemplatePage else backendState.imageTemplatePage,
                imageTemplatesHasMore = if (applyStartupImage) homeData.imageTemplatesHasMore else backendState.imageTemplatesHasMore,
                videoTemplatesLoading = if (applyStartupVideo) false else backendState.videoTemplatesLoading,
                imageTemplatesLoading = if (applyStartupImage) false else backendState.imageTemplatesLoading,
                videoTemplateErrorMessage = if (applyStartupVideo) {
                    homeData.videoTemplateErrorMessage?.let {
                        context.diagnosticMessage(apiEnvelopeUserMessage(it, videoTemplatesFallback),
                            if (homeData.videoTemplateSessionUnavailable) "E-207" else "E-501")
                    }
                } else {
                    backendState.videoTemplateErrorMessage
                },
                imageTemplateErrorMessage = if (applyStartupImage) {
                    homeData.imageTemplateErrorMessage?.let {
                        context.diagnosticMessage(apiEnvelopeUserMessage(it, imageTemplatesFallback),
                            if (homeData.imageTemplateSessionUnavailable) "E-207" else "E-501")
                    }
                } else {
                    backendState.imageTemplateErrorMessage
                },
            )
        } catch (_: TimeoutCancellationException) {
            if (attributionRuntime != null && gateTargetAtStart != attributionRuntime.currentGateTarget()) return@LaunchedEffect
            backendState = backendState.copy(isLoading = false, errorMessage = "Backend unavailable", videoTemplatesLoading = false, imageTemplatesLoading = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (attributionRuntime != null && (gateRevisionAtStart != attributionRuntime.homeGateRevision.value ||
                    gateTargetAtStart != attributionRuntime.currentGateTarget())) return@LaunchedEffect
            val rawMessage = error.message ?: "Backend unavailable"
            val applyStartupVideo = videoRequestSerialAtStart == videoTemplateRequestSerial
            val applyStartupImage = imageRequestSerialAtStart == imageTemplateRequestSerial
            backendState = backendState.copy(
                isLoading = false,
                errorMessage = rawMessage,
                videoTemplatesLoading = if (applyStartupVideo) false else backendState.videoTemplatesLoading,
                imageTemplatesLoading = if (applyStartupImage) false else backendState.imageTemplatesLoading,
                videoTemplateErrorMessage = if (applyStartupVideo) {
                    context.diagnosticMessage(operationUserMessage(error, videoTemplatesFallback), businessOperationDiagnostic(error, "E-501"))
                } else {
                    backendState.videoTemplateErrorMessage
                },
                imageTemplateErrorMessage = if (applyStartupImage) {
                    context.diagnosticMessage(operationUserMessage(error, imageTemplatesFallback), businessOperationDiagnostic(error, "E-501"))
                } else {
                    backendState.imageTemplateErrorMessage
                },
            )
        }
    }

    LaunchedEffect(destination, taskHistoryRefreshSerial) {
        if (destination != ImageToVideoDestination.MyTasks) return@LaunchedEffect
        if (selectedResultTask != null) return@LaunchedEffect
        val refreshSerialAtStart = taskHistoryRefreshSerial
        fun currentHistoryRequest() = isActive && refreshSerialAtStart == taskHistoryRefreshSerial && destination == ImageToVideoDestination.MyTasks
        val shouldPollUnfinished = shouldRefreshUnfinishedTaskStatus
        shouldRefreshUnfinishedTaskStatus = false
        try {
            if (!currentHistoryRequest() || !ownsTaskSession()) return@LaunchedEffect
            if (shouldPollUnfinished) {
                sessionTasks.filterNot { it.isFinished }.forEach { trackedTask ->
                    if (!currentHistoryRequest() || !ownsTaskSession()) return@LaunchedEffect
                    val response = try { repository.getVisualGenerationTask(trackedTask.taskId) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { null }
                    if (!currentHistoryRequest() || !ownsTaskSession()) return@LaunchedEffect
                    response?.toTrackedGenerationTask(trackedTask.title, previous = trackedTask)
                        ?.let(::applyTrackedGenerationTaskUpdate)
                }
            }
            val resources = repository.generatedResources()
            if (!currentHistoryRequest() || !ownsTaskSession()) return@LaunchedEffect
            val historyTasks = resources.items.map { resource ->
                resource.toTrackedGenerationTask(defaultTaskTitle)
            }
            serverHistoryTasks = historyTasks
            taskHistoryAcceptedRevision++
            taskHistoryPage = resources.page
            taskHistoryHasMore = resources.hasMore
            taskHistoryPaginationError = null
            historyTasks.forEach { historyTask ->
                if (sessionTasks.any { it.taskId == historyTask.taskId && !it.isFinished }) {
                    sessionTasks = upsertTrackedGenerationTask(sessionTasks, historyTask)
                }
            }
            taskHistoryError = null
            isLoadingTaskHistory = false
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (!currentHistoryRequest() || !ownsTaskSession()) return@LaunchedEffect
            taskHistoryError = context.diagnosticMessage(
                operationUserMessage(error, context.getString(R.string.task_history_load_error)),
                businessOperationDiagnostic(error, "E-501"),
            )
            isLoadingTaskHistory = false
        }
    }

    LaunchedEffect(destination, selectedNavigation, subscriptionRefreshRevision, startupSession.epoch) {
        if (destination != ImageToVideoDestination.Templates) return@LaunchedEffect
        try {
            refreshVipMembership()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Unknown membership must not be presented as non-VIP.
        }
    }

    LaunchedEffect(destination, selectedNavigation, topUpRefreshSerial) {
        if (destination != ImageToVideoDestination.Templates || selectedNavigation != 2) return@LaunchedEffect
        val refreshSerial = topUpRefreshSerial
        refreshDiamondBalance()
        topUpState = TopUpUiState(
            isLoading = true,
            diamondBalance = backendState.diamondBalance,
        )
        val currencyRevisionAtStart=diamondBalanceRefreshSerial
        try {
            val catalog = repository.storeCatalog()
            if(!ownsTaskSession())return@LaunchedEffect
            val catalogBalance = catalog.userInfo?.currentDiamond ?: backendState.diamondBalance
            val updated = applyCurrencyBalanceSnapshotIfCurrent(
                responseSerial=currencyRevisionAtStart,
                latestSerial=diamondBalanceRefreshSerial,
                backendState = backendState,
                topUpState = TopUpUiState(
                    catalog = catalog,
                    diamondBalance = catalogBalance,
                ),
                diamondBalance = catalogBalance,
                // Catalog parsing defaults a missing balance to zero; only currency snapshots prove it.
                balanceKnown = false,
            )
            backendState = updated.backendState
            topUpState = updated.topUpState
            topUpPaymentController.retainAvailableProducts(catalog.products, catalog.userInfo)

        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            topUpState = TopUpUiState(
                errorMessage = context.diagnosticMessage(operationUserMessage(
                    error,
                    context.getString(R.string.top_up_error),
                ), businessOperationDiagnostic(error, "E-501")),
                diamondBalance = backendState.diamondBalance,
            )
        }
    }

    LaunchedEffect(topUpPaymentController.state, topUpPaymentController.checkoutState) {
        if (topUpPaymentController.checkoutState != TopUpCheckoutState.Idle) return@LaunchedEffect
        when (val route = topUpPaymentController.state) {
            is TopUpPurchaseState.OfficialReady -> {
                val activity = localContext as? Activity
                if (activity == null) topUpPaymentController.onCheckoutLaunchError("Activity unavailable")
                else topUpPaymentViewModel.launchOfficial(activity, route)
            }
            else -> Unit
        }
    }

    LaunchedEffect(topUpPaymentController.thirdPartyLaunchSerial) {
        val route = topUpPaymentController.claimThirdPartyLaunch() ?: return@LaunchedEffect
        if (route.openMode == "external_browser") {
            // Some device browsers use a non-fullscreen activity window. Hide the
            // live recharge sheet while the external checkout is in the foreground.
            externalCheckoutActive = true
            val opened = runCatching {
                localContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(route.paymentUrl)))
            }.isSuccess
            if (!opened) {
                externalCheckoutActive = false
                topUpPaymentController.onCheckoutLaunchError("Unable to open checkout")
                return@LaunchedEffect
            }
        }
        topUpPaymentController.openThirdParty(route)
    }

    LaunchedEffect(topUpPaymentController.checkoutState, externalCheckoutActive) {
        val terminal = topUpPaymentController.checkoutState is TopUpCheckoutState.Failed ||
            topUpPaymentController.checkoutState == TopUpCheckoutState.Cancelled ||
            topUpPaymentController.checkoutState == TopUpCheckoutState.UserCancelled ||
            topUpPaymentController.checkoutState == TopUpCheckoutState.TimedOut ||
            topUpPaymentController.checkoutState is TopUpCheckoutState.Succeeded
        if (externalCheckoutActive && terminal) externalCheckoutActive = false
    }

    LaunchedEffect(topUpPaymentController.successSerial) {
        if (topUpPaymentController.successSerial > 0) {
            delay(1_200L)
            completeTopUpSuccess(refreshBalance = { refreshRechargeBalance() }) {
                val returnRoute = routeAfterTopUpSuccess(pendingTopUpReturnRoute())
                if (returnRoute != null) {
                    setPendingTopUpReturnRoute(null)
                    selectedNavigation = returnRoute.selectedNavigation
                    selectedResultTask = null
                    destination = returnRoute.destination
                    if(returnRoute.destination == ImageToVideoDestination.UploadPhoto) selectedGenerationTemplate?.let { generationEvents.event(it.analyticsContext(),"face_swap_coin_buy_success_back",mapOf("source" to "coin_buy_success_back")) }
                    if (returnRoute.destination == ImageToVideoDestination.ShortDramaPlayer) dramaViewModel.rechargeSucceeded()
                }
                topUpPaymentController.acknowledgeLegacySuccess()
            }
        }
    }

    LaunchedEffect(topUpPaymentController.rechargeRefreshSerial) {
        if (topUpPaymentController.rechargeRefreshSerial > 0) {
            refreshDiamondBalance()
        }
    }

    sessionTasks.filterNot { it.isFinished }.forEach { trackedTask ->
        key(trackedTask.taskId) {
            LaunchedEffect(trackedTask.taskId) {
                pollGenerationTaskUntilFinished(
                    initialTask = trackedTask,
                    waitForNextPoll = { intervalSeconds -> delay(intervalSeconds * 1_000L) },
                    fetch = { taskId ->
                        if (!ownsTaskSession()) throw CancellationException("Task account changed")
                        val response = repository.getVisualGenerationTask(taskId)
                        if (!ownsTaskSession()) throw CancellationException("Task account changed")
                        response
                    },
                    onUpdate = { updatedTask ->
                        applyTrackedGenerationTaskUpdate(updatedTask)
                    },
                )
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (topUpPaymentController.checkoutState is TopUpCheckoutState.Succeeded) {
                topUpPaymentController.retryVisibleSuccess()
            } else {
                val maxAttempts = if (topUpPaymentViewModel.hasPendingLegacyOrder()) 20 else 1
                val reconciled = reconcileLegacyWalletWithRetry(
                    maxAttempts = maxAttempts,
                    waitBeforeRetry = { delay(it) },
                    loadTransactions = {
                        val evidence=repository.walletTransactionEvidence(pageSize=20)
                        if(!ownsTaskSession())throw CancellationException("Wallet owner changed")
                        topUpPaymentViewModel.reconcileWalletEvidence(evidence)
                        evidence.transactions.also { transactions ->
                            if (selectedNavigation == 2) {
                                topUpState = topUpState.copy(transactions = transactions.take(5))
                            }
                        }
                    },
                    reconcileOrderIds = topUpPaymentViewModel::reconcileLegacyWalletTransactions,
                )
                if (!reconciled) refreshDiamondBalance()
            }
            awaitCancellation()
        }
    }
    DisposableEffect(lifecycleOwner, topUpPaymentController) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) topUpPaymentController.onHostPaused()
            if (event == Lifecycle.Event.ON_RESUME) {
                topUpPaymentController.onHostResumed()
                subscriptionRefreshRevision++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val liveRoomContext = liveViewModel.room?.analyticsProperties().orEmpty()
    val trackedPage = when {
        showLiveHistory || showDramaHistory -> null // Child history screens own page lifecycle.
        destination == ImageToVideoDestination.Templates && renderedNavigation == 4 -> null // Discovery owns home/rank/all pages.
        liveViewModel.room != null -> "live_room"
        showWalletRecords -> "records"
        showTemplateSubscription -> "subscription"
        else -> analyticsPageName(destination, selectedNavigation, selectedResultTask != null)
    }
    TrackAnalyticsPage(
        pageName = trackedPage, tracker = analytics,
        ready = when(trackedPage) { "purchase" -> !topUpState.isLoading && topUpState.catalog != null; "profile" -> !backendState.isLoading; else -> true }, userId = startupSession.userId,
        product = trackedPage in setOf("home", "live", "profile", "records", "live_room", "purchase", "short_drama_player"),
        parameters = buildMap {
            put("page_variant", when(trackedPage) { "live_room" -> "live_room"; "short_drama_player" -> "short_drama_player"; "records" -> "record"; "profile" -> "my"; else -> "tabs" })
            put("source", when(trackedPage) { "profile" -> profileEntrySource ?: "home_setting"; "purchase" -> topUpEntrySource; "live_room" -> liveEntrySource; else -> liveSource() })
            if (trackedPage == "live_room") putAll(liveRoomContext)
            if (trackedPage == "purchase") put("entry_source", topUpEntrySource)
            if (trackedPage == "subscription") { put("trigger", subscriptionEntrySource); put("entry_source", subscriptionEntrySource) }
        },
    )
    TrackLiveSheetExposure(liveSheetId.takeIf { liveViewModel.room != null }, analytics, startupSession.userId,
        ready = !externalCheckoutActive && !topUpState.isLoading && topUpState.catalog != null, parameters = liveViewModel.room?.rechargeProperties() ?: liveRoomContext)

    TrackCoinShopExit(
        visit = when {
            liveSheetId != null && liveViewModel.room != null -> liveSheetId
            destination == ImageToVideoDestination.Templates && selectedNavigation == 2 -> "coin_page"
            else -> null
        },
        tracker = analytics, owner = startupSession.userId, controller = topUpPaymentController,
        properties = if(liveSheetId != null) liveViewModel.room?.rechargeProperties().orEmpty() + mapOf("source" to "live_room")
            else generationCommerceContext() + mapOf("source" to topUpEntrySource),
    )

    TrackDramaCommercePresentation(
        analytics = dramaAnalytics,
        subscriptionTrigger = subscriptionEntrySource.takeIf {
            (showTemplateSubscription || destination == ImageToVideoDestination.Subscription) &&
                it in setOf("short", "short_drama_vip", "short_drama_preview")
        },
        coinTrigger = topUpEntrySource.takeIf {
            destination == ImageToVideoDestination.Templates && renderedNavigation == 2 && it == "short_drama_unlock"
        },
    )

    BackHandler(destination == ImageToVideoDestination.Templates && selectedNavigation == 3) {
        profileEntrySource = null
        selectedNavigation = settingsReturnNavigation
    }

    BackHandler(shouldHandleTopUpBack(destination,selectedNavigation,pendingTopUpReturnRoute())) {
        val route = pendingTopUpReturnRoute()
        if (route != null) { selectedNavigation = route.selectedNavigation; destination = route.destination; setPendingTopUpReturnRoute(null) }
    }

    CompositionLocalProvider(LocalShortMenuVisible provides shortMenuEnabled, LocalLiveMenuVisible provides liveMenuEnabled, LocalDramaAnalytics provides dramaAnalytics, LocalLiveAnalytics provides liveAnalytics, LocalLiveSource provides liveSource()) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF10102A), AchatDeepNavy, Color(0xFF110718)),
                ),
            ),
    ) {
        BackgroundGlow()
        if (showLiveHistory) {
            key("live-history:$dramaOwnerKey") { LiveHistoryScreen(liveGateway,onBack={showLiveHistory=false}, source=liveEntrySource) }
            return@Box
        }
        if (showDramaHistory) {
            key(dramaOwnerKey) { DramaHistoryScreen(homeFeedGateway,onBack={showDramaHistory=false},source=dramaHistorySource,onOpen={id,episode ->
                dramaNavigationSerial++;selectedDramaId=id;selectedDramaEpisodeId=episode;showDramaHistory=false;destination=ImageToVideoDestination.ShortDramaPlayer
            }) }
            return@Box
        }
        if (homeHasBeenOpened) {
            key(homeGateRevision) { ZorvHomeFeed(
                gateway = homeFeedGateway,
                balance = backendState.diamondBalance, isVip = backendState.isVip,
                playbackEnabled = !showTemplateSubscription,
                visible = destination == ImageToVideoDestination.Templates && renderedNavigation == 0 && liveViewModel.room == null,
                playbackViewModel = dramaViewModel, ownerKey = dramaOwnerKey, userId = startupSession.userId,
                feedViewModel = homeFeedViewModel,
                onOpenLive = { item -> openLivePersona(LivePersona(item.resourceId, item.title, item.coverUrl), "home") },
                onOpenDrama = { dramaAnalytics.entrySource="home_short_drama"; dramaAnalytics.dramaId=it;
                    dramaNavigationSerial++; selectedDramaId = it; selectedDramaEpisodeId=null; destination = ImageToVideoDestination.ShortDramaPlayer },
                statusContent = { AttributionProfileRetry(authViewModel.attributionProfileRetryRequired, authViewModel::retryProfileRefresh) },
                onSettings = { navigateFromBottomNavigation(3) },
                onSubscription = ::navigateFromVipBadge, onBalance = ::navigateFromBalanceBadge,
                onPreviewSubscription = { dramaAnalytics.source="home"; dramaAnalytics.entrySource="home_short_drama"; subscriptionEntrySource="short_drama_preview";
                    beginSubscriptionReturn(dramaId=dramaAnalytics.dramaId,nextEpisodeId=dramaAnalytics.episodeId);showTemplateSubscription=true },
                onPreviewTopUp = { dramaAnalytics.source="home"; dramaAnalytics.entrySource="home_short_drama"; navigateToDramaTopUp(::navigateToBalanceRecharge) },
                onPreviewWatch = { drama, episode, amount, sufficient ->
                    dramaAnalytics.source="home"; dramaAnalytics.entrySource="home_short_drama"; dramaAnalytics.dramaId=drama; dramaAnalytics.episodeId=episode
                    dramaNavigationSerial++; selectedDramaId=drama; selectedDramaEpisodeId=episode
                    val controller=dramaViewModel.bind(dramaOwnerKey,startupSession.userId,drama,homeFeedGateway,analytics=dramaAnalytics,analyticsPage="short_drama_player")
                    dramaViewModel.openRequest(controller,"$dramaOwnerKey:$dramaNavigationSerial",drama,episode,
                        confirmedAmount=amount.takeIf { sufficient })
                    destination=ImageToVideoDestination.ShortDramaPlayer
                    if(!sufficient) { navigateToDramaTopUp(::navigateToTopUpForInsufficientBalance) }
                },
                tracker = analytics, analyticsUserId = startupSession.userId,
                onNavigation = ::navigateFromBottomNavigation, onUse = ::useTemplate,
                onExpose = { template, position ->

                },
            ) }
        }
        when (destination) {
            ImageToVideoDestination.Templates -> {
                if (renderedNavigation == 6) {
                    LiveCatalogScreen(
                        liveViewModel.personas.map { LivePersonaUi(it.id,it.name,it.avatarUrl,it.description,it.badge,it.previewVideoUrl) },
                        liveViewModel.loading, liveViewModel.error?.let { context.getString(R.string.live_request_error) },
                        liveViewModel.hasMore, emptyList(), null, onCategory = {},
                        refreshing = liveViewModel.refreshing, refreshRevision = liveViewModel.refreshRevision,
                        active = liveViewModel.room == null && !showLiveHistory && !showDramaHistory,
                        onRetry = liveViewModel::retry,
                        onRefresh = liveViewModel::refresh, onMore = liveViewModel::more,
                        onOpen = { item -> liveViewModel.personas.firstOrNull { it.id == item.id }?.let { openLivePersona(it, "live") } },
                        onBalance = ::navigateFromBalanceBadge, onProfile = { navigateFromBottomNavigation(3) },
                        balance = backendState.diamondBalance, bottomBar = { BottomNavigation(6,::navigateFromBottomNavigation) },
                    )
                } else if (renderedNavigation == 4) {
                    dramaSaveableState.SaveableStateProvider("short:$dramaOwnerKey") { ShortDramaDiscoveryScreen(homeFeedGateway, backendState.diamondBalance, backendState.isVip,
                        onSettings={navigateFromBottomNavigation(3)},onSubscription=::navigateFromVipBadge,onBalance=::navigateFromBalanceBadge,
                        onNavigation=::navigateFromBottomNavigation,onHistory={
                            dramaHistorySource="short"

                            showDramaHistory=true
                        },
                        onOpen={id,episode -> dramaAnalytics.dramaId=id;dramaAnalytics.episodeId=episode;dramaNavigationSerial++;selectedDramaId=id;selectedDramaEpisodeId=episode;destination=ImageToVideoDestination.ShortDramaPlayer},
                        detailGateway=homeFeedGateway,
                        onBannerSubscription={ dramaId ->
                            subscriptionReturnDestination=ImageToVideoDestination.Templates
                            subscriptionEntrySource="short"
                            beginSubscriptionReturn(dramaId=dramaId)
                            destination=ImageToVideoDestination.Subscription
                        }) }
                } else if (renderedNavigation != 0) {
                    TemplateBrowserScreen(
                        tracker = analytics, analyticsUserId = startupSession.userId, requestStartedAt = videoRequestStartedAt,
                        onWatchHistory = {
                            dramaHistorySource=liveSource()

                            showDramaHistory=true
                        },
                        onLiveHistory = {
                            liveEntrySource=liveSource()

                            showLiveHistory=true
                        },
                        onRecordsVisibilityChanged = { showWalletRecords=it },
                        topUpShowVipBadge = topUpEntrySource != "short_drama_unlock",
                        loadDiamondHistory = {
                            if (!ownsTaskSession()) throw CancellationException("Session changed")
                            val records = repository.walletTransactions(page = it, pageSize = 20)
                            if (!ownsTaskSession()) throw CancellationException("Session changed")
                            records
                        },
                        currentTemplate = currentTemplate,
                        isPlaying = !showTemplateSubscription,
                        selectedNavigation = selectedNavigation,
                        homeTaskBadges = homeTaskBadges,
                        onMoveTemplate = ::moveTemplate,
                        onTemplatePageSelected = { page ->
                            currentTemplate = page
                            templateEdgeHintRes = null
                        },
                        onTemplateExpose = { template, position ->

                        },
                        onUseTemplate = ::useTemplate,
                        onConversationLog = ::openMyTasks,
                        onFeedback = { destination = ImageToVideoDestination.Feedback },
                        onSubscription = ::navigateFromVipBadge,
                        onLogout = { performAccountAction(false) },
                        onDeleteAccount = { deleteDialogOpen = true; accountActionError = null },
                        accountActionBusy = accountActionBusy,
                        accountActionError = accountActionError,
                        onEditName = { destination = ImageToVideoDestination.EditName },
                        onEditAvatar = ::openAvatarPicker,
                        isAvatarSaving = profileEditingController.avatarSaving,
                        localProfileAvatarUri = localProfileAvatarUri,
                        onTemplateRetry = ::retryTemplates,
                        attributionProfileRetryRequired = authViewModel.attributionProfileRetryRequired,
                        onAttributionProfileRetry = authViewModel::retryProfileRefresh,
                        onLoadMoreTemplates = ::loadNextTemplatePage,
                        onNavigationSelect = ::navigateFromBottomNavigation,
                        selectedProductId = topUpPaymentController.selectedProductId,
                        productSelectionEnabled = !topUpPaymentController.productSelectionLocked && !topUpPaymentController.operationBusy,
                        purchaseOperationBusy = topUpPaymentController.operationBusy,
                        canResumeOfficialReady = topUpPaymentController.canResumeOfficialReady,
                        topUpState = topUpState,
                        purchaseState = topUpPaymentController.state,
                        checkoutState = topUpPaymentController.checkoutState,
                        isReconciling = topUpPaymentController.reconciliationCount > 0,
                        onProductSelect = ::selectCoinPackage,
                        onPreparePayment = {
                            (localContext as? Activity)?.let { topUpPaymentController.prepare(it, topUpEntrySource, topUpOrderContext ?: orderTriggerContext(topUpEntrySource), topUpBusinessSource) }
                        },
                        onTopUpRetry = { topUpRefreshSerial += 1 },
                        onBalanceClick = ::navigateFromBalanceBadge,
                        edgeHint = templateEdgeHint,
                        onEdgeHintDismiss = { messageId ->
                            if (templateEdgeHintSerial.toLong() == messageId) {
                                templateEdgeHintRes = null
                            }
                        },
                        backendState = backendState,
                    )
                }
            }

            ImageToVideoDestination.Subscription -> {
                val returnVisit=subscriptionReturnVisit
                SubscriptionRoute(repository = repository, trigger = subscriptionEntrySource, isVip = backendState.isVip,
                    analyticsContext = returnVisit?.context().orEmpty(),returnVisit=returnVisit,isCurrentVisit={subscriptionVisitIsCurrent(returnVisit)},
                    onBack = { order -> destination = subscriptionReturnDestination;finishSubscriptionReturn(returnVisit,order) })
            }

            ImageToVideoDestination.ShortDramaPlayer -> {
                val drama = selectedDramaId
                if (drama != null) ShortDramaPlayerRoute(drama, startupSession.userId, dramaOwnerKey, homeFeedGateway, dramaViewModel,
                    onBack = { refreshDiamondBalance(); dramaViewModel.release(); selectedDramaEpisodeId=null; destination = ImageToVideoDestination.Templates; selectedNavigation = if(shortMenuEnabled)4 else 0 },
                    preferredEpisodeId = selectedDramaEpisodeId, requestId = "$dramaOwnerKey:$dramaNavigationSerial",
                    balance = backendState.diamondBalance,
                    analyticsBalanceKnown = backendState.diamondBalanceKnown,
                    onSubscription = {
                        subscriptionReturnDestination = ImageToVideoDestination.ShortDramaPlayer
                        subscriptionEntrySource = "short_drama_vip"
                        beginSubscriptionReturn(dramaId=dramaAnalytics.dramaId,nextEpisodeId=dramaAnalytics.episodeId)
                        destination = ImageToVideoDestination.Subscription
                    },
                    onTopUp = { navigateToDramaTopUp(::navigateToTopUpForInsufficientBalance) })
            }

            ImageToVideoDestination.UploadPhoto -> {
                UploadPhotoScreen(
                    selectedNavigation = selectedNavigation,
                    onBack = { destination = ImageToVideoDestination.Templates },
                    onNavigationSelect = ::navigateFromBottomNavigation,
                    onInsufficientBalanceTopUp = ::navigateToTopUpForInsufficientBalance,
                    diamondBalance = backendState.diamondBalance,
                    balanceSnapshot = walletFallback::available,
                    loadGenerationBalance = ::loadGenerationWallet,
                    walletFallback = walletFallback,
                    analyticsVipStatus = backendState.isVip,
                    selectedTemplate = selectedGenerationTemplate,
                    previewActive = !showTemplateSubscription,
                    checkVipMembership = ::refreshVipMembership,
                    onVipRequired = {
                        selectedGenerationTemplate?.let { openTemplateSubscription(it) }
                        screenScope.launch {
                            try { refreshVipMembership() }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { /* Keep unknown entitlement and the retryable paywall. */ }
                        }
                    },
                    trackedTasks = sessionTasks,
                    onTaskCreated = ::handleGenerationTaskCreated,
                    onBalanceClick = ::navigateFromBalanceBadge,
                    analytics = analytics,
                    analyticsUserId = backendState.profileId,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            ImageToVideoDestination.MyTasks -> {
                val resultTask = selectedResultTask
                if (resultTask != null) {
                    GenerationResultScreen(
                        task = resultTask,
                        onBack = { selectedResultTask = null },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    creationsSaveableState.SaveableStateProvider("my-creations") {
                    MyTasksScreen(
                        tasks = trackedTasks,
                        isLoading = isLoadingTaskHistory,
                        errorMessage = taskHistoryError,
                        onBack = { destination = ImageToVideoDestination.Templates },
                        onOpenTask = ::openGenerationResult,
                        onRefresh = { refreshMyTasks(pollUnfinishedTasks = true) },
                        refreshRevision = taskHistoryAcceptedRevision,
                        active = liveViewModel.room == null && !showLiveHistory && !showDramaHistory,
                        hasMore = taskHistoryHasMore,
                        paginationLoading = taskHistoryPaginationLoading,
                        paginationError = taskHistoryPaginationError,
                        onLoadMore = ::loadMoreMyTasks,
                        modifier = Modifier.fillMaxSize(),
                    )
                    }
                }
            }

            ImageToVideoDestination.Feedback -> {
                FeedbackScreen(
                    onBack = { destination = ImageToVideoDestination.Templates },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            ImageToVideoDestination.EditName -> {
                BackHandler {
                    if (!profileEditingController.nameSaving) {
                        profileEditingController.clearNameError()
                        destination = ImageToVideoDestination.Templates
                    }
                }
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().clearAndSetSemantics { }) {
                        MeScreen(
                            selectedNavigation = 3,
                            onConversationLog = ::openMyTasks,
                            onFeedback = { destination = ImageToVideoDestination.Feedback },
                            onSubscription = ::navigateFromVipBadge,
                            onLogout = {},
                            onDeleteAccount = {},
                            accountActionBusy = true,
                            accountActionError = null,
                            onEditName = {},
                            onEditAvatar = ::openAvatarPicker,
                            isAvatarSaving = profileEditingController.avatarSaving,
                            isVip = backendState.isVip,
                            profileName = backendState.profileName,
                            profileId = backendState.profileId,
                            profileAvatarUrl = backendState.profileAvatarUrl,
                            localProfileAvatarUri = localProfileAvatarUri,
                            diamondBalance = backendState.diamondBalance,
                            onNavigationSelect = ::navigateFromBottomNavigation,
                            onBalanceClick = ::navigateFromBalanceBadge,
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.68f))
                            .semantics {
                                contentDescription = context.getString(R.string.dismiss_name_editor_description)
                            }
                            .clickable(enabled = !profileEditingController.nameSaving) {
                                profileEditingController.clearNameError()
                                destination = ImageToVideoDestination.Templates
                            },
                    )
                    NameEditorSheet(
                        currentName = backendState.profileName,
                        isSaving = profileEditingController.nameSaving,
                        errorMessage = profileEditingController.nameError,
                        onInputChanged = profileEditingController::clearNameError,
                        onClose = {
                            if (!profileEditingController.nameSaving) {
                                profileEditingController.clearNameError()
                                destination = ImageToVideoDestination.Templates
                            }
                        },
                        onSave = profileEditingController::saveName,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
        TransientMessageHost(
            message = profileMessage,
            onDismiss = { messageId ->
                if (profileMessage?.id == messageId) profileMessage = null
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 82.dp),
        )
        liveViewModel.room?.let { controller ->
            LiveRoomRoute(controller, onLeave = {
                liveSheetId?.let(topUpPaymentController::revokeLivePresentation)
                liveSheetId = null; liveViewModel.leave(); refreshDiamondBalance()
            }, onRecharge = {
                if (liveSheetId == null) {
                    val sheet = java.util.UUID.randomUUID().toString()
                    liveSheetId = sheet; liveSheetOrderKey = null
                    controller.rechargeOpened()
                    topUpPaymentController.bindLivePresentation(sheet) {
                        liveSheetId == sheet && liveViewModel.room === controller
                    }
                }
            }, rechargeVisible = liveSheetId != null || externalCheckoutActive, rating = liveViewModel.selectedPersona?.rating?.toString(),
                ratingCount = liveViewModel.selectedPersona?.ratingCount, source = liveEntrySource,
                availableBalance = backendState.liveAvailableBalance())
        }
        if (liveSheetId != null && !externalCheckoutActive && liveViewModel.room != null) {
            val controller = liveViewModel.room!!
            val catalog = topUpState.catalog
            LiveRechargeSheet(
                checkoutVisible = topUpPaymentController.checkoutVisible &&
                    (topUpPaymentController.state as? TopUpPurchaseState.ThirdPartyReady)?.openMode == "webview",
                products = catalog?.products.orEmpty().filter { it.canDisplayForPurchase(catalog?.userInfo) }.mapIndexed { index, product ->
                    val pack = product.toCreditPackPresentation(catalog?.userInfo,index)
                    LiveRechargeProductUi(pack.id,pack.credits.toLong(),(pack.bonus?:0).toLong(),pack.price)
                }, selectedId = topUpPaymentController.selectedProductId,
                loading = topUpState.isLoading,
                busy = topUpPaymentController.operationBusy || topUpPaymentController.state is TopUpPurchaseState.Preparing,
                selectionLocked = topUpPaymentController.productSelectionLocked,
                checkStatus = topUpPaymentController.checkoutState is TopUpCheckoutState.AwaitingPayment ||
                    (topUpPaymentController.checkoutState as? TopUpCheckoutState.Failed)?.actionRes == R.string.top_up_check_payment_status,
                error = topUpState.errorMessage,
                status = when (topUpPaymentController.checkoutState) {
                    is TopUpCheckoutState.AwaitingPayment, TopUpCheckoutState.Launching -> context.getString(R.string.top_up_payment_waiting)
                    is TopUpCheckoutState.Failed -> (topUpPaymentController.checkoutState as? TopUpCheckoutState.Failed)?.let { failed ->
                        failed.messageRes?.let { diagnosticString(context.getString(it,*failed.messageArgs.toTypedArray()),topUpFailureDiagnosticCode(it)) }
                    } ?: context.getString(R.string.live_request_error)
                    else -> null
                }, onSelect = ::selectCoinPackage,
                onBuy = { (localContext as? Activity)?.let { topUpPaymentController.prepare(it,"live_room", orderTriggerContext("live_room", popup = "coin_recharge", details = controller.rechargeProperties())) } },
                onClose = {
                    liveSheetId?.let(topUpPaymentController::revokeLivePresentation); liveSheetId = null
                    controller.rechargeDismissed()
                }, onRetry = { liveSheetRefresh++ },
            )
        }
        val thirdPartyRoute = topUpPaymentController.state as? TopUpPurchaseState.ThirdPartyReady
        if (thirdPartyRoute != null && thirdPartyRoute.openMode == "webview" &&
            topUpPaymentController.checkoutVisible
        ) {
            ThirdPartyCheckoutOverlay(
                route = thirdPartyRoute,
                onLoaded = { url, htmlExcerpt ->
                    topUpPaymentController.onThirdPartyPageLoaded(thirdPartyRoute, url, htmlExcerpt)
                },
                onError = { url, message -> topUpPaymentController.onThirdPartyPageError(thirdPartyRoute, url, message) },
                onClose = { topUpPaymentController.closeThirdParty(thirdPartyRoute) },
                onRetry = { topUpPaymentController.retryPayment(thirdPartyRoute) },
                onExpired = { topUpPaymentController.expireThirdParty(thirdPartyRoute) },
                recoveryMessageRes = (topUpPaymentController.checkoutState as? TopUpCheckoutState.Failed)
                    ?.takeIf { it.recoverable }?.messageRes,
                recoveryActionRes = (topUpPaymentController.checkoutState as? TopUpCheckoutState.Failed)
                    ?.takeIf { it.recoverable }?.actionRes,
            )
        }
        if (showTemplateSubscription) {
            androidx.compose.material3.Surface(modifier = Modifier.fillMaxSize(), color = Color.Transparent) {
                val returnVisit=subscriptionReturnVisit
                SubscriptionRoute(repository, subscriptionEntrySource, backendState.isVip,
                    onBack = { order -> showTemplateSubscription = false;finishSubscriptionReturn(returnVisit,order) }, templateEntry = true,
                    analyticsContext = returnVisit?.context().orEmpty(),returnVisit=returnVisit,isCurrentVisit={subscriptionVisitIsCurrent(returnVisit)})
            }
        }
        if (deleteDialogOpen) {
            DeleteAccountDialog(
                busy = accountActionBusy,
                error = accountActionError,
                onDismiss = { deleteDialogOpen = false; accountActionError = null },
                onConfirm = { performAccountAction(true) },
            )
        }
    }
    }
}

@Composable
private fun TemplateBrowserScreen(
    tracker: yumo.achat.core.analytics.EventTracker, analyticsUserId: String?, requestStartedAt: Long?,
    currentTemplate: Int,
    isPlaying: Boolean,
    selectedNavigation: Int,
    homeTaskBadges: List<HomeTaskStatusBadge>,
    selectedProductId: String?,
    productSelectionEnabled: Boolean,
    purchaseOperationBusy: Boolean = false,
    canResumeOfficialReady: Boolean = false,
    topUpState: TopUpUiState,
    purchaseState: TopUpPurchaseState,
    checkoutState: TopUpCheckoutState,
    isReconciling: Boolean,
    onMoveTemplate: (TemplateFeedDirection, Int) -> Unit,
    onTemplatePageSelected: (Int) -> Unit,
    onTemplateExpose: (SelectedGenerationTemplate, Int) -> Unit,
    onUseTemplate: (SelectedGenerationTemplate?) -> Unit,
    onConversationLog: () -> Unit,
    onFeedback: () -> Unit,
    onSubscription: () -> Unit,
    onLogout: () -> Unit,
    onDeleteAccount: () -> Unit,
    accountActionBusy: Boolean,
    accountActionError: String?,
    onEditName: () -> Unit,
    onEditAvatar: () -> Unit,
    isAvatarSaving: Boolean,
    localProfileAvatarUri: Uri?,
    onTemplateRetry: (TemplateSection) -> Unit,
    onLoadMoreTemplates: (TemplateSection) -> Unit,
    onNavigationSelect: (Int) -> Unit,
    onProductSelect: (String) -> Unit,
    onPreparePayment: () -> Unit,
    onTopUpRetry: () -> Unit,
    onBalanceClick: () -> Unit,
    edgeHint: TransientMessage?,
    onEdgeHintDismiss: (Long) -> Unit,
    backendState: AchatBackendUiState,
    attributionProfileRetryRequired: Boolean = false,
    onAttributionProfileRetry: () -> Unit = {},
    loadDiamondHistory: suspend (Int) -> List<yumo.achat.core.backend.WalletTransaction>,
    onWatchHistory: () -> Unit = {},
    onLiveHistory: () -> Unit = {},
    topUpShowVipBadge: Boolean = true,
    onRecordsVisibilityChanged: (Boolean) -> Unit = {},
) {
    if (selectedNavigation == 2) {
        TopUpScreen(
            selectedNavigation = selectedNavigation,
            selectedProductId = selectedProductId,
            productSelectionEnabled = productSelectionEnabled,
            purchaseOperationBusy = purchaseOperationBusy,
            canResumeOfficialReady = canResumeOfficialReady,
            state = topUpState,
            isVip = backendState.isVip.takeIf { topUpShowVipBadge },
            onSubscription = onSubscription,
            diamondBalance = topUpHeaderDiamondBalance(
                backendState = backendState,
                topUpState = topUpState,
            ),
            purchaseState = purchaseState,
            checkoutState = checkoutState,
            isReconciling = isReconciling,
            onProductSelect = onProductSelect,
            onPreparePayment = onPreparePayment,
            onRetry = onTopUpRetry,
            onNavigationSelect = onNavigationSelect,
        )
        return
    }

    if (selectedNavigation == 3) {
        MeScreen(
            onWatchHistory = onWatchHistory,
            onLiveHistory = onLiveHistory,
            onRecordsVisibilityChanged = onRecordsVisibilityChanged,
            loadDiamondHistory = loadDiamondHistory,
            selectedNavigation = selectedNavigation,
            onConversationLog = onConversationLog,
            onFeedback = onFeedback,
            onSubscription = onSubscription,
            onLogout = onLogout,
            onDeleteAccount = onDeleteAccount,
            accountActionBusy = accountActionBusy,
            accountActionError = accountActionError,
            onEditName = onEditName,
            onEditAvatar = onEditAvatar,
            isAvatarSaving = isAvatarSaving,
            isVip = backendState.isVip,
            profileName = backendState.profileName,
            profileId = backendState.profileId,
            profileAvatarUrl = backendState.profileAvatarUrl,
            localProfileAvatarUri = localProfileAvatarUri,
            diamondBalance = backendState.diamondBalance,
            onBalanceClick = onBalanceClick,
            onNavigationSelect = onNavigationSelect,
        )
        return
    }

    val section = if (selectedNavigation == 1) TemplateSection.Image else TemplateSection.Video
    val templates = if (section == TemplateSection.Image) backendState.imageTemplates else backendState.videoTemplates
    val templatesLoading = if (section == TemplateSection.Image) {
        backendState.imageTemplatesLoading
    } else {
        backendState.videoTemplatesLoading
    }
    val templateErrorMessage = if (section == TemplateSection.Image) {
        backendState.imageTemplateErrorMessage
    } else {
        backendState.videoTemplateErrorMessage
    }
    val paginationLoading = if (section == TemplateSection.Image) {
        backendState.imagePaginationLoading
    } else backendState.videoPaginationLoading
    val paginationErrorMessage = if (section == TemplateSection.Image) {
        backendState.imagePaginationErrorMessage
    } else backendState.videoPaginationErrorMessage
    val templatesHasMore = if (section == TemplateSection.Image) {
        backendState.imageTemplatesHasMore
    } else backendState.videoTemplatesHasMore
    val selectedTemplateIndex = if (templates.isEmpty()) 0 else (currentTemplate - 1) % templates.size
    val selectedTemplate = templates.getOrNull(selectedTemplateIndex)
    val navigationTotal = templates.size
    val nearbyImageUrls = templates.nearbyImagePreviewUrls(selectedTemplateIndex)
    val selectedGenerationTemplate = selectedTemplate?.let { template ->
        val previewMedia = template.toPreviewMedia()
        if (!previewMedia.isUsableGenerationMedia()) return@let null
        SelectedGenerationTemplate(
            templateId = template.id,
            modality = if (section == TemplateSection.Image) "image" else "video",
            quality = if (template.fastPrice != null) "fast" else "quality",
            title = template.name,
            previewMedia = previewMedia,
            durationSeconds = template.durationSeconds.takeIf { it > 0 } ?: 5,
            categoryId = template.categoryId.orEmpty(),
            source = if (section == TemplateSection.Image) "image" else "video_home_feed",
            quotedDiamondCost = template.displayPrice ?: 0,
            vip = template.vip,
        )
    }
    LaunchedEffect(selectedTemplateIndex, templates.size, templatesHasMore, paginationLoading, paginationErrorMessage) {
        if (shouldAutoLoadNextTemplatePage(
                hasItems = templates.isNotEmpty(),
                atLastItem = selectedTemplateIndex == templates.lastIndex,
                hasMore = templatesHasMore,
                loading = paginationLoading,
                errorMessage = paginationErrorMessage,
            )
        ) {
            onLoadMoreTemplates(section)
        }
    }
    TemplateMediaPreloader(videoTargets = emptyList(), imageUrls = nearbyImageUrls)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .background(Color(0xFF070613)),
    ) {
        ZorvBrandHeader(backendState.diamondBalance, backendState.isVip, { onNavigationSelect(3) }, onSubscription, onBalanceClick)
        AttributionProfileRetry(attributionProfileRetryRequired, onAttributionProfileRetry)
        Box(Modifier.fillMaxWidth().weight(1f)) {
        TemplateFeedPager(
            tracker = tracker, analyticsUserId = analyticsUserId, videoAnalytics = section == TemplateSection.Video, requestStartedAt = requestStartedAt,
            templates = templates,
            currentTemplate = currentTemplate,
            isLoading = templatesLoading,
            errorMessage = templateErrorMessage,
            onRetry = { onTemplateRetry(section) },
            isPlaying = isPlaying,
            onMoveTemplate = { direction -> onMoveTemplate(direction, navigationTotal) },
            onTemplatePageSelected = onTemplatePageSelected,
            edgeHint = edgeHint,
            onEdgeHintDismiss = onEdgeHintDismiss,
            homeTaskBadges = homeTaskBadges,
            onUse = { template -> onUseTemplate(template.homeGenerationTemplate()?.copy(
                source = if(section == TemplateSection.Image) "image" else "video_home_feed",
                modality = if(section == TemplateSection.Image) "image" else "video")) },
            modifier = Modifier.fillMaxSize(),
        )
        when {
            paginationLoading -> Text(
                text = stringResource(R.string.template_loading_more),
                color = AchatCyan,
                fontSize = 10.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
            )
            !paginationErrorMessage.isNullOrBlank() -> Text(
                text = paginationErrorMessage,
                color = AchatPink,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
                    .clickable { onLoadMoreTemplates(section) }
                    .padding(6.dp),
            )
        }
        }
        BottomNavigation(
            selectedIndex = selectedNavigation,
            onSelect = onNavigationSelect,
            fullBleed = true,
        )
    }
}

@Composable
internal fun TemplateFeedPager(
    templates: List<VisualTemplate>,
    currentTemplate: Int,
    isLoading: Boolean,
    errorMessage: String?,
    onRetry: () -> Unit,
    isPlaying: Boolean,
    onMoveTemplate: (TemplateFeedDirection) -> Unit,
    onTemplatePageSelected: (Int) -> Unit,
    edgeHint: TransientMessage?,
    onEdgeHintDismiss: (Long) -> Unit,
    homeTaskBadges: List<HomeTaskStatusBadge>,
    onUse: (VisualTemplate) -> Unit,
    modifier: Modifier = Modifier,
    tracker: yumo.achat.core.analytics.EventTracker = yumo.achat.core.analytics.NoOpEventTracker, analyticsUserId: String? = null, videoAnalytics: Boolean = false, requestStartedAt: Long? = null,
) {
    val pageStartedAt = remember(analyticsUserId) { android.os.SystemClock.elapsedRealtime() }
    val leaveLifecycle = LocalLifecycleOwner.current.lifecycle
    var lastVisibleIndex by remember { mutableIntStateOf(currentTemplate) }
    var activeStart by remember { mutableStateOf<Long?>(null) }
    DisposableEffect(videoAnalytics,leaveLifecycle,isPlaying) {
        fun leave(type: String) {
            val start=activeStart ?: return
            activeStart=null
            if(videoAnalytics) tracker.trackProduct("video_feed_leave",mapOf("page_name" to "video_home","page_variant" to "feed","stay_duration" to System.currentTimeMillis()-start,"last_card_index" to lastVisibleIndex,"leave_type" to type),analyticsUserId)
        }
        if(isPlaying && leaveLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) activeStart=System.currentTimeMillis()
        val observer=LifecycleEventObserver {_,event -> when(event) {
            Lifecycle.Event.ON_RESUME -> if(isPlaying) { activeStart=System.currentTimeMillis() }
            Lifecycle.Event.ON_PAUSE -> leave("app_background")
            else -> Unit
        } }
        leaveLifecycle.addObserver(observer)
        onDispose { leave("jump_to_other_page");leaveLifecycle.removeObserver(observer) }
    }
    LaunchedEffect(errorMessage) {
        if(videoAnalytics && errorMessage != null) tracker.trackProduct("video_feed_error",mapOf("page_name" to "video_home","page_variant" to "feed","error_code" to "feed_load_failed","error_msg" to "feed_load_failed"),analyticsUserId)
    }
    if (templates.isEmpty()) {
        Box(modifier = modifier) {
            LiveTemplatePlaceholderCard(
                isLoading = isLoading,
                errorMessage = errorMessage,
                onRetry = onRetry,
                modifier = Modifier.fillMaxSize(),
            )
            HomeTaskStatusBadges(
                badges = homeTaskBadges,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 14.dp),
            )
        }
        return
    }

    val exposed = remember { mutableSetOf<String>() }
    var viewed by remember { mutableStateOf(false) }
    fun cardEvent(name: String, template: VisualTemplate, index: Int) {
        if(videoAnalytics) tracker.trackProduct(name, mapOf("card_id" to template.id, "card_type" to if(template.vip) "video_vip" else "video_normal", "card_index" to index + 1, "source" to "video_home_feed", "page_name" to "video_home", "page_variant" to "feed") + (if(name == "video_card_expose") mapOf("card_source" to "operation") else emptyMap()), analyticsUserId)
    }
    val pagerPageCount = templatePagerPageCount(templates.size)
    val initialPage = templatePagerInitialPage(templates.size, currentTemplate)
    val pagerState = rememberPagerState(initialPage = initialPage) { pagerPageCount }

    LaunchedEffect(currentTemplate, templates.size) {
        val targetPage = nearestTemplatePagerPage(
            currentPage = pagerState.currentPage,
            totalItems = templates.size,
            targetIndex = currentTemplate,
        )
        if (pagerState.currentPage != targetPage) {
            pagerState.scrollToPage(targetPage)
        }
    }

    LaunchedEffect(pagerState, templates.size) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            onTemplatePageSelected(templateFeedIndexForPagerPage(page, templates.size))
        }
    }

    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val buffer=remember {HomeTemplateVideoBuffer(context)}
    var foreground by remember(lifecycle) {mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    DisposableEffect(lifecycle) {
        val observer=LifecycleEventObserver {_,_->foreground=lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)}
        lifecycle.addObserver(observer)
        onDispose {lifecycle.removeObserver(observer)}
    }
    DisposableEffect(buffer) {onDispose {buffer.close()}}
    LaunchedEffect(pagerState,foreground,isPlaying,videoAnalytics,isLoading,errorMessage,requestStartedAt) {
        if(!foreground || !isPlaying || !videoAnalytics) return@LaunchedEffect
        snapshotFlow { pagerState.layoutInfo }.collect { layout ->
            val visible = layout.visiblePagesInfo.filter { (minOf(it.offset+layout.pageSize,layout.viewportEndOffset)-maxOf(it.offset,layout.viewportStartOffset)).coerceAtLeast(0).toLong()*2 >= layout.pageSize && layout.pageSize > 0 }
            if(visible.isNotEmpty() && !viewed && !isLoading && errorMessage == null) {
                withFrameNanos { }; viewed=true
                tracker.trackProduct("video_home_view",mapOf("page_name" to "video_home","page_variant" to "feed","source" to "bottom_tab_video","load_duration" to videoHomeLoadDuration(pageStartedAt,requestStartedAt,android.os.SystemClock.elapsedRealtime()),"feed_init_count" to visible.size),analyticsUserId)
            }
            visible.forEach { page ->
                val index = Math.floorMod(page.index,templates.size);val template=templates[index]
                if(exposed.add(template.id)) cardEvent("video_card_expose",template,index)
            }
        }
    }
    var previousPage by remember { mutableIntStateOf(pagerState.currentPage) }
    LaunchedEffect(pagerState.currentPage) {
        val page = pagerState.currentPage
        val slide = templateSlideProperties(previousPage, page, templates.size)
        if(videoAnalytics && slide != null) tracker.trackProduct("video_card_slide",mapOf("page_name" to "video_home","page_variant" to "feed") + slide,analyticsUserId)
        previousPage=page
        lastVisibleIndex=templateFeedIndexForPagerPage(page,templates.size)
    }
    val prepareEnabled=foreground && isPlaying
    val currentPage=pagerState.currentPage
    val currentMedia=templates[Math.floorMod(currentPage,templates.size)].toPreviewMedia()
    var startupSettled by remember(currentPage,currentMedia,prepareEnabled) {mutableStateOf(currentMedia !is TemplatePreviewMedia.RemoteVideo)}
    LaunchedEffect(currentPage,currentMedia,prepareEnabled) {if(prepareEnabled){delay(3000);startupSettled=true}}
    androidx.compose.runtime.SideEffect {
        buffer.updateWindow(if(prepareEnabled)templatePlaybackWindow(templates,currentPage,startupSettled) else emptyList(),currentPage)
    }
    Box(modifier = modifier) {
        VerticalPager(
            state = pagerState,
            key = { page -> "$page:${templatePagerKey(templates, Math.floorMod(page, templates.size))}" },
            beyondViewportPageCount = templatePagerPrecomposedPageCount(templates.size),
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val templateIndex = Math.floorMod(page, templates.size)
            val template = templates[templateIndex]
            val active=page==pagerState.currentPage && foreground
            CompositionLocalProvider(LocalHomeTemplatePlayback provides
                if(active)HomeTemplatePlayback(buffer,"$page:${template.id}",page){startupSettled=true} else null) {
                HomeFeaturedCard(template,active,isPlaying, onBody = { cardEvent("video_card_click",template,templateIndex); onUse(template) }) {cardEvent("video_card_use_btn_click",template,templateIndex);onUse(template)}
            }
        }
        if(errorMessage!=null) {
            Column(Modifier.align(Alignment.TopCenter).padding(24.dp)
                .clip(RoundedCornerShape(12.dp)).background(AchatSurface.copy(alpha=.9f)).padding(12.dp),
                horizontalAlignment=Alignment.CenterHorizontally) {
                Text(errorMessage,color=AchatPink,fontSize=11.sp)
                TextButton(onClick=onRetry) {Text(stringResource(R.string.template_feed_retry),color=AchatCyan)}
            }
        }
        HomeTaskStatusBadges(
            badges = homeTaskBadges,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 14.dp),
        )
    }
}

@Composable
private fun HomeTaskStatusBadges(
    badges: List<HomeTaskStatusBadge>,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        badges.forEach { badge ->
            HomeTaskStatusBadgePill(badge)
        }
    }
}

@Composable
private fun HomeTaskStatusBadgePill(badge: HomeTaskStatusBadge) {
    val completed = badge == HomeTaskStatusBadge.Completed
    val label = stringResource(if (completed) R.string.home_task_completed else R.string.home_task_generating)
    val shape = RoundedCornerShape(2.dp)
    Row(
        modifier = Modifier
            .shadow(3.dp, shape)
            .clip(shape)
            .then(
                if (completed) {
                    Modifier.background(Brush.horizontalGradient(listOf(AchatCyan, Color(0xFF8065DE), AchatPink)))
                } else {
                    Modifier.background(Color(0xFFF7F8FA))
                },
            )
            .border(1.dp, if (completed) Color.White.copy(alpha = 0.28f) else AchatCyan.copy(alpha = 0.28f), shape)
            .height(36.dp)
            .widthIn(min = 84.dp)
            .padding(horizontal = 10.dp)
            .semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Canvas(Modifier.size(12.dp)) {
            if (completed) {
                drawCircle(Color.White, style = Stroke(width = 1.2.dp.toPx()))
                drawLine(
                    color = Color.White,
                    start = Offset(size.width * 0.25f, size.height * 0.52f),
                    end = Offset(size.width * 0.44f, size.height * 0.7f),
                    strokeWidth = 1.2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color.White,
                    start = Offset(size.width * 0.44f, size.height * 0.7f),
                    end = Offset(size.width * 0.78f, size.height * 0.32f),
                    strokeWidth = 1.2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            } else {
                val diamond = Path().apply {
                    moveTo(size.width * 0.5f, 0f)
                    lineTo(size.width, size.height * 0.5f)
                    lineTo(size.width * 0.5f, size.height)
                    lineTo(0f, size.height * 0.5f)
                    close()
                }
                drawPath(diamond, AchatCyan)
            }
        }
        Text(
            text = label,
            color = if (completed) Color.White else Color(0xFF20242D),
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
internal fun LiveTemplatePlaceholderCard(
    isLoading: Boolean,
    errorMessage: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(
        when {
            isLoading -> R.string.template_feed_loading_title
            errorMessage != null -> R.string.template_feed_error_title
            else -> R.string.template_feed_empty_title
        },
    )
    val body = when {
        isLoading -> stringResource(R.string.template_feed_loading_body)
        errorMessage != null -> errorMessage
        else -> stringResource(R.string.template_feed_empty_body)
    }
    HomeFeedCardFrame(modifier) {
        Column(
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(AchatCyan.copy(alpha = 0.12f))
                    .border(1.dp, AchatCyan.copy(alpha = 0.42f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (shouldAnimateLiveTemplatePlaceholder(isLoading)) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = AchatCyan,
                        strokeWidth = 2.dp,
                    )
                } else {
                    DiamondIcon(16.dp)
                }
            }
            Text(
                text = title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = body,
                color = AchatMuted,
                fontSize = 11.sp,
                lineHeight = 15.sp,
            )
            if (!isLoading) {
                Text(
                    text = stringResource(R.string.template_feed_retry),
                    color = AchatCyan,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, AchatCyan.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                        .clickable(onClick = onRetry)
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
internal fun TemplateMediaPreloader(
    videoTargets: List<TemplateVideoPreloadTarget>,
    imageUrls: List<String>,
    coordinator: TemplateMediaPrefetchCoordinator = DefaultTemplateMediaPrefetchCoordinator,
) {
    val context = LocalContext.current
    DisposableEffect(videoTargets, imageUrls, coordinator) {
        val videoHandle = coordinator.prefetchVideoPrefixes(context, videoTargets)
        val imageHandle = coordinator.prefetchImages(context, imageUrls)
        onDispose {
            videoHandle.cancel()
            imageHandle.cancel()
        }
    }
}

@Composable
private fun MeScreen(
    selectedNavigation: Int,
    onConversationLog: () -> Unit,
    onFeedback: () -> Unit,
    onSubscription: () -> Unit,
    onLogout: () -> Unit,
    onDeleteAccount: () -> Unit,
    accountActionBusy: Boolean,
    accountActionError: String?,
    onEditName: () -> Unit,
    onEditAvatar: () -> Unit,
    isAvatarSaving: Boolean,
    isVip: Boolean?,
    profileName: String,
    profileId: String,
    profileAvatarUrl: String?,
    localProfileAvatarUri: Uri?,
    diamondBalance: Int,
    onNavigationSelect: (Int) -> Unit,
    onBalanceClick: () -> Unit,
    loadDiamondHistory: suspend (Int) -> List<yumo.achat.core.backend.WalletTransaction> = { emptyList() },
    onWatchHistory: () -> Unit = {},
    onLiveHistory: () -> Unit = {},
    onRecordsVisibilityChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    var activeModule by rememberSaveable { mutableStateOf<String?>(null) }
    DisposableEffect(activeModule) {
        onRecordsVisibilityChanged(activeModule == "diamonds")
        onDispose { onRecordsVisibilityChanged(false) }
    }
    val liveEvents = LocalLiveAnalytics.current
    val sourceTab = LocalLiveSource.current
    BackHandler(activeModule != null) { activeModule = null }
    if (activeModule == "diamonds") {
        DiamondHistoryScreen(loadDiamondHistory, onBack = { activeModule = null })
        return
    }
    val clipboardManager = remember(context) {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    }
    val copyIdLabel = stringResource(R.string.profile_copy_id_description)
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            MeHeader(diamondBalance, onBalanceClick, isVip, onSubscription)
            Spacer(Modifier.height(30.dp))
            ProfileCard(profileName, profileId, profileAvatarUrl, localProfileAvatarUri,
                onEditName, onEditAvatar,
                onCopyId = { clipboardManager.setPrimaryClip(ClipData.newPlainText(copyIdLabel, profileId)) },
                nameEditEnabled = !isAvatarSaving, avatarEditEnabled = !isAvatarSaving)
            if (isAvatarSaving) Text(stringResource(R.string.profile_avatar_updating), color = AchatCyan)
            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.system_modules), color = AchatCyan, fontSize = 11.sp, letterSpacing = 1.2.sp)
            Spacer(Modifier.height(12.dp))
            meMenuEntries().forEach { entry ->
                MeMenuRow(entry, onClick = {
                    when (entry) {
                        MeMenuEntry.Creations -> onConversationLog()
                        MeMenuEntry.WatchHistory -> onWatchHistory()
                        MeMenuEntry.LiveHistory -> onLiveHistory()
                        MeMenuEntry.Feedback -> onFeedback()
                        MeMenuEntry.DiamondHistory -> {
                            activeModule = "diamonds"
                        }
                        MeMenuEntry.Privacy -> context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.PRIVACY_POLICY_URL)))
                        MeMenuEntry.Terms -> context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.TERMS_OF_SERVICE_URL)))
                        MeMenuEntry.Version -> Unit
                    }
                })
                Spacer(Modifier.height(14.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text(stringResource(R.string.account_delete), color = AchatCyan,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier.align(Alignment.CenterHorizontally)
                    .clickable(enabled = !accountActionBusy, onClick = onDeleteAccount).padding(10.dp))
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(50.dp)
                .clip(CutCornerShape(topStart = 9.dp, bottomEnd = 9.dp))
                .background(Brush.horizontalGradient(listOf(AchatCyan, Color(0xFF4F46E5), AchatPink)))
                .clickable(enabled = !accountActionBusy, onClick = onLogout), contentAlignment = Alignment.Center) {
                Text(stringResource(if (accountActionBusy) R.string.account_logout_busy else R.string.account_log_out),
                    color = Color.White, fontWeight = FontWeight.Bold)
            }
            accountActionError?.let { Text(it, color = AchatPink) }
            Spacer(Modifier.height(24.dp))
        }
        BottomNavigation(selectedNavigation, onNavigationSelect)
    }
}

internal data class MeSystemModulePresentation(val badge: String)

internal fun meSystemModulePresentations(): List<MeSystemModulePresentation> = listOf(
    MeSystemModulePresentation(badge = "LOGS"),
    MeSystemModulePresentation(badge = "FEED"),
    MeSystemModulePresentation(badge = "USER_ID"),
)

@Composable
private fun MeHeader(diamondBalance: Int, onBalanceClick: () -> Unit, isVip: Boolean?, onSubscription: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.me_title),
            color = AchatCyan,
            fontSize = 48.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        VipBalanceActions(isVip, diamondBalance, onSubscription, onBalanceClick)
    }
}

@Composable
internal fun ProfileCard(
    profileName: String,
    profileId: String,
    avatarUrl: String?,
    localAvatarUri: Uri? = null,
    onEditName: () -> Unit,
    onEditAvatar: () -> Unit,
    onCopyId: () -> Unit,
    nameEditEnabled: Boolean = true,
    avatarEditEnabled: Boolean = true,
) {
    val context = LocalContext.current
    val avatarDescription = stringResource(R.string.profile_avatar_description)
    val avatarEditDescription = stringResource(R.string.profile_avatar_edit_description)
    val editDescription = stringResource(R.string.profile_edit_description)
    val copyIdDescription = stringResource(R.string.profile_copy_id_description)
    val avatarModel = profileAvatarModel(
        localAvatarUri = localAvatarUri,
        remoteAvatarUrl = avatarUrl,
        fallbackModel = R.drawable.hero_portrait,
    )
    val avatarImageModel = remember(avatarModel) {
        if (avatarModel is String) {
            ImageRequest.Builder(context)
                .data(avatarModel)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .diskCachePolicy(CachePolicy.DISABLED)
                .build()
        } else {
            avatarModel
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(122.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(122.dp)
                .background(Brush.horizontalGradient(listOf(Color(0xF0181B28), Color(0xF20B0C14))))
                .border(1.dp, AchatCyan.copy(alpha = 0.25f))
                .padding(start = 112.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = profileName,
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        modifier = Modifier
                            .height(24.dp)
                            .widthIn(max = 132.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xC50B0E18))
                            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(4.dp))
                            .clickable(onClick = onCopyId)
                            .semantics { contentDescription = copyIdDescription }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.profile_id_format, profileId),
                            color = AchatMuted,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(5.dp))
                        CopyGlyph(tint = AchatMuted, modifier = Modifier.size(11.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .height(48.dp)
                            .clickable(enabled = nameEditEnabled, onClick = onEditName)
                            .semantics { contentDescription = editDescription },
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            modifier = Modifier
                                .height(28.dp)
                                .clip(CutCornerShape(topEnd = 7.dp, bottomStart = 7.dp))
                                .background(Color(0x6612D8EB))
                                .border(
                                    1.dp,
                                    AchatCyan.copy(alpha = 0.72f),
                                    CutCornerShape(topEnd = 7.dp, bottomStart = 7.dp),
                                )
                                .padding(horizontal = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PencilGlyph(tint = AchatCyan, modifier = Modifier.size(12.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = stringResource(R.string.profile_edit),
                                color = AchatCyan,
                                style = MaterialTheme.typography.labelMedium,
                                letterSpacing = 1.5.sp,
                            )
                        }
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .size(90.dp)
                .offset(x = 16.dp, y = 20.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(82.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(AchatCyan, AchatPink)))
                    .padding(3.dp),
            ) {
                AsyncImage(
                    model = avatarImageModel,
                    contentDescription = avatarDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(48.dp)
                    .clickable(enabled = avatarEditEnabled, onClick = onEditAvatar)
                    .semantics { contentDescription = avatarEditDescription },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(29.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF07101A))
                        .border(1.dp, AchatCyan, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    PencilGlyph(tint = AchatCyan, modifier = Modifier.size(13.dp))
                }
            }
        }
    }
}

@Composable
private fun PencilGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        drawFigmaPencil(tint)
    }
}

private fun DrawScope.drawFigmaPencil(tint: Color) {
    val strokeWidth = 1.45.dp.toPx()
    val outline = Path().apply {
        moveTo(size.width * 0.16f, size.height * 0.86f)
        lineTo(size.width * 0.23f, size.height * 0.65f)
        lineTo(size.width * 0.65f, size.height * 0.23f)
        lineTo(size.width * 0.8f, size.height * 0.38f)
        lineTo(size.width * 0.38f, size.height * 0.8f)
        close()
    }
    drawPath(
        path = outline,
        color = tint,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawLine(
        color = tint,
        start = Offset(size.width * 0.58f, size.height * 0.3f),
        end = Offset(size.width * 0.73f, size.height * 0.45f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = tint,
        start = Offset(size.width * 0.23f, size.height * 0.65f),
        end = Offset(size.width * 0.38f, size.height * 0.8f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
    )
}

@Composable
private fun CopyGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = Stroke(width = 1.2.dp.toPx())
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.26f, size.height * 0.08f),
            size = Size(size.width * 0.62f, size.height * 0.68f),
            cornerRadius = CornerRadius(1.5.dp.toPx()),
            style = stroke,
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.08f, size.height * 0.26f),
            size = Size(size.width * 0.62f, size.height * 0.66f),
            cornerRadius = CornerRadius(1.5.dp.toPx()),
            style = stroke,
        )
    }
}

internal enum class ModuleIcon { ConversationLog, Feedback, Edit }

@Composable
private fun ModuleRow(
    icon: ModuleIcon,
    title: String,
    subtitle: String,
    trailing: String? = null,
    onClick: () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(Color(0xBA090D19))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModuleGlyph(icon = icon)
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (trailing != null) {
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = trailing,
                        color = AchatPink,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                color = AchatMuted,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text("›", color = AchatMuted, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun ModuleGlyph(icon: ModuleIcon) {
    val tint = when (icon) {
        ModuleIcon.ConversationLog -> AchatCyan
        ModuleIcon.Feedback -> AchatPink
        ModuleIcon.Edit -> Color(0xFF7D55E9)
    }
    val description = stringResource(
        when (icon) {
            ModuleIcon.ConversationLog -> R.string.conversation_log_icon_description
            ModuleIcon.Feedback -> R.string.feedback_icon_description
            ModuleIcon.Edit -> R.string.edit_name_icon_description
        },
    )
    Canvas(
        Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(tint.copy(alpha = 0.1f))
            .border(1.dp, tint.copy(alpha = 0.38f), RoundedCornerShape(4.dp))
            .semantics { contentDescription = description }
            .padding(7.dp),
    ) {
        val stroke = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round)
        when (icon) {
            ModuleIcon.ConversationLog -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(size.width * 0.16f, size.height * 0.08f),
                    size = Size(size.width * 0.68f, size.height * 0.82f),
                    cornerRadius = CornerRadius(1.2.dp.toPx()),
                    style = stroke,
                )
                listOf(0.32f, 0.49f, 0.66f).forEach { y ->
                    drawLine(
                        color = tint,
                        start = Offset(size.width * 0.3f, size.height * y),
                        end = Offset(size.width * 0.7f, size.height * y),
                        strokeWidth = 1.35.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }
            ModuleIcon.Feedback -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(size.width * 0.12f, size.height * 0.16f),
                    size = Size(size.width * 0.76f, size.height * 0.68f),
                    cornerRadius = CornerRadius(1.5.dp.toPx()),
                    style = stroke,
                )
                drawLine(
                    color = tint,
                    start = Offset(size.width * 0.13f, size.height * 0.58f),
                    end = Offset(size.width * 0.34f, size.height * 0.7f),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(size.width * 0.34f, size.height * 0.7f),
                    end = Offset(size.width * 0.66f, size.height * 0.7f),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(size.width * 0.66f, size.height * 0.7f),
                    end = Offset(size.width * 0.87f, size.height * 0.58f),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            ModuleIcon.Edit -> {
                drawFigmaPencil(tint)
            }
        }
    }
}

@OptIn(ExperimentalMaterialApi::class)
@Composable
internal fun MyTasksScreen(
    tasks: List<TrackedGenerationTask>,
    isLoading: Boolean,
    errorMessage: String?,
    onBack: () -> Unit,
    onOpenTask: (TrackedGenerationTask) -> Unit,
    onRefresh: () -> Unit,
    hasMore: Boolean = false,
    paginationLoading: Boolean = false,
    paginationError: String? = null,
    onLoadMore: () -> Unit = {},
    modifier: Modifier = Modifier,
    refreshRevision: Int = 0,
    active: Boolean = true,
) {
    BackHandler(onBack = onBack)
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ -> resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var claimedTail by remember(refreshRevision) { mutableStateOf<Pair<Int, String>?>(null) }
    val rows = tasks.chunked(2)
    val tail = tasks.lastOrNull()?.taskId
    val currentLoadMore by rememberUpdatedState(onLoadMore)
    val nearEnd by remember(listState) { derivedStateOf {
        val layout = listState.layoutInfo
        layout.totalItemsCount > 0 && (layout.visibleItemsInfo.lastOrNull()?.index ?: -1) >= layout.totalItemsCount - 3
    } }
    LaunchedEffect(nearEnd, tasks.size, tail, refreshRevision, isLoading, paginationLoading, paginationError, errorMessage, hasMore, active, resumed) {
        if (nearEnd && tasks.isNotEmpty() && hasMore && !isLoading && !paginationLoading &&
            paginationError.isNullOrBlank() && errorMessage.isNullOrBlank() && active && resumed) {
            val key = tasks.size to requireNotNull(tail)
            if (claimedTail != key) {
                // Claim before invoking parent: loading state may not be published synchronously.
                claimedTail = key
                currentLoadMore()
            }
        }
    }
    val pullRefreshState = rememberPullRefreshState(
        refreshing = isLoading,
        onRefresh = { if (active && resumed && !isLoading && !paginationLoading) onRefresh() },
    )
    Column(
        modifier = modifier
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        MeDetailHeader(stringResource(R.string.me_creations), onBack)
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().weight(1f).pullRefresh(pullRefreshState)) {
            if (tasks.isNotEmpty()) {
                TemplateMediaPreloader(
                    videoTargets = tasks.myTaskVideoPreloadTargets(),
                    imageUrls = tasks.myTaskImagePrefetchUrls(),
                )
            }
            androidx.compose.foundation.lazy.LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().testTag("my-creations-list"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isLoading) item(key = "loading") {
                    Text(stringResource(R.string.task_history_loading), color = AchatCyan,
                        fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                if (!errorMessage.isNullOrBlank()) item(key = "error") {
                    Text(errorMessage, color = AchatPink, fontSize = 10.sp,
                        modifier = Modifier.fillMaxWidth().clickable(enabled = active && resumed && !isLoading && !paginationLoading, onClick = onRefresh).padding(vertical = 8.dp))
                }
                if (shouldShowEmptyTasksCard(tasks.size, isLoading, errorMessage)) item(key = "empty") {
                    Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.TopCenter) {
                        EmptyTasksCard(modifier = Modifier.padding(top = 142.dp))
                    }
                }
                items(rows.size, key = { index -> "row:${rows[index].first().taskId}" }) { index ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        rows[index].forEach { task ->
                            CreationCard(task, onOpen = { onOpenTask(task) }, modifier = Modifier.weight(1f))
                        }
                        if (rows[index].size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                if (paginationLoading) item(key = "append-loading") {
                    Box(Modifier.fillMaxWidth(),contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.task_history_loading_more), color = AchatCyan)
                    }
                } else if (!paginationError.isNullOrBlank()) item(key = "append-error") {
                    Box(Modifier.fillMaxWidth(),contentAlignment = Alignment.Center) {
                        Text(paginationError, color = AchatPink, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable(enabled = active && resumed && !isLoading && !paginationLoading, onClick = onLoadMore).padding(8.dp))
                    }
                }
                if (tasks.isEmpty() && !shouldShowEmptyTasksCard(tasks.size, isLoading, errorMessage)) item(key = "empty-scroll-space") {
                    Spacer(Modifier.fillParentMaxHeight())
                }
            }
            PullRefreshIndicator(
                refreshing = isLoading, state = pullRefreshState,
                modifier = Modifier.align(Alignment.TopCenter),
                backgroundColor = Color(0xF0080B12), contentColor = AchatCyan,
            )
        }
    }
}

@Composable
private fun TaskStatusCard(task: TrackedGenerationTask, onOpen: () -> Unit) {
    val borderBrush = Brush.linearGradient(
        listOf(
            AchatCyan.copy(alpha = if (task.canOpenResult) 0.78f else 0.28f),
            AchatPink.copy(alpha = if (task.status == "failed") 0.84f else 0.34f),
        ),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xBB090D1B))
            .border(1.dp, borderBrush, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF101626))
                .border(1.dp, AchatCyan.copy(alpha = 0.42f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val thumbnailUrl = task.thumbnailUrl?.takeIf { it.isNotBlank() }
                ?: task.resultUrl?.takeIf { task.canPreviewAsImage }
            if (!thumbnailUrl.isNullOrBlank()) {
                MyTaskProgressiveImage(
                    imageUrl = thumbnailUrl,
                    thumbnailUrl = null,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    widthPx = 160,
                    heightPx = 160,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                DiamondIcon(15.dp)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = task.title,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.task_card_status, task.taskId.take(8), task.status),
                color = AchatMuted,
                fontSize = 9.sp,
                letterSpacing = 0.3.sp,
            )
            if (!task.errorMessage.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (task.status == "failed") diagnosticString(
                        apiEnvelopeUserMessage(task.errorMessage, stringResource(R.string.task_failed_fallback)), "E-401",
                    ) else apiEnvelopeUserMessage(task.errorMessage, stringResource(R.string.default_task_title)),
                    color = AchatPink.copy(alpha = 0.9f),
                    fontSize = 9.sp,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(if (task.canOpenResult) AchatCyan.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.05f))
                .border(
                    1.dp,
                    if (task.canOpenResult) AchatCyan.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.12f),
                    RoundedCornerShape(14.dp),
                )
                .clickable(enabled = task.canOpenResult, onClick = onOpen)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (task.canOpenResult) {
                    stringResource(R.string.task_open_result)
                } else {
                    task.status.uppercase()
                },
                color = if (task.canOpenResult) Color.White else AchatMuted,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
internal fun GenerationResultScreen(
    task: TrackedGenerationTask,
    onBack: () -> Unit,
    initialVideoPlaybackFailed: Boolean = false,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val reportSuccess = stringResource(R.string.report_success)
    var reportOpen by remember(task.taskId) { mutableStateOf(false) }
    var videoPlaybackFailed by remember(task.taskId, task.resultUrl) {
        mutableStateOf(initialVideoPlaybackFailed)
    }
    var isVideoPlaying by remember(task.taskId, task.resultUrl) { mutableStateOf(true) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        SecondaryHeader(
            title = stringResource(R.string.task_result_title),
            backDescription = stringResource(R.string.back_to_me_description),
            onBack = onBack,
        )
        Spacer(Modifier.height(14.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            Text(
                text = task.title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.task_card_status, task.taskId.take(8), task.status),
                color = AchatMuted,
                fontSize = 10.sp,
            )
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center,
            ) {
                if (task.canPreviewAsImage) {
                    MyTaskProgressiveImage(
                        imageUrl = task.resultUrl.orEmpty(),
                        thumbnailUrl = task.thumbnailUrl,
                        contentDescription = stringResource(R.string.task_result_image_description),
                        contentScale = ContentScale.Fit,
                        widthPx = TemplatePreviewWidthPx,
                        heightPx = TemplatePreviewHeightPx,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else if (task.canOpenResult && (task.mimeType.startsWith("video/") || task.modality == "video")) {
                    if (videoPlaybackFailed) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = diagnosticString(stringResource(R.string.task_result_file_unavailable), "E-302"),
                                color = AchatMuted,
                                fontSize = 11.sp,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = stringResource(R.string.template_feed_retry),
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color(0xCC111827))
                                    .border(1.dp, AchatCyan.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
                                    .clickable {
                                        videoPlaybackFailed = false
                                        isVideoPlaying = true
                                    }
                                    .padding(horizontal = 18.dp, vertical = 10.dp),
                            )
                        }
                    } else {
                        MyTaskVideoPlayer(
                            url = task.resultUrl.orEmpty(),
                            posterUrl = task.thumbnailUrl.orEmpty(),
                            isPlaying = isVideoPlaying,
                            onPlayToggle = { isVideoPlaying = !isVideoPlaying },
                            onPlaybackError = { videoPlaybackFailed = true },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    Text(
                        text = diagnosticString(stringResource(R.string.task_result_preview_unavailable), "E-404"),
                        color = AchatMuted,
                        fontSize = 11.sp,
                    )
                }
                if (task.canOpenResult) {
                    MediaReportIconButton(
                        onClick = { reportOpen = true },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
                    )
                }
            }
        }
    }
    if (reportOpen) {
        MediaReportSheet(
            mediaId = task.taskId,
            onDismiss = { reportOpen = false },
            onSuccess = {
                reportOpen = false
                Toast.makeText(context, reportSuccess, Toast.LENGTH_SHORT).show()
            },
        )
    }
}

@Composable
private fun MyTaskProgressiveImage(
    imageUrl: String,
    thumbnailUrl: String?,
    contentDescription: String?,
    contentScale: ContentScale,
    widthPx: Int,
    heightPx: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var retrySerial by remember(imageUrl) { mutableIntStateOf(0) }
    val fullPainter = rememberAsyncImagePainter(
        model = ImageRequest.Builder(context)
            .data(imageUrl)
            .memoryCacheKey("$imageUrl#retry-$retrySerial")
            .diskCacheKey(imageUrl)
            .size(widthPx, heightPx)
            .scale(coilScaleForContentScale(contentScale))
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .crossfade(120)
            .build(),
    )
    val fullState = fullPainter.state
    val hasRenderedFullImage = fullState is AsyncImagePainter.State.Success
    val hasFullImageError = fullState is AsyncImagePainter.State.Error

    Box(modifier = modifier.background(Color(0xFF080A13)), contentAlignment = Alignment.Center) {
        if (!hasRenderedFullImage && !thumbnailUrl.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(thumbnailUrl)
                    .size(widthPx, heightPx)
                    .scale(coilScaleForContentScale(contentScale))
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .crossfade(90)
                    .build(),
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (hasRenderedFullImage) {
            Image(
                painter = fullPainter,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (shouldShowMyTaskImageLoading(hasRenderedFullImage, hasFullImageError)) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color(0xAA080B12))
                    .border(1.dp, AchatCyan.copy(alpha = 0.5f), CircleShape)
                    .padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = AchatCyan,
                    strokeWidth = 2.dp,
                )
            }
        }
        if (shouldShowMyTaskImageRetry(hasFullImageError)) {
            Text(
                text = diagnosticString(stringResource(R.string.template_feed_retry), "E-302"),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xCC111827))
                    .border(1.dp, AchatCyan.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
                    .clickable { retrySerial += 1 }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

internal fun shouldShowMyTaskImageRetry(hasFullImageError: Boolean): Boolean = hasFullImageError

@Composable
private fun SecondaryHeader(
    title: String,
    backDescription: String,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x78101524))
            .border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BackGlyph(
            modifier = Modifier
                .size(26.dp)
                .semantics { contentDescription = backDescription }
                .clickable(onClick = onBack),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = title,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

internal fun emptyTasksCardRotationDegrees(): Float = -2f

@Composable
internal fun EmptyTasksCard(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 330.dp)
            .height(248.dp)
            .graphicsLayer {
                rotationZ = emptyTasksCardRotationDegrees()
                cameraDistance = 18f * density
                shadowElevation = 18f
            }
            .shadow(
                elevation = 18.dp,
                shape = RoundedCornerShape(4.dp),
                ambientColor = AchatPink.copy(alpha = 0.28f),
                spotColor = AchatCyan.copy(alpha = 0.24f),
            )
            .clip(RoundedCornerShape(4.dp))
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xD0180B22), Color(0xF0080913)),
                    center = Offset(120f, 150f),
                    radius = 430f,
                ),
            )
            .border(
                1.dp,
                Brush.linearGradient(listOf(AchatPink.copy(alpha = 0.72f), AchatCyan.copy(alpha = 0.64f))),
                RoundedCornerShape(4.dp),
            ),
    ) {
        Canvas(Modifier.fillMaxSize().padding(2.dp)) {
            val corner = 21.dp.toPx()
            val accentStroke = 2.dp.toPx()
            drawLine(AchatPink, Offset.Zero, Offset(corner, 0f), strokeWidth = accentStroke, cap = StrokeCap.Round)
            drawLine(AchatPink, Offset.Zero, Offset(0f, corner), strokeWidth = accentStroke, cap = StrokeCap.Round)
            drawLine(AchatCyan, Offset(size.width - corner, 0f), Offset(size.width, 0f), strokeWidth = accentStroke, cap = StrokeCap.Round)
            drawLine(AchatCyan, Offset(size.width, 0f), Offset(size.width, corner), strokeWidth = accentStroke, cap = StrokeCap.Round)
            drawLine(AchatPink, Offset(0f, size.height - corner), Offset(0f, size.height), strokeWidth = accentStroke, cap = StrokeCap.Round)
            drawLine(AchatPink, Offset(0f, size.height), Offset(corner, size.height), strokeWidth = accentStroke, cap = StrokeCap.Round)
            drawLine(AchatPink, Offset(size.width, size.height - corner), Offset(size.width, size.height), strokeWidth = accentStroke, cap = StrokeCap.Round)
            drawLine(AchatPink, Offset(size.width - corner, size.height), Offset(size.width, size.height), strokeWidth = accentStroke, cap = StrokeCap.Round)
            drawLine(
                color = AchatCyan.copy(alpha = 0.18f),
                start = Offset(size.width * 0.1f, size.height * 0.26f),
                end = Offset(size.width * 0.86f, size.height * 0.26f),
                strokeWidth = 1.dp.toPx(),
            )
            drawLine(
                color = AchatCyan.copy(alpha = 0.2f),
                start = Offset(size.width * 0.1f, size.height * 0.78f),
                end = Offset(size.width * 0.9f, size.height * 0.78f),
                strokeWidth = 1.dp.toPx(),
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 18.dp, top = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(AchatPink))
            Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF8E33D7)))
            Box(Modifier.size(6.dp).clip(CircleShape).background(AchatCyan.copy(alpha = 0.52f)))
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 19.dp, top = 31.dp)
                .width(30.dp)
                .height(1.dp)
                .background(AchatCyan.copy(alpha = 0.28f)),
        )

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 68.dp)
                .size(56.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    Brush.verticalGradient(listOf(Color(0xD0222451), Color(0xC0101024))),
                )
                .border(
                    1.dp,
                    Brush.linearGradient(listOf(AchatPink.copy(alpha = 0.72f), AchatCyan.copy(alpha = 0.5f))),
                    RoundedCornerShape(8.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(31.dp)) {
                val outer = Path().apply {
                    moveTo(size.width / 2f, 0f)
                    lineTo(size.width, size.height / 2f)
                    lineTo(size.width / 2f, size.height)
                    lineTo(0f, size.height / 2f)
                    close()
                }
                val inset = size.width * 0.22f
                val inner = Path().apply {
                    moveTo(size.width / 2f, inset)
                    lineTo(size.width - inset, size.height / 2f)
                    lineTo(size.width / 2f, size.height - inset)
                    lineTo(inset, size.height / 2f)
                    close()
                }
                drawPath(outer, color = AchatPink.copy(alpha = 0.82f), style = Stroke(1.2.dp.toPx()))
                drawPath(inner, color = AchatCyan.copy(alpha = 0.78f), style = Stroke(1.dp.toPx()))
                drawLine(
                    color = AchatCyan.copy(alpha = 0.45f),
                    start = Offset(0f, size.height * 0.5f),
                    end = Offset(size.width, size.height * 0.5f),
                    strokeWidth = 1.dp.toPx(),
                )
            }
        }

        Text(
            text = stringResource(R.string.no_tasks_empty),
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 3.sp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 145.dp),
        )

        Text(
            text = stringResource(R.string.empty_tasks_diagnostics),
            color = Color.White.copy(alpha = 0.14f),
            fontSize = 7.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 44.dp, bottom = 28.dp),
        )

        Canvas(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 24.dp, bottom = 26.dp)
                .size(width = 20.dp, height = 14.dp),
        ) {
            drawLine(
                color = AchatPink.copy(alpha = 0.72f),
                start = Offset(size.width * 0.2f, size.height),
                end = Offset(size.width * 0.38f, 0f),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = AchatCyan.copy(alpha = 0.58f),
                start = Offset(size.width * 0.62f, 0f),
                end = Offset(size.width * 0.8f, size.height),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun FeedbackScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var feedbackSubmitted by remember { mutableStateOf(false) }
    var feedbackText by rememberSaveable { mutableStateOf("") }
    var attachmentMessage by rememberSaveable { mutableStateOf<String?>(null) }
    val cameraPreviews = remember { mutableStateListOf<Bitmap>() }
    var libraryPreviewUris by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    val cameraAttachedMessage = stringResource(R.string.feedback_camera_attached)
    val libraryAttachedMessage = stringResource(R.string.feedback_library_attached)
    val submitHint = stringResource(R.string.feedback_submit_hint)
    val attachmentCount = feedbackAttachmentCount(cameraPreviews.size, libraryPreviewUris.size)
    val canSubmit = canSubmitSimulatedFeedback(feedbackText, attachmentCount > 0)
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) {
            cameraPreviews += bitmap
            attachmentMessage = cameraAttachedMessage
            feedbackSubmitted = false
        }
    }
    val libraryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            libraryPreviewUris = (libraryPreviewUris + uris.map(Uri::toString)).distinct()
            attachmentMessage = libraryAttachedMessage
            feedbackSubmitted = false
        }
    }
    Column(
        modifier = modifier
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        SecondaryHeader(
            title = stringResource(R.string.feedback),
            backDescription = stringResource(R.string.back_to_me_description),
            onBack = onBack,
        )
        Spacer(Modifier.height(30.dp))
        FeedbackPromptCard()
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FeedbackMediaButton(
                label = stringResource(R.string.take_photo),
                primary = false,
                modifier = Modifier.weight(1f),
                onClick = {
                    feedbackSubmitted = false
                    cameraLauncher.launch(null)
                },
            )
            FeedbackMediaButton(
                label = stringResource(R.string.library),
                primary = true,
                modifier = Modifier.weight(1f),
                onClick = {
                    feedbackSubmitted = false
                    libraryLauncher.launch("image/*")
                },
            )
        }
        attachmentMessage?.let { message ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = message,
                color = AchatCyan,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (shouldShowFeedbackAttachmentPreview(attachmentCount)) {
            Spacer(Modifier.height(8.dp))
            FeedbackAttachmentPreview(
                cameraBitmaps = cameraPreviews,
                uris = libraryPreviewUris,
                onRemoveCamera = { index ->
                    if (index in cameraPreviews.indices) {
                        cameraPreviews.removeAt(index)
                        feedbackSubmitted = false
                    }
                },
                onRemoveUri = { index ->
                    libraryPreviewUris = libraryPreviewUris.filterIndexed { candidate, _ -> candidate != index }
                    feedbackSubmitted = false
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(10.dp))
        FeedbackInputBox(
            value = feedbackText,
            onValueChange = {
                feedbackText = it
                feedbackSubmitted = false
            },
        )
        Spacer(Modifier.height(12.dp))
        if (feedbackSubmitted) {
            FeedbackSubmittedCard(modifier = Modifier.fillMaxWidth())
        } else if (!canSubmit) {
            Text(
                text = submitHint,
                color = AchatMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
        Spacer(Modifier.weight(1f))
        FeedbackSubmitButton(
            enabled = canSubmit,
            onClick = { feedbackSubmitted = true },
        )
    }
}

@Composable
private fun FeedbackPromptCard() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(154.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Brush.radialGradient(listOf(Color(0xB4161830), Color(0xEA090A13))))
            .border(
                1.dp,
                Brush.linearGradient(listOf(AchatPink.copy(alpha = 0.75f), AchatCyan.copy(alpha = 0.55f))),
                RoundedCornerShape(4.dp),
            )
            .padding(14.dp),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val corner = 24.dp.toPx()
            drawLine(AchatPink, Offset.Zero, Offset(corner, 0f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            drawLine(AchatPink, Offset.Zero, Offset(0f, corner), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            drawLine(AchatCyan, Offset(size.width - corner, 0f), Offset(size.width, 0f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            drawLine(AchatCyan, Offset(size.width, size.height - corner), Offset(size.width, size.height), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            drawLine(AchatCyan, Offset(size.width - corner, size.height), Offset(size.width, size.height), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
        Column(modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 8.dp)) {
            Text(
                text = stringResource(R.string.feedback_prompt_title),
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.feedback_prompt_body),
                color = AchatMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 14.sp,
            )
        }
    }
}

@Composable
private fun FeedbackMediaButton(
    label: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val background = if (primary) {
        Brush.horizontalGradient(listOf(Color(0xFF7D55E9), AchatPink))
    } else {
        Brush.horizontalGradient(listOf(Color(0xCF0B1422), Color(0xCF090C17)))
    }
    Row(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(background)
            .border(
                1.dp,
                if (primary) Color.White.copy(alpha = 0.12f) else AchatCyan.copy(alpha = 0.45f),
                RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        DiamondIcon(9.dp)
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun FeedbackAttachmentPreview(
    cameraBitmaps: List<Bitmap>,
    uris: List<String>,
    onRemoveCamera: (Int) -> Unit,
    onRemoveUri: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.feedback_preview_description)
    Column(modifier = modifier) {
        Text(
            text = description,
            color = AchatMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            cameraBitmaps.forEachIndexed { index, bitmap ->
                FeedbackAttachmentPreviewCard(
                    onRemove = { onRemoveCamera(index) },
                ) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = description,
                        contentScale = feedbackAttachmentPreviewContentScale(),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            uris.forEachIndexed { index, uri ->
                FeedbackAttachmentPreviewCard(
                    onRemove = { onRemoveUri(index) },
                ) {
                    AsyncImage(
                        model = uri,
                        contentDescription = description,
                        contentScale = feedbackAttachmentPreviewContentScale(),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun FeedbackAttachmentPreviewCard(
    onRemove: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .width(150.dp)
            .height(feedbackAttachmentPreviewHeightDp().dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xD40B1020))
            .border(
                1.dp,
                Brush.linearGradient(listOf(AchatCyan.copy(alpha = 0.55f), AchatPink.copy(alpha = 0.45f))),
                RoundedCornerShape(10.dp),
            )
            .padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(7.dp))
                .background(Color.Black.copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(28.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.58f))
                .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Text("×", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun FeedbackInputBox(
    value: String,
    onValueChange: (String) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(112.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xD40B1020))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
            .padding(16.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = { onValueChange(it.take(1000)) },
            textStyle = MaterialTheme.typography.bodySmall.copy(
                color = Color.White,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
            modifier = Modifier.fillMaxSize(),
            decorationBox = { innerTextField ->
                if (value.isBlank()) {
                    Text(
                        text = stringResource(R.string.feedback_input_placeholder),
                        color = AchatMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                innerTextField()
            },
        )
    }
}

@Composable
private fun FeedbackSubmittedCard(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xD40B1020))
            .border(1.dp, AchatCyan.copy(alpha = 0.42f), RoundedCornerShape(8.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DiamondIcon(12.dp)
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.feedback_thanks),
            color = AchatCyan,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.feedback_local_only_note),
            color = AchatMuted,
            fontSize = 10.sp,
            lineHeight = 14.sp,
        )
    }
}

@Composable
private fun FeedbackSubmitButton(enabled: Boolean, onClick: () -> Unit) {
    val gradient = if (enabled) {
        Brush.horizontalGradient(listOf(Color(0xFF2FDDF3), Color(0xFF7952E8), AchatPink))
    } else {
        Brush.horizontalGradient(listOf(Color(0xFF303545), Color(0xFF343747)))
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(gradient)
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.submit_feedback),
            color = Color.White.copy(alpha = if (enabled) 1f else 0.55f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "✦",
            color = Color.White.copy(alpha = if (enabled) 1f else 0.55f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Suppress("DEPRECATION")
@Composable
internal fun NameEditorSheet(
    currentName: String,
    isSaving: Boolean,
    errorMessage: String?,
    onInputChanged: () -> Unit = {},
    onClose: () -> Unit,
    onSave: (String) -> Unit,
    imeInsets: WindowInsets = WindowInsets.ime,
    modifier: Modifier = Modifier,
) {
    val closeDescription = stringResource(R.string.close_name_picker_description)
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val localView = LocalView.current
    val activity = LocalActivity.current
    val inputMethodManager = remember(localView) {
        localView.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    }
    var name by rememberSaveable { mutableStateOf(currentName) }
    val normalizedName = name.trim()
    val validationMessage = if (normalizedName.length in 2..50) {
        null
    } else {
        stringResource(R.string.profile_name_validation)
    }
    val canSave = !isSaving && validationMessage == null && normalizedName != currentName.trim()
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        repeat(5) {
            delay(60)
            if (localView.hasWindowFocus()) {
                keyboardController?.show()
                showSoftwareKeyboard(inputMethodManager, localView)
                activity?.window?.let { window ->
                    WindowCompat.getInsetsController(window, localView).show(WindowInsetsCompat.Type.ime())
                }
                return@LaunchedEffect
            }
        }
        keyboardController?.show()
        showSoftwareKeyboard(inputMethodManager, localView)
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, localView).show(WindowInsetsCompat.Type.ime())
        }
    }
    DisposableEffect(activity) {
        activity?.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE,
        )
        onDispose {
            activity?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(imeInsets)
            .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .background(Brush.verticalGradient(listOf(Color(0xF31A1130), Color(0xFF070812))))
            .border(
                1.dp,
                Brush.linearGradient(listOf(AchatCyan.copy(alpha = 0.28f), AchatPink.copy(alpha = 0.34f))),
                RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(width = 48.dp, height = 48.dp)
                .semantics { contentDescription = closeDescription }
                .clickable(enabled = !isSaving) {
                    keyboardController?.hide()
                    onClose()
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .width(38.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color.White.copy(alpha = 0.7f)),
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.name_picker_selected),
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = name,
            onValueChange = {
                if (it.length <= 50) {
                    name = it
                    onInputChanged()
                }
            },
            label = { Text(stringResource(R.string.profile_name_label)) },
            singleLine = true,
            enabled = !isSaving,
            isError = validationMessage != null || !errorMessage.isNullOrBlank(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    if (canSave) {
                        keyboardController?.hide()
                        onSave(normalizedName)
                    }
                },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
        )
        val visibleError = errorMessage ?: validationMessage
        if (!visibleError.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = visibleError,
                color = AchatPink,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(14.dp))
        Box(
            modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(
                if (canSave) {
                    Brush.verticalGradient(listOf(Color(0xFF872CF0), Color(0xFF45156D)))
                } else {
                    Brush.verticalGradient(listOf(Color(0xD5131A2A), Color(0xD80B0F1D)))
                },
            )
            .border(
                1.dp,
                if (canSave) AchatPink.copy(alpha = 0.48f) else AchatCyan.copy(alpha = 0.24f),
                RoundedCornerShape(6.dp),
            )
            .clickable(enabled = canSave) {
                keyboardController?.hide()
                onSave(normalizedName)
            },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(
                    if (isSaving) R.string.profile_name_saving else R.string.profile_name_save,
                ),
                color = if (canSave || isSaving) Color.White else AchatMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Suppress("DEPRECATION")
private fun showSoftwareKeyboard(inputMethodManager: InputMethodManager, view: android.view.View) {
    inputMethodManager.showSoftInput(view, InputMethodManager.SHOW_FORCED)
}

@Composable
internal fun TopUpScreen(
    selectedNavigation: Int,
    selectedProductId: String?,
    productSelectionEnabled: Boolean = true,
    state: TopUpUiState,
    diamondBalance: Int = state.diamondBalance,
    isVip: Boolean? = null,
    onSubscription: () -> Unit = {},
    purchaseState: TopUpPurchaseState,
    checkoutState: TopUpCheckoutState = TopUpCheckoutState.Idle,
    isReconciling: Boolean = false,
    onProductSelect: (String) -> Unit,
    onPreparePayment: () -> Unit,
    onRetry: () -> Unit,
    onNavigationSelect: (Int) -> Unit,
    purchaseOperationBusy: Boolean = false,
    canResumeOfficialReady: Boolean = false,
) {
    val catalog = state.catalog
    val packs = catalog?.products.orEmpty().filter { it.canDisplayForPurchase(catalog?.userInfo) }.mapIndexed { index, product ->
        product.toCreditPackPresentation(catalog?.userInfo, index)
    }
    val selectedPack = packs.firstOrNull { it.id == selectedProductId }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        TopUpHeader(diamondBalance = diamondBalance, isVip = isVip, onSubscription = onSubscription)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            DiamondIcon(8.dp)
            Spacer(Modifier.width(7.dp))
            Text(
                text = stringResource(R.string.choose_pack),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(AchatPink.copy(alpha = 0.7f), Color.Transparent),
                        ),
                    ),
            )
        }
        Spacer(Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                state.isLoading -> TopUpStatusMessage(stringResource(R.string.top_up_loading))
                !state.errorMessage.isNullOrBlank() -> TopUpErrorState(state.errorMessage, onRetry)
                packs.isEmpty() -> TopUpStatusMessage(stringResource(R.string.top_up_empty))
                else -> {
                    packs.forEach { pack ->
                        val selected = pack.id == selectedProductId
                        CreditPackCard(
                            pack = pack,
                            selected = selected,
                            enabled = productSelectionEnabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(creditPackHeightDp(selected).dp),
                            onSelect = { onProductSelect(pack.id) },
                        )
                    }
                }
            }
        }
        if ((selectedPack != null && !state.isLoading && state.errorMessage.isNullOrBlank()) ||
            purchaseState != TopUpPurchaseState.Idle || checkoutState != TopUpCheckoutState.Idle) {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .background(Color(0xF5090D19), RoundedCornerShape(12.dp))
                    .border(1.dp, AchatCyan.copy(alpha = 0.22f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                if (!state.isLoading && state.errorMessage.isNullOrBlank()) {
                    selectedPack?.let { pack ->
                        Spacer(Modifier.height(1.dp))
                        Row(
                            modifier = Modifier.align(Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            DiamondIcon(7.dp)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    R.string.credit_pack_summary,
                                    pack.credits + (pack.bonus ?: 0),
                                ),
                                color = AchatMuted,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        TopUpPurchaseStatus(purchaseState, checkoutState)
                        if (isReconciling) {
                            TopUpInlineStatus(stringResource(R.string.top_up_payment_waiting), AchatCyan)
                        }
                        Spacer(Modifier.height(8.dp))
                        val isPreparing = purchaseOperationBusy || purchaseState is TopUpPurchaseState.Preparing
                        val terminalCheckout = checkoutState is TopUpCheckoutState.Failed ||
                            checkoutState == TopUpCheckoutState.Cancelled ||
                            checkoutState == TopUpCheckoutState.UserCancelled ||
                            checkoutState == TopUpCheckoutState.TimedOut ||
                            checkoutState is TopUpCheckoutState.Succeeded
                        val awaitingConfirmation = checkoutState is TopUpCheckoutState.AwaitingPayment
                        val readyOfficial = (purchaseState as? TopUpPurchaseState.OfficialReady)?.record
                            ?.let { !it.officialLaunchRequiresUserAction } == true
                        val isReady = ((readyOfficial && !canResumeOfficialReady) || purchaseState is TopUpPurchaseState.ThirdPartyReady) && !terminalCheckout
                        StartChatButton(
                            label = when {
                                isPreparing || isReconciling -> stringResource(R.string.top_up_preparing)
                                awaitingConfirmation -> stringResource(R.string.top_up_check_payment_status)
                                isReady -> stringResource(R.string.top_up_ready)
                                checkoutState is TopUpCheckoutState.Failed && checkoutState.actionRes != null ->
                                    stringResource(checkoutState.actionRes)
                                purchaseState is TopUpPurchaseState.Error || terminalCheckout ->
                                    stringResource(R.string.top_up_try_again)
                                else -> stringResource(R.string.top_up_continue)
                            },
                            enabled = !isPreparing && !isReady && !isReconciling,
                            onClick = onPreparePayment,
                        )
                        Spacer(Modifier.height(2.dp))
                    }
                }
                if ((selectedPack == null || state.isLoading || !state.errorMessage.isNullOrBlank()) &&
                    (purchaseState != TopUpPurchaseState.Idle || checkoutState != TopUpCheckoutState.Idle)) {
                    TopUpPurchaseStatus(purchaseState, checkoutState)
                    StartChatButton(
                        label = stringResource(R.string.top_up_try_again),
                        enabled = !purchaseOperationBusy && !isReconciling && (checkoutState is TopUpCheckoutState.Failed ||
                            checkoutState == TopUpCheckoutState.Cancelled || checkoutState == TopUpCheckoutState.UserCancelled ||
                            checkoutState == TopUpCheckoutState.TimedOut),
                        onClick = onPreparePayment,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        BottomNavigation(
            selectedIndex = selectedNavigation,
            onSelect = onNavigationSelect,
        )
    }
}

@Composable
private fun TopUpPurchaseStatus(state: TopUpPurchaseState, checkoutState: TopUpCheckoutState) {
    when (checkoutState) {
        TopUpCheckoutState.Idle -> Unit
        TopUpCheckoutState.Launching -> TopUpInlineStatus(stringResource(R.string.top_up_preparing), AchatCyan)
        TopUpCheckoutState.Closing -> TopUpInlineStatus(stringResource(R.string.top_up_payment_waiting), AchatCyan)
        is TopUpCheckoutState.AwaitingPayment -> TopUpInlineStatus(
            if (checkoutState.pendingStorePurchase) stringResource(R.string.top_up_payment_pending)
            else stringResource(R.string.top_up_payment_waiting),
            AchatCyan,
        )
        is TopUpCheckoutState.Succeeded -> TopUpInlineStatus(stringResource(R.string.top_up_payment_success), AchatCyan)
        is TopUpCheckoutState.Failed -> TopUpInlineStatus(
            if (checkoutState.recoverySummary != null) diagnosticString(
                checkoutState.messageRes?.let { stringResource(it,*checkoutState.messageArgs.toTypedArray()) } ?: checkoutState.message,
                topUpFailureDiagnosticCode(checkoutState.messageRes),
            ) + "\n${checkoutState.recoverySummary}" else diagnosticString(checkoutState.messageRes?.let { stringResource(it,*checkoutState.messageArgs.toTypedArray()) } ?: checkoutState.message,topUpFailureDiagnosticCode(checkoutState.messageRes)), AchatPink,
        )
        TopUpCheckoutState.Cancelled -> TopUpInlineStatus(stringResource(R.string.top_up_payment_cancelled), AchatMuted)
        TopUpCheckoutState.UserCancelled -> TopUpInlineStatus(
            diagnosticString(stringResource(R.string.top_up_payment_cancelled), "E-603"), AchatMuted,
        )
        TopUpCheckoutState.TimedOut -> TopUpInlineStatus(stringResource(R.string.top_up_payment_timeout), AchatPink)
    }
    if (checkoutState != TopUpCheckoutState.Idle) return
    when (state) {
        TopUpPurchaseState.Idle,
        is TopUpPurchaseState.Preparing,
        -> Unit
        is TopUpPurchaseState.Error -> Text(
            text = state.messageRes?.let { stringResource(it) } ?: state.message,
            color = AchatPink,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth(),
        )
        is TopUpPurchaseState.OfficialReady -> PaymentRouteReadyCard(
            title = stringResource(R.string.top_up_official_ready),
            channelCode = state.channelCode,
        )
        is TopUpPurchaseState.ThirdPartyReady -> PaymentRouteReadyCard(
            title = stringResource(R.string.top_up_third_party_ready),
            channelCode = state.channelCode,
        )
    }
}

internal fun walletTransactionDisplayAmount(amount: Int, type: String): Long = when (type) {
    "income" -> kotlin.math.abs(amount.toLong())
    "expense" -> -kotlin.math.abs(amount.toLong())
    else -> amount.toLong()
}

internal fun formatWalletTransactionAmount(amount: Int, type: String): String {
    val signedAmount = walletTransactionDisplayAmount(amount, type)
    return (if (signedAmount >= 0) "+" else "") + signedAmount.toString()
}

@Composable
private fun TopUpInlineStatus(text: String, color: Color) {
    Text(text, color = color, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun ThirdPartyCheckoutOverlay(
    route: TopUpPurchaseState.ThirdPartyReady,
    onLoaded: (url: String?, htmlExcerpt: String?) -> Unit,
    onError: (url: String?, message: String) -> Unit,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onExpired: () -> Unit,
    recoveryMessageRes: Int? = null,
    recoveryActionRes: Int? = null,
) {
    var reloadSerial by remember(route.record.key) { mutableIntStateOf(0) }
    var pageLoadFailed by remember(route.record.key) { mutableStateOf(false) }
    val expiresAt = route.record.checkoutDeadline
    var remaining by remember(route.record.key, expiresAt, route.record.openedAt) {
        val now = System.currentTimeMillis()
        mutableStateOf(if (route.record.expired(now)) 0L else expiresAt?.minus(now)?.coerceAtLeast(0L))
    }
    LaunchedEffect(route.record.key, expiresAt, route.record.openedAt) {
        if (expiresAt == null) return@LaunchedEffect
        while (true) {
            val now = System.currentTimeMillis()
            val duration = if (route.record.expired(now)) 0L else (expiresAt - now).coerceAtLeast(0L)
            remaining = duration
            if (duration == 0L) { onExpired(); break }
            delay(minOf(duration, 1_000L))
        }
    }
    BackHandler(onBack = onClose)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070812))
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(route.channelCode, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(
                stringResource(R.string.top_up_close_checkout),
                color = AchatCyan,
                modifier = Modifier.clickable(onClick = onClose).padding(8.dp),
            )
        }
        remaining?.let { duration ->
            val seconds = (duration + 999L) / 1_000L
            Text(
                stringResource(R.string.top_up_checkout_remaining,
                    String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)),
                color = AchatMuted, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        if (remaining != 0L && (pageLoadFailed || recoveryMessageRes != null)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (pageLoadFailed) diagnosticString(stringResource(R.string.top_up_payment_network_error), "E-303")
                    else stringResource(recoveryMessageRes ?: R.string.top_up_payment_network_error), color = AchatPink,
                    style = MaterialTheme.typography.bodySmall)
                StartChatButton(
                    label = stringResource(if (pageLoadFailed) R.string.top_up_retry else recoveryActionRes ?: R.string.top_up_retry),
                    enabled = remaining != 0L,
                    onClick = {
                        if (expiresAt != null && expiresAt <= System.currentTimeMillis()) onExpired()
                        else {
                            pageLoadFailed = false
                            reloadSerial += 1
                            onRetry()
                        }
                    },
                )
            }
        }
        if (remaining == 0L) {
            TopUpInlineStatus(stringResource(R.string.top_up_payment_timeout), AchatPink)
        } else {
        key(route.record.key, reloadSerial) { AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    val checkoutWebView = this
                    CookieManager.getInstance().apply {
                        setAcceptCookie(true)
                        setAcceptThirdPartyCookies(checkoutWebView, true)
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val target = request?.url ?: return true
                            if (target.scheme != "https") {
                                pageLoadFailed = true
                                onError(target.toString(), "Blocked insecure checkout navigation")
                                return true
                            }
                            return false
                        }
                        override fun onPageFinished(view: WebView?, url: String?) {
                            view?.evaluateJavascript(THIRD_PARTY_CHECKOUT_HTML_SCRIPT) { value ->
                                onLoaded(url, decodeCheckoutHtmlExcerpt(value))
                            } ?: onLoaded(url, null)
                        }
                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?,
                        ) {
                            if (request?.isForMainFrame != true) return
                            pageLoadFailed = true
                            onError(request.url?.toString(), error?.description?.toString().orEmpty())
                        }
                    }
                    loadUrl(route.paymentUrl)
                }
            },
            onRelease = { view ->
                view.stopLoading()
                view.destroy()
            },
        ) }
        }
    }
}

private const val THIRD_PARTY_CHECKOUT_HTML_LIMIT = 65536
private const val THIRD_PARTY_CHECKOUT_HTML_SCRIPT =
    "(function(){return document.documentElement ? document.documentElement.outerHTML : (document.body ? document.body.innerText : '');})()"

private fun decodeCheckoutHtmlExcerpt(value: String?): String? {
    val raw = value?.trim()?.takeIf { it.isNotEmpty() && it != "null" } ?: return null
    val decoded = runCatching { JSONArray("[$raw]").optString(0) }.getOrElse { raw.trim('"') }
    return decoded.takeIf(String::isNotBlank)?.take(THIRD_PARTY_CHECKOUT_HTML_LIMIT)
}

@Composable
private fun PaymentRouteReadyCard(title: String, channelCode: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xB20A111C))
            .border(1.dp, AchatCyan.copy(alpha = 0.38f), RoundedCornerShape(8.dp))
            .padding(12.dp),
    ) {
        Text(title, color = AchatCyan, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(3.dp))
        Text(channelCode, color = Color.White, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(3.dp))
        Text(
            stringResource(R.string.top_up_phase_three_note),
            color = AchatMuted,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun TopUpStatusMessage(message: String) {
    Box(
        modifier = Modifier.fillMaxWidth().height(180.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(message, color = AchatMuted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun TopUpErrorState(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().height(180.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(message, color = AchatPink, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.top_up_retry),
            color = AchatCyan,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .border(1.dp, AchatCyan.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                .clickable(onClick = onRetry)
                .padding(horizontal = 18.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun TopUpHeader(diamondBalance: Int, isVip: Boolean?, onSubscription: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = stringResource(R.string.system_credits),
                color = AchatPink,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = stringResource(R.string.top_up_title),
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        VipBalanceActions(isVip, diamondBalance, onSubscription)
    }
}

@Composable
private fun CreditPackCard(
    pack: CreditPack,
    selected: Boolean,
    enabled: Boolean = true,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderBrush = if (selected) {
        Brush.linearGradient(listOf(AchatCyan.copy(alpha = 0.95f), AchatPink.copy(alpha = 0.82f)))
    } else {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.03f)))
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(
                Brush.horizontalGradient(
                    if (selected) {
                        listOf(Color(0xEE16244A), Color(0xEE161126))
                    } else {
                        listOf(Color(0xD90C1324), Color(0xD9080A13))
                    },
                ),
            )
            .border(1.dp, borderBrush, RoundedCornerShape(6.dp))
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
    ) {
        if (!selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .width(2.dp)
                    .background(pack.accentColor.copy(alpha = 0.84f)),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = if (selected) 18.dp else 18.dp,
                    vertical = if (selected) 16.dp else 16.dp,
                ),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(if (selected) 66.dp else 48.dp)
                        .clip(RoundedCornerShape(if (selected) 13.dp else 8.dp))
                        .background(pack.accentColor.copy(alpha = 0.08f))
                        .border(
                            1.dp,
                            pack.accentColor.copy(alpha = 0.55f),
                            RoundedCornerShape(if (selected) 13.dp else 8.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    val iconSize = if (selected) 30.dp else 21.dp
                    DiamondOutlineIcon(tint = pack.accentColor, modifier = Modifier.size(iconSize))
                    pack.iconUrl?.let { iconUrl ->
                        AsyncImage(
                            model = iconUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(iconSize),
                        )
                    }
                }
                Spacer(Modifier.width(if (selected) 17.dp else 14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = pack.credits.toString(),
                            color = Color.White,
                            fontSize = if (selected) 30.sp else 25.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = stringResource(R.string.credit_pack_unit),
                            color = pack.accentColor,
                            fontSize = if (selected) 11.sp else 8.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    if (pack.description.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (selected) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF33F7C8)),
                                )
                                Spacer(Modifier.width(7.dp))
                            }
                            Text(
                                text = pack.description,
                                color = Color(0xFF9AA0B4),
                                fontSize = if (selected) 13.sp else 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (pack.badgeText != null || pack.bonus != null || pack.badgeTextRes != null) {
                    BonusBadge(pack = pack, selected = selected)
                }
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.07f)),
            )
            Spacer(Modifier.height(if (selected) 13.dp else 11.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (selected) stringResource(R.string.credit_pack_protocol) else pack.tierLabel,
                    color = AchatMuted,
                    style = MaterialTheme.typography.labelSmall,
                    letterSpacing = 0.8.sp,
                )
                Spacer(Modifier.weight(1f))
                pack.originalPrice?.let { originalPrice ->
                    Text(
                        text = originalPrice,
                        color = AchatMuted,
                        fontSize = if (selected) 13.sp else 11.sp,
                        textDecoration = TextDecoration.LineThrough,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = pack.price,
                    color = if (selected) AchatCyan else Color.White,
                    fontSize = if (selected) 30.sp else 22.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun BonusBadge(pack: CreditPack, selected: Boolean) {
    val label = pack.badgeText
        ?: pack.bonus?.let { stringResource(R.string.credit_pack_bonus, it) }
        ?: pack.badgeTextRes?.let { stringResource(it) }
        ?: return
    Text(
        text = label,
        color = Color.White,
        fontSize = if (selected) 12.sp else 10.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(CutCornerShape(topStart = 7.dp, bottomEnd = 7.dp))
            .background(Brush.horizontalGradient(listOf(AchatPink, Color(0xFF7A52E8))))
            .padding(horizontal = if (selected) 13.dp else 9.dp, vertical = if (selected) 7.dp else 5.dp),
    )
}

@Composable
private fun DiamondOutlineIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val path = Path().apply {
            moveTo(size.width * 0.5f, size.height * 0.05f)
            lineTo(size.width * 0.94f, size.height * 0.42f)
            lineTo(size.width * 0.5f, size.height * 0.95f)
            lineTo(size.width * 0.06f, size.height * 0.42f)
            close()
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Round),
        )
    }
}

@Composable
private fun StartChatButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xFF30DDF3), Color(0xFF7D55E9), AchatPink)
                        .map { if (enabled) it else it.copy(alpha = 0.42f) },
                ),
            )
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.width(8.dp))
        Text("➜", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun UploadPhotoScreen(
    selectedNavigation: Int,
    onBack: () -> Unit,
    onNavigationSelect: (Int) -> Unit,
    onInsufficientBalanceTopUp: () -> Unit,
    diamondBalance: Int,
    balanceSnapshot: () -> Int?,
    loadGenerationBalance: suspend () -> Int?,
    walletFallback: WalletBalanceFallback,
    analyticsVipStatus: Boolean? = null,
    selectedTemplate: SelectedGenerationTemplate?,
    previewActive: Boolean = true,
    checkVipMembership: suspend () -> Boolean?,
    onVipRequired: () -> Unit,
    trackedTasks: List<TrackedGenerationTask>,
    onTaskCreated: (VisualGenerationTask, TrackedGenerationTask) -> Unit,
    onBalanceClick: () -> Unit,
    analytics: yumo.achat.core.analytics.EventTracker,
    analyticsUserId: String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val reportSuccess = stringResource(R.string.report_success)
    var reportTarget by remember(selectedTemplate?.templateId) { mutableStateOf<String?>(null) }
    val appContext = context.applicationContext
    val repository = remember(appContext) { createAchatRepository(appContext) }
    val scope = rememberCoroutineScope()
    val generationAnalytics = remember(analytics, analyticsUserId) {
        GenerationAnalytics(analytics) { analyticsUserId }
    }
    val createStartedAt = remember(selectedTemplate?.templateId) { System.currentTimeMillis() }
    LaunchedEffect(selectedTemplate?.templateId) {
        withFrameNanos { };withFrameNanos { }
        selectedTemplate?.let { generationAnalytics.event(it.analyticsContext(), "face_swap_create_view", mapOf("load_duration" to (System.currentTimeMillis()-createStartedAt))) }
    }
    var selectedImageUriString by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedImageUri = selectedImageUriString?.let(Uri::parse)
    var uploadedResourceId by rememberSaveable { mutableStateOf<String?>(null) }
    var generationSubmissionKey by rememberSaveable { mutableStateOf<GenerationSubmissionKey?>(null) }
    var currentTask by remember { mutableStateOf<VisualGenerationTask?>(null) }
    var uploadInProgress by remember { mutableStateOf(false) }
    var uploadMessage by remember { mutableStateOf<TransientMessage?>(null) }
    var uploadMessageSerial by remember { mutableIntStateOf(0) }
    val chooseFirstMessage = stringResource(R.string.upload_choose_first)
    val liveTemplateRequired = stringResource(R.string.live_template_required)
    val taskCreatedPattern = stringResource(R.string.task_created)
    val taskStatusPattern = stringResource(R.string.task_status)
    val taskSucceededPattern = stringResource(R.string.task_succeeded)
    val taskFailedPattern = stringResource(R.string.task_failed)
    val uploadFailedMessage = stringResource(R.string.upload_failed)
    val templateVipRequiredMessage = stringResource(R.string.template_vip_required)
    val templateVipCheckFailedMessage = stringResource(R.string.template_vip_check_failed)
    val uploadSuccessPattern = stringResource(R.string.upload_success)
    fun showUploadMessage(
        text: String,
        tone: TransientMessageTone = TransientMessageTone.Neutral,
    ) {
        uploadMessageSerial += 1
        uploadMessage = TransientMessage(
            id = uploadMessageSerial.toLong(),
            text = text,
            tone = tone,
        )
    }
    fun uploadSelectedPhoto(uri: Uri) {
        uploadInProgress = true
        uploadMessage = null
        scope.launch {
            try {
                val uploadContext = selectedTemplate?.analyticsContext()
                uploadContext?.let { generationAnalytics.event(it, "face_swap_img_upload_start") }
                val resource = repository.uploadSourceImage(uri)
                uploadContext?.let { ctx ->
                    val size = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }.takeIf { it != null && it >= 0 } }.getOrNull()
                    generationAnalytics.event(ctx, "face_swap_img_upload_success", size?.let { mapOf("img_size" to it / 1024.0) } ?: emptyMap())
                }
                uploadedResourceId = resource.id
                showUploadMessage(
                    text = uploadSuccessPattern.format(resource.id.take(8)),
                    tone = TransientMessageTone.Success,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                uploadedResourceId = null
                selectedTemplate?.let { generationAnalytics.event(it.analyticsContext(), "face_swap_img_upload_fail", mapOf("error_code" to "upload_failed", "error_msg" to "upload_failed")) }
                showUploadMessage(
                    text = context.diagnosticMessage(operationUserMessage(error, uploadFailedMessage), imageUploadDiagnostic(error)),
                    tone = TransientMessageTone.Error,
                )
            } finally {
                uploadInProgress = false
            }
        }
    }
    val pickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            return@rememberLauncherForActivityResult
        }
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        selectedImageUriString = uri.toString()
        uploadedResourceId = null
        generationSubmissionKey = null
        currentTask = null
        uploadSelectedPhoto(uri)
    }
    fun launchPhotoPicker() {
        if (!uploadInProgress) {
            runCatching {
                pickerLauncher.launch(
                    Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI).apply {
                        type = "image/*"
                    },
                )
            }
        }
    }

    val trackedCurrentTask = currentTask?.taskId?.let { taskId ->
        trackedTasks.firstOrNull { it.taskId == taskId }
    }
    LaunchedEffect(trackedCurrentTask?.taskId, trackedCurrentTask?.status) {
        val task = trackedCurrentTask ?: return@LaunchedEffect
        if (task.isFinished) {
            val requestId = generationSubmissionKey?.idempotencyKey
            val initial = currentTask
            val template = selectedTemplate
            if (requestId != null && initial != null && template != null) {
                generationAnalytics.terminalResult(
                    template.analyticsContext(),
                    requestId,
                    initial.copy(status = task.status, errorMessage = task.errorMessage),
                    task.submittedAtMillis,
                )
            }
            if (task.status == "succeeded") {
                showUploadMessage(
                    text = taskSucceededPattern.format(task.taskId.take(8)),
                    tone = TransientMessageTone.Success,
                )
            } else {
                showUploadMessage(
                    text = context.diagnosticMessage(
                        taskFailedPattern.format(apiEnvelopeUserMessage(task.errorMessage, task.status)), "E-401",
                    ),
                    tone = TransientMessageTone.Error,
                )
            }
            return@LaunchedEffect
        }

        showUploadMessage(taskStatusPattern.format(task.taskId.take(8), task.status))
    }

    Column(
        modifier = modifier
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        UploadPhotoHeader(onBack = onBack, diamondBalance = diamondBalance, onBalanceClick = onBalanceClick)
        Spacer(Modifier.height(22.dp))
        Text(
            text = stringResource(R.string.template_preview_heading),
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(7.dp))
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            TemplatePreviewPanel(
                media = selectedTemplate?.previewMedia ?: TemplatePreviewMedia.LocalPlaceholder,
                durationSeconds = selectedTemplate?.durationSeconds ?: 5,
                isPlaying = previewActive && selectedTemplate?.previewMedia is TemplatePreviewMedia.RemoteVideo,
                modifier = Modifier.fillMaxSize(),
            )
            selectedTemplate?.let { template ->
                MediaReportIconButton(
                    onClick = { reportTarget = template.templateId },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.template_upload_heading),
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        PhotoUploadPanel(
            selectedImage = selectedImageUri,
            uploadMessage = uploadMessage,
            onMessageDismiss = { messageId ->
                if (uploadMessage?.id == messageId) {
                    uploadMessage = null
                }
            },
            onChoosePhoto = ::launchPhotoPicker,
            enabled = !uploadInProgress,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
        )
        Spacer(Modifier.height(10.dp))
        UploadActions(
            uploadInProgress = uploadInProgress,
            canContinue = uploadedResourceId != null,
            onChoosePhoto = ::launchPhotoPicker,
            onContinue = {
                if (uploadInProgress) return@UploadActions
                selectedTemplate?.let { generationAnalytics.clickGenerate(it.analyticsContext(), java.util.UUID.randomUUID().toString(), balanceSnapshot(), analyticsVipStatus) }
                val resourceId = uploadedResourceId
                if (resourceId == null) {
                    showUploadMessage(chooseFirstMessage, TransientMessageTone.Error)
                    return@UploadActions
                }
                val template = selectedTemplate
                if (template == null || template.templateId.isBlank()) {
                    showUploadMessage(liveTemplateRequired, TransientMessageTone.Error)
                    return@UploadActions
                }
                uploadInProgress = true
                uploadMessage = null
                val submissionKey = nextGenerationSubmissionKey(
                    previous = generationSubmissionKey,
                    templateId = template.templateId,
                    quality = template.quality,
                    resourceId = resourceId,
                    catalogContext = template.catalogContext,
                )
                val freshRequest=generationSubmissionKey?.idempotencyKey!=submissionKey.idempotencyKey
                scope.launch {
                    try {
                        when (yumo.achat.core.backend.checkTemplateContinueAccess(template.vip, checkVipMembership)) {
                            yumo.achat.core.backend.TemplateVipAccess.SubscriptionRequired -> {
                                generationAnalytics.event(template.analyticsContext(), "face_swap_check_vip_result", mapOf("check_result" to "reject"))
                                generationAnalytics.event(template.analyticsContext(), "face_swap_redirect_subscribe", mapOf("source" to "face_swap_vip_limit"))
                                showUploadMessage(templateVipRequiredMessage, TransientMessageTone.Error)
                                onVipRequired()
                                return@launch
                            }
                            yumo.achat.core.backend.TemplateVipAccess.CheckRequired -> {
                                showUploadMessage(templateVipCheckFailedMessage, TransientMessageTone.Error)
                                return@launch
                            }
                            yumo.achat.core.backend.TemplateVipAccess.Allowed -> Unit
                        }
                        if(template.vip) generationAnalytics.event(template.analyticsContext(), "face_swap_check_vip_result", mapOf("check_result" to "pass"))
                        val usableBalance=loadGenerationBalance()
                        generationAnalytics.checkCoins(template.analyticsContext(),usableBalance,template.quotedDiamondCost)
                        if(usableBalance!=null && usableBalance < template.quotedDiamondCost) {
                            generationAnalytics.event(template.analyticsContext(), "face_swap_redirect_coin_shop", mapOf("source" to "face_swap_coin_insufficient"))
                            onInsufficientBalanceTopUp()
                            return@launch
                        }
                        val submittedAtMillis = System.currentTimeMillis()
                        val calculationKey="gen:${submissionKey.idempotencyKey}"
                        generationSubmissionKey = submissionKey
                        walletFallback.begin(calculationKey,freshRequest)
                        val task = try {
                            repository.createVisualGenerationTask(
                                modality = template.modality,
                                templateId = template.templateId,
                                quality = template.quality,
                                resourceId = resourceId,
                                idempotencyKey = submissionKey.idempotencyKey,
                                catalogContext = template.catalogContext,
                            )
                        } catch (cancelled: CancellationException) {
                            walletFallback.failed(calculationKey,false)
                            throw cancelled
                        } catch (error: Exception) {
                            val definite=yumo.achat.app.analytics.generationCreationFailure(error)!=null || yumo.achat.core.backend.isTemplateVipRejection(error) || (error as? yumo.achat.core.backend.AchatBackendHttpException)?.statusCode in setOf(401,402)
                            walletFallback.failed(calculationKey,definite)
                            generationAnalytics.vipRejected(template.analyticsContext(), error, analyticsUserId)
                            generationAnalytics.creationRejected(template.analyticsContext(), submissionKey.idempotencyKey, error, analyticsUserId)
                            throw error
                        }

                        walletFallback.debit(calculationKey,"task:${task.taskId}",task.debitSnapshot,task.confirmedChargedAmount)
                        generationAnalytics.submit(template.analyticsContext(), submissionKey.idempotencyKey, task, analyticsUserId)
                        currentTask = task
                        onTaskCreated(
                            task,
                            task.toTrackedGenerationTask(template.title).copy(
                                requestId = submissionKey.idempotencyKey,
                                templateId = template.templateId,
                                categoryId = template.categoryId,
                                quality = template.quality,
                                diamondCost = task.diamondCost,
                                source = template.source,
                                submittedAtMillis = submittedAtMillis,
                                ownerUserId = analyticsUserId.orEmpty(),
                                vip = template.vip,
                            ),
                        )
                        showUploadMessage(taskCreatedPattern.format(task.taskId.take(8), task.status))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        if (yumo.achat.core.backend.isTemplateVipRejection(error)) {
                            generationAnalytics.event(template.analyticsContext(),"face_swap_redirect_subscribe",mapOf("source" to "face_swap_vip_limit"))
                            showUploadMessage(templateVipRequiredMessage, TransientMessageTone.Error)
                            onVipRequired()
                            return@launch
                        }
                        showUploadMessage(
                            text = context.diagnosticMessage(operationUserMessage(error, uploadFailedMessage), generationSubmissionDiagnostic(error)),
                            tone = TransientMessageTone.Error,
                        )
                        val topUpRouteDelayMillis = if(yumo.achat.app.analytics.controlledGenerationReason(error) == "insufficient") 0L else generationTopUpRouteDelayMillis(error.message)
                        if (topUpRouteDelayMillis != null) {
                            delay(topUpRouteDelayMillis)
                            generationAnalytics.event(template.analyticsContext(),"face_swap_redirect_coin_shop",mapOf("source" to "face_swap_coin_insufficient"))
                            onInsufficientBalanceTopUp()
                        }
                    } finally {
                        uploadInProgress = false
                    }
                }
            },
        )
        Spacer(Modifier.height(12.dp))
        BottomNavigation(
            selectedIndex = selectedNavigation,
            onSelect = onNavigationSelect,
        )
    }
    reportTarget?.let { mediaId ->
        MediaReportSheet(
            mediaId = mediaId,
            onDismiss = { reportTarget = null },
            onSuccess = {
                reportTarget = null
                Toast.makeText(context, reportSuccess, Toast.LENGTH_SHORT).show()
            },
        )
    }
}

@Composable
private fun UploadPhotoHeader(onBack: () -> Unit, diamondBalance: Int, onBalanceClick: () -> Unit) {
    val backDescription = stringResource(R.string.back_to_templates_description)
    val balanceDescription = stringResource(R.string.balance_panel_description)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x78101524))
            .border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackGlyph(
                modifier = Modifier
                    .size(28.dp)
                    .semantics { contentDescription = backDescription }
                    .clickable(onClick = onBack),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = stringResource(R.string.upload_photo_title),
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Row(
            modifier = Modifier
                .height(30.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, AchatCyan.copy(alpha = 0.34f), RoundedCornerShape(12.dp))
                .background(Color(0xB20A111C))
                .clickable(onClick = onBalanceClick)
                .padding(horizontal = 11.dp)
                .semantics { contentDescription = balanceDescription },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DiamondIcon(11.dp)
            Spacer(Modifier.width(6.dp))
            Text(diamondBalance.toString(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun BackgroundGlow() {
    Canvas(Modifier.fillMaxSize()) {
        drawCircle(
            brush = Brush.radialGradient(
                listOf(AchatPink.copy(alpha = 0.16f), Color.Transparent),
                Offset(size.width * 0.08f, size.height * 0.3f),
                size.width * 0.75f,
            ),
            radius = size.width * 0.75f,
            center = Offset(size.width * 0.08f, size.height * 0.3f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                listOf(AchatCyan.copy(alpha = 0.1f), Color.Transparent),
                Offset(size.width, size.height * 0.08f),
                size.width * 0.65f,
            ),
            radius = size.width * 0.65f,
            center = Offset(size.width, size.height * 0.08f),
        )
    }
}

@Composable
private fun Header(@Suppress("UNUSED_PARAMETER") section: TemplateSection, diamondBalance: Int,
    onBalanceClick: () -> Unit, isVip: Boolean?, onSubscription: () -> Unit, onSettings: () -> Unit = {}) {
    ZorvBrandHeader(diamondBalance, isVip, onSettings, onSubscription, onBalanceClick, horizontalPadding = 4.dp)
}

@Composable
private fun TemplateBackendStatus(
    isLoading: Boolean,
    errorMessage: String?,
    selectedTemplate: VisualTemplate?,
) {
    if (!shouldShowTemplateBackendStatus(isLoading, errorMessage, selectedTemplate != null)) return
    val statusText = when {
        isLoading -> stringResource(R.string.backend_loading_templates)
        errorMessage != null -> stringResource(R.string.backend_templates_offline)
        else -> stringResource(R.string.backend_templates_placeholder)
    }
    if (statusText.isBlank()) {
        return
    }
    Spacer(Modifier.height(5.dp))
    Text(
        text = statusText,
        color = if (errorMessage != null) AchatPink else AchatMuted,
        fontSize = 9.sp,
        fontWeight = FontWeight.Medium,
    )
}

@Preview(widthDp = 375, heightDp = 812, showBackground = true)
@Composable
private fun ImageToVideoPreview() {
    AchatTheme {
        ImageToVideoScreen()
    }
}

@Composable
private fun CreationCard(task: TrackedGenerationTask, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.aspectRatio(0.7f)
        .background(Color(0xFF141023))
        .border(1.dp, Brush.linearGradient(listOf(AchatCyan, Color(0xFF7928CA), AchatPink)), androidx.compose.ui.graphics.RectangleShape)
        .semantics { contentDescription = task.title }
        .clickable(enabled = task.canOpenResult, onClick = onOpen), contentAlignment = Alignment.Center) {
        val image = task.thumbnailUrl?.takeIf { it.isNotBlank() } ?: task.resultUrl?.takeIf { task.canPreviewAsImage }
        if (image != null) MyTaskProgressiveImage(imageUrl = image, thumbnailUrl = null,
            contentDescription = task.title, contentScale = ContentScale.Crop, widthPx = 400, heightPx = 570,
            modifier = Modifier.fillMaxSize().padding(3.dp))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000)))))
        if (task.canOpenResult && !task.canPreviewAsImage) {
            androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_me_play),
                contentDescription = stringResource(R.string.me_open_creation), tint = Color.Unspecified, modifier = Modifier.size(44.dp))
        }
        if (!task.canOpenResult) {
            Column(Modifier.align(Alignment.BottomCenter).padding(12.dp)) {
                Text(task.title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(task.status, color = AchatCyan, fontSize = 12.sp)
                if (task.status == "failed" && !task.errorMessage.isNullOrBlank()) {
                    Text(task.errorMessage, color = AchatPink, fontSize = 10.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
