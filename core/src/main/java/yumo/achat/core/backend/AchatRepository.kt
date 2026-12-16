package yumo.achat.core.backend

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

interface StorePaymentGateway {
    suspend fun createStoreOrder(productId: String): StoreOrder
    suspend fun initializeStorePayment(orderId: String): PaymentInitialization
    suspend fun storePaymentStatus(orderId: String): PaymentOrderStatus
    suspend fun reportStorePaymentEvent(
        orderId: String,
        eventType: String,
        channelCode: String,
        openMode: String,
        url: String = "",
        errorCode: String = "",
        errorMessage: String = "",
    )
}

interface ProfileEditingGateway {
    suspend fun updateProfileName(name: String): UserProfile
    suspend fun updateProfileAvatar(uri: Uri): UserProfile
}

class AchatRepository(
    context: Context,
    configuration: AchatBackendConfiguration = AchatBackendConfiguration.Default,
    attribution: BackendAttribution = NoOpBackendAttribution(configuration),
    onLoginResult: (Boolean, String?, String?) -> Unit = { _, _, _ -> },
) : StorePaymentGateway, ProfileEditingGateway, ShortDramaPlaybackGateway, ShortDramaDiscoveryGateway, yumo.achat.core.live.LiveGateway, yumo.achat.core.live.LiveNotificationGateway {
    private val appContext = context.applicationContext
    private val client = AchatBackendClient(configuration)
    private val liveAttribution = attribution
    private val sessionManager = AchatSessionManager.application(context, configuration, attribution, onLoginResult)
    val sessionInvalidated: kotlinx.coroutines.flow.StateFlow<Boolean> = sessionManager.sessionInvalidated

    override fun notificationSignals(streamUrl: String): kotlinx.coroutines.flow.Flow<Unit> = kotlinx.coroutines.flow.callbackFlow {
        val owner = sessionManager.session() ?: throw SignedOutException()
        val backoff = java.util.concurrent.atomic.AtomicLong(1000L)
        while (!isClosedForSend) {
            val current = sessionManager.session()
            if (current?.userId != owner.userId || current.epoch != owner.epoch) throw CancellationException("Live owner changed")
            try {
                sessionManager.authenticatedCancellable { token ->
                    val authenticatedOwner = sessionManager.session()
                    if (authenticatedOwner?.userId != owner.userId || authenticatedOwner.epoch != owner.epoch) throw CancellationException("Live owner changed")
                    yumo.achat.core.live.LiveNotifications.listen(streamUrl, token, owner.userId, isCurrent = {
                        val latest = sessionManager.session()
                        latest?.userId == owner.userId && latest.epoch == owner.epoch
                    }) {
                        backoff.set(1000L)
                        trySend(Unit).isSuccess
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { kotlinx.coroutines.delay(backoff.get()); backoff.updateAndGet { (it * 2).coerceAtMost(30000L) } }
        }
    }

    override suspend fun request(method: String, path: String, body: org.json.JSONObject?): org.json.JSONObject = withContext(Dispatchers.IO) {
        val owner = sessionManager.session() ?: throw SignedOutException()
        val deviceId = sessionManager.currentDeviceId()
        sessionManager.authenticatedCancellable { token ->
            val current = sessionManager.session()
            if (current?.userId != owner.userId || current.epoch != owner.epoch) throw CancellationException("Live owner changed")
            client.liveRequest(token, owner.userId, deviceId, liveAttribution.currentId().takeIf { it.isNotBlank() }, method, path, body)
        }
    }

    override suspend fun shortDramas(page: Int, pageSize: Int, sort: String, tag: String): DramaPage<ShortDramaSummary> = withContext(Dispatchers.IO) {
        sessionManager.authenticated { client.shortDramas(it, page, pageSize, sort, tag) }
    }
    override suspend fun shortDramaHistory(page: Int, pageSize: Int): DramaPage<DramaHistoryEntry> = withContext(Dispatchers.IO) {
        sessionManager.authenticated { client.shortDramaHistory(it, page, pageSize) }
    }
    override suspend fun shortDramaAds(): List<ShortDramaAd> = withContext(Dispatchers.IO) {
        sessionManager.authenticated { client.shortDramaAds(it) }
    }

    override suspend fun homeFeed(requestId: String): HomeFeedBatch = withContext(Dispatchers.IO) {
        sessionManager.authenticated { client.homeFeed(it, requestId) }
    }

    override suspend fun acknowledgeHomeFeed(batchId: String, displayedThroughIndex: Int, idempotencyKey: String): Unit = withContext(Dispatchers.IO) {
        sessionManager.authenticated { client.acknowledgeHomeFeed(it, batchId, displayedThroughIndex, idempotencyKey) }
    }

    override suspend fun resolveDramaPreview(resolverUrl: String): ResolvedDramaPreview = withContext(Dispatchers.IO) {
        sessionManager.authenticated { client.resolveDramaPreview(it, resolverUrl) }
    }

    override suspend fun shortDramaDetail(dramaId: String): ShortDramaDetail = withContext(Dispatchers.IO) {
        sessionManager.authenticated { client.shortDramaDetail(it, dramaId) }
    }

    override suspend fun playDramaEpisode(dramaId: String, episodeId: String): DramaPlaybackGrant = withContext(Dispatchers.IO) {
        sessionManager.authenticated { client.playDramaEpisode(it, dramaId, episodeId) }
    }
    override suspend fun refreshDramaGrant(grant: String): DramaPlaybackGrant = withContext(Dispatchers.IO) {
        sessionManager.authenticated { client.refreshDramaGrant(it, grant) }
    }
    override suspend fun resolveDramaMedia(resolverUrl: String): ResolvedDramaPreview = withContext(Dispatchers.IO) {
        sessionManager.authenticated { client.resolveDramaMedia(it, resolverUrl) }
    }
    override suspend fun resolveDramaSubtitle(resolverUrl: String): ResolvedDramaPreview = withContext(Dispatchers.IO) {
        sessionManager.authenticated { client.resolveDramaSubtitle(it, resolverUrl) }
    }
    override suspend fun unlockDramaEpisodeResult(dramaId: String, episodeId: String, confirmedAmount: Int, idempotencyKey: String): DramaUnlockResult = withContext(Dispatchers.IO) {
        sessionManager.authenticated { client.unlockDramaEpisodeResult(it, dramaId, episodeId, confirmedAmount, idempotencyKey) }
    }
    override suspend fun unlockDramaEpisode(dramaId: String, episodeId: String, confirmedAmount: Int, idempotencyKey: String): Unit = withContext(Dispatchers.IO) {
        sessionManager.authenticated { client.unlockDramaEpisode(it, dramaId, episodeId, confirmedAmount, idempotencyKey) }
    }

    suspend fun authenticateStartup(): AuthSession? = withContext(Dispatchers.IO) {
        sessionManager.startupSession()
    }

    suspend fun savedSession(): AuthSession? = withContext(Dispatchers.IO) { sessionManager.session() }

    suspend fun loginAnonymously(): AuthSession = withContext(Dispatchers.IO) {
        sessionManager.loginAnonymouslyExplicit()
    }

    suspend fun prepareAnonymousDeviceIdentity(): Unit = withContext(Dispatchers.IO) {
        sessionManager.prepareAnonymousDeviceIdentity()
    }

    suspend fun prepareAccountDeviceIdentity(): Unit = withContext(Dispatchers.IO) {
        sessionManager.prepareAccountDeviceIdentity()
    }

    suspend fun register(username: String, password: String): AuthSession = withContext(Dispatchers.IO) {
        sessionManager.register(username, password)
    }

    suspend fun logout(): Unit = withContext(Dispatchers.IO) {
        sessionManager.logout()
    }

    suspend fun deleteAccount(): Unit = withContext(Dispatchers.IO) {
        sessionManager.logout(deleteAccount = true)
    }

    suspend fun loadStartupProfile(): UserProfile = userProfileSnapshot()

    suspend fun loadHomeData(startupSession: AuthSession, startupProfile: UserProfile): AchatHomeData = withContext(Dispatchers.IO) {
        coroutineScope {
            val currency = async {
                optionalBackendValue { sessionManager.authenticated(client::userCurrency) }
            }
            val videoTemplates = async {
                loadTemplateResult("Unable to load video templates") {
                    sessionManager.authenticated { token -> client.templates(token, "video", sortBy = "hot") }
                }
            }
            val imageTemplates = async {
                loadTemplateResult("Unable to load image templates") {
                    sessionManager.authenticated { token -> client.templates(token, "image", sortBy = "latest") }
                }
            }
            val loadedVideoTemplates = videoTemplates.await()
            val loadedImageTemplates = imageTemplates.await()

            AchatHomeData(
                session = startupSession,
                profile = startupProfile,
                currency = currency.await(),
                videoTemplates = loadedVideoTemplates.templates,
                imageTemplates = loadedImageTemplates.templates,
                videoTemplateErrorMessage = loadedVideoTemplates.errorMessage,
                imageTemplateErrorMessage = loadedImageTemplates.errorMessage,
                videoTemplateSessionUnavailable = loadedVideoTemplates.sessionUnavailable,
                imageTemplateSessionUnavailable = loadedImageTemplates.sessionUnavailable,
                videoTemplatePage = loadedVideoTemplates.page,
                videoTemplatesHasMore = loadedVideoTemplates.page.toLong() * loadedVideoTemplates.pageSize < loadedVideoTemplates.total,
                imageTemplatePage = loadedImageTemplates.page,
                imageTemplatesHasMore = loadedImageTemplates.page.toLong() * loadedImageTemplates.pageSize < loadedImageTemplates.total,
            )
        }
    }

    suspend fun loadTemplates(
        modality: String,
        sortBy: String,
        categoryId: String? = null,
        page: Int = 1,
        pageSize: Int = 20,
        homeFeatured: Boolean = false,
    ): TemplateLoadResult = withContext(Dispatchers.IO) {
        require(modality == "video" || modality == "image") { "Unsupported template modality" }
        loadTemplateResult("Unable to load $modality templates") {
            sessionManager.authenticated { token ->
                client.templates(
                    token = token,
                    modality = modality,
                    sortBy = sortBy,
                    categoryId = categoryId,
                    page = page,
                    pageSize = pageSize,
                    homeFeatured = homeFeatured,
                )
            }
        }
    }

    suspend fun uploadSourceImage(uri: Uri): VisualResource = withContext(Dispatchers.IO) {
        val part = prepareImageUpload {
            val resolver = appContext.contentResolver
            val contentType = resolver.getType(uri)?.takeIf { it.isNotBlank() } ?: "image/jpeg"
            val fileName = resolver.displayName(uri) ?: defaultFileName(contentType)
            val bytes = resolver.openInputStream(uri)?.use { input -> input.readBytes() }
                ?: error("Unable to read selected image")
            MultipartFormData.imagePart(
                fieldName = "image",
                fileName = fileName,
                contentType = contentType,
                bytes = bytes,
            )
        }
        sessionManager.authenticated { token -> client.uploadVisualResource(token, part) }
    }

    override suspend fun updateProfileName(name: String): UserProfile = withContext(Dispatchers.IO) {
        sessionManager.authenticated { token ->
            client.updateUserProfile(
                token = token,
                nickname = validatedProfileNickname(name),
            )
        }
    }

    override suspend fun updateProfileAvatar(uri: Uri): UserProfile = withContext(Dispatchers.IO) {
        val parts = prepareImageUpload {
            val resolver = appContext.contentResolver
            val contentType = validatedProfileAvatarContentType(resolver.getType(uri))
            val fileName = resolver.displayName(uri) ?: defaultFileName(contentType)
            val bytes = resolver.openInputStream(uri)?.use(::readProfileAvatarBytes)
                ?: error("Unable to read selected image")
            profileAvatarUploadParts(fileName, contentType, bytes)
        }
        val upload = sessionManager.authenticated { token ->
            client.uploadProfileAvatar(
                token = token,
                parts = parts,
            )
        }
        sessionManager.authenticated { token ->
            client.updateUserProfile(token = token, avatarUrl = upload.fileUrl)
        }
    }

    suspend fun createVisualGenerationTask(
        modality: String,
        templateId: String,
        quality: String,
        resourceId: String,
        idempotencyKey: String,
        catalogContext: HomeCatalogContext? = null,
    ): VisualGenerationTask = withContext(Dispatchers.IO) {
        validateGenerationCreationInputs(templateId, resourceId, idempotencyKey)
        sessionManager.authenticated { token ->
            client.createVisualGenerationTask(
                token = token,
                modality = modality,
                templateId = templateId,
                quality = quality,
                resourceId = resourceId,
                idempotencyKey = idempotencyKey,
                catalogContext = catalogContext,
            )
        }
    }

    suspend fun getVisualGenerationTask(taskId: String): VisualGenerationTask = withContext(Dispatchers.IO) {
        require(taskId.isNotBlank()) { "Task id is required" }
        sessionManager.authenticated { token -> client.visualGenerationTask(token, taskId) }
    }

    suspend fun storeCatalog(): StoreCatalog = withContext(Dispatchers.IO) {
        sessionManager.authenticated(client::storeCatalog)
    }

    suspend fun vipInfo(): VipInfo = withContext(Dispatchers.IO) { sessionManager.authenticated(client::vipInfo) }

    suspend fun membershipCatalog(): StoreCatalog = withContext(Dispatchers.IO) {
        sessionManager.authenticated(client::membershipCatalog)
    }

    suspend fun userCurrencySnapshot(): UserCurrency = withContext(Dispatchers.IO) {
        sessionManager.authenticated(client::userCurrency)
    }

    suspend fun userProfileSnapshot(): UserProfile = withContext(Dispatchers.IO) {
        sessionManager.authenticatedCancellable(client::userProfileCancellable).also {
            check(it.isNew != null) { "Profile is missing is_new" }
        }
    }

    override suspend fun createStoreOrder(productId: String): StoreOrder = withContext(Dispatchers.IO) {
        require(productId.isNotBlank()) { "Product id is required" }
        sessionManager.authenticated { token -> client.createStoreOrder(token, productId) }
    }

    override suspend fun initializeStorePayment(orderId: String): PaymentInitialization = withContext(Dispatchers.IO) {
        require(orderId.isNotBlank()) { "Order id is required" }
        sessionManager.authenticated { token -> client.initializeStorePayment(token, orderId) }
    }

    override suspend fun storePaymentStatus(orderId: String): PaymentOrderStatus = withContext(Dispatchers.IO) {
        sessionManager.authenticated { token -> client.storePaymentStatus(token, orderId) }
    }

    override suspend fun reportStorePaymentEvent(
        orderId: String,
        eventType: String,
        channelCode: String,
        openMode: String,
        url: String,
        errorCode: String,
        errorMessage: String,
    ) = withContext(Dispatchers.IO) {
        sessionManager.authenticated { token ->
            client.reportStorePaymentEvent(
                token, orderId, eventType, channelCode, openMode, url, errorCode, errorMessage,
            )
        }
    }

    suspend fun generatedResources(page: Int = 1, pageSize: Int = 20): PagedResult<VisualResource> = withContext(Dispatchers.IO) {
        sessionManager.authenticated { token ->
            client.visualResources(
                token = token,
                page = page,
                pageSize = pageSize,
                resourceType = "generated",
            )
        }
    }

    suspend fun walletTransactionEvidence(pageSize: Int = 20, maxPages: Int = 10): WalletTransactionEvidence = withContext(Dispatchers.IO) {
        require(pageSize in 1..100 && maxPages in 1..100)
        val owner = sessionManager.session() ?: throw SignedOutException()
        suspend fun checkOwner() {
            val current = sessionManager.session()
            if (current?.userId != owner.userId || current.epoch != owner.epoch)
                throw CancellationException("Wallet owner changed")
        }
        yumo.achat.core.wallet.collectWalletTransactionEvidence(
            owner.userId, owner.epoch, pageSize, maxPages,
            checkOwner = { checkOwner() },
            loadPage = { page, size ->
                sessionManager.authenticatedCancellable { token ->
                    checkOwner()
                    client.walletTransactionPage(token, page, size)
                }
            },
        )
    }

    suspend fun walletTransactions(page: Int = 1, pageSize: Int = 5): List<WalletTransaction> = withContext(Dispatchers.IO) {
        sessionManager.authenticated { token ->
            client.walletTransactions(token = token, page = page, pageSize = pageSize)
        }
    }

    private fun android.content.ContentResolver.displayName(uri: Uri): String? =
        query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index)?.takeIf { it.isNotBlank() } else null
            } else {
                null
            }
        }

    private fun defaultFileName(contentType: String): String {
        val extension = when (contentType.lowercase()) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        return "source-image.$extension"
    }
}

private suspend inline fun <T> optionalBackendValue(crossinline load: suspend () -> T): T? = try {
    load()
} catch (error: CancellationException) {
    throw error
} catch (_: Throwable) {
    null
}
