package yumo.achat.core.integration.thinkingdata

import android.content.Context
import cn.thinkingdata.analytics.TDAnalytics
import cn.thinkingdata.analytics.TDConfig
import cn.thinkingdata.thirdparty.TDThirdPartyShareType
import yumo.achat.core.analytics.AnalyticsSink
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONObject
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ThinkingDataAnalytics @Inject constructor(@ApplicationContext private val context: Context,
    private val config: ThinkingDataConfig, private val policy: yumo.achat.core.analytics.AnalyticsPolicy) : AnalyticsSink {
    override val platform = yumo.achat.core.analytics.AnalyticsPlatform.THINKING_DATA
    private val attributionDelivery = ThinkingDataAttributionDelivery(
        identify = ::identify,
        track = { event, time ->
            TDAnalytics.track(event.name, JSONObject(event.parameters), time, TimeZone.getDefault())
        },
    )
    override fun initialize() {
        val sdkConfig = TDConfig.getInstance(context, config.appId, config.serverUrl)
        if (config.debugMode) sdkConfig.setMode(TDConfig.ModeEnum.DEBUG)
        TDAnalytics.init(sdkConfig)
        TDAnalytics.enableAutoTrack(TDAnalytics.TDAutoTrackEventType.APP_START or TDAnalytics.TDAutoTrackEventType.APP_END
            or TDAnalytics.TDAutoTrackEventType.APP_INSTALL or TDAnalytics.TDAutoTrackEventType.APP_VIEW_SCREEN
            or TDAnalytics.TDAutoTrackEventType.APP_CLICK or TDAnalytics.TDAutoTrackEventType.APP_CRASH)
        TDAnalytics.trackFragmentAppViewScreen()
        shareIdentity()
    }
    override fun identify(userId: String?) {
        if (userId == null) TDAnalytics.logout() else TDAnalytics.login(userId)
        shareIdentity()
    }
    override fun event(name: String, parameters: Map<String, Any>) { TDAnalytics.track(yumo.achat.core.analytics.AnalyticsPlatform.THINKING_DATA.eventName(name), JSONObject(parameters)) }
    /** Called directly for every real AppsFlyer conversion callback after SDK initialization. */
    fun attributionResult(result: ThinkingDataAttributionResult, frozenUserId: String?, eventTime: Long) {
        runCatching {
            attributionDelivery.deliver(result, frozenUserId, eventTime)
        }
    }
    private fun shareIdentity() { if (policy.appsFlyer) TDAnalytics.enableThirdPartySharing(TDThirdPartyShareType.TD_APPS_FLYER) }
}
