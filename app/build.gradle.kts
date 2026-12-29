import java.time.Instant
import java.security.MessageDigest
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.Properties
import groovy.json.JsonSlurper

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.dagger.hilt.android")
    id("com.google.devtools.ksp")
    id("com.google.gms.google-services")
    id("com.google.firebase.crashlytics")
}

fun readProperties(path: String) = Properties().apply {
    rootProject.file(path).takeIf { it.isFile }?.inputStream()?.use(::load)
}

fun quoted(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val common = rootProject.extra["appConfig"] as Properties
val mode = common.getProperty("kit.prod.mode", "DEV_REUSE")
check(mode in setOf("DEV_REUSE", "FORMAL")) { "kit.prod.mode must be DEV_REUSE or FORMAL" }
val devProperties = readProperties("config/dev.properties")
val prodProperties = readProperties("config/prod.properties")
val proProperties = readProperties("config/pro.properties")
val proSigningProperties = readProperties("config/signing-pro-release.local.properties")
val proConfirmationProperties = readProperties("config/pro-confirmation.local.properties")
val signingProperties = readProperties("config/signing.local.properties")
val formalSigningProperties = readProperties("config/signing-release.local.properties")
val prodConfirmationProperties = readProperties("config/prod-confirmation.local.properties")

val flavorEndpoints = mapOf(
    "dev" to mapOf(
        "CORE_BASE_URL" to "https://test.appjoly.com/api/v1/",
        "PAYMENT_BASE_URL" to "https://test.appjoly.com/payment-api/v1/",
        "CORE_STREAM_URL" to "wss://test.appjoly.com",
        "CORE_CDN_URL" to "https://cdn.appjoly.com",
        "REGION_LOOKUP_URL" to "https://api.country.is/",
    ),
    "prod" to mapOf(
        "CORE_BASE_URL" to "https://release.zorv.date/api/v1/",
        "PAYMENT_BASE_URL" to "https://release.zorv.date/payment-api/v1/",
        "CORE_STREAM_URL" to "wss://release.zorv.date",
        "CORE_CDN_URL" to "https://cdn.zorv.date",
        "REGION_LOOKUP_URL" to "https://api.country.is/",
    ),
)

val flavorApplicationIds = mapOf(
    "dev" to devProperties.getProperty("applicationId", "yumo.achat.app"),
    "prod" to if (mode == "DEV_REUSE") {
        devProperties.getProperty("applicationId", "yumo.achat.app")
    } else {
        prodProperties.getProperty("applicationId")
            ?: error("config/prod.properties must define applicationId for FORMAL prod")
    },
)

val flavorConfigurations = listOf("dev", "prod", "pro", "proDev").associateWith { env ->
    Properties().apply {
        putAll(common)
        if (env == "pro") putAll(prodProperties)
        if (env == "proDev") putAll(devProperties)
        putAll(readProperties("config/$env.properties"))
        setProperty("applicationId", if (env in setOf("pro", "proDev")) getProperty("applicationId") else flavorApplicationIds.getValue(env))
        setProperty("build.string.ACHAT_CLIENT_VERSION", getProperty("app.version.name"))
        val endpointKey = when {
            env == "proDev" -> "dev"
            env == "pro" -> "prod"
            env == "prod" && mode == "DEV_REUSE" -> "dev"
            else -> env
        }
        flavorEndpoints.getValue(endpointKey).forEach { (key, value) ->
            setProperty("build.string.$key", value)
        }
    }
}

fun configurationFingerprint(config: Properties): String {
    val canonical = config.stringPropertyNames()
        .sorted()
        .joinToString(separator = "", postfix = "") { "$it=${config.getProperty(it)}\n" }
    return MessageDigest.getInstance("SHA-256")
        .digest(canonical.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}

// Keep source identity separate from the business/attribution version contract.
val sourceRevision = providers.exec { commandLine("git", "rev-parse", "HEAD") }.standardOutput.asText.get().trim()
val sourceDirty = providers.exec { commandLine("git", "status", "--porcelain", "--untracked-files=normal") }.standardOutput.asText.get().isNotBlank()
val buildTimestampUtc = providers.environmentVariable("BUILD_TIMESTAMP_UTC").orElse(Instant.now().toString()).get()

android {
    namespace = common.getProperty("app.namespace")
    compileSdk = common.getProperty("sdk.compile").toInt()

    defaultConfig {
        applicationId = "yumo.achat.app"
        minSdk = common.getProperty("sdk.min").toInt()
        targetSdk = common.getProperty("sdk.target").toInt()
        versionCode = common.getProperty("app.version.code").toInt()
        versionName = common.getProperty("app.version.name")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "SOURCE_REVISION", quoted(sourceRevision))
        buildConfigField("boolean", "SOURCE_DIRTY", sourceDirty.toString())
        buildConfigField("String", "BUILD_TIMESTAMP_UTC", quoted(buildTimestampUtc))
        resValue("string", "build_source_revision", sourceRevision)
        resValue("string", "build_source_dirty", sourceDirty.toString())
        resValue("string", "build_timestamp_utc", buildTimestampUtc)
        buildConfigField("String", "ACHAT_API_BASE_URL", "\"https://test.appjoly.com\"")
        buildConfigField("String", "ACHAT_WS_URL", "\"wss://test.appjoly.com/connection/websocket\"")
        buildConfigField("String", "ACHAT_CLIENT_VERSION", quoted(common.getProperty("app.version.name")))
    }

    signingConfigs {
        create("sharedDev") {
            storeFile = signingProperties.getProperty("storeFile")?.let { rootProject.file(it) }
            storePassword = signingProperties.getProperty("storePassword")
            keyAlias = signingProperties.getProperty("keyAlias")
            keyPassword = signingProperties.getProperty("keyPassword")
        }
        create("formal") {
            storeFile = formalSigningProperties.getProperty("storeFile")?.let { rootProject.file(it) }
            storePassword = formalSigningProperties.getProperty("storePassword")
            keyAlias = formalSigningProperties.getProperty("keyAlias")
            keyPassword = formalSigningProperties.getProperty("keyPassword")
        }
    }

    signingConfigs.create("formalPro") {
        storeFile = proSigningProperties.getProperty("storeFile")?.let { rootProject.file(it) }
        storePassword = proSigningProperties.getProperty("storePassword")
        keyAlias = proSigningProperties.getProperty("keyAlias")
        keyPassword = proSigningProperties.getProperty("keyPassword")
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("sharedDev")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    flavorDimensions += "environment"
    productFlavors {
        flavorConfigurations.forEach { (env, config) ->
            create(env) {
                dimension = "environment"
                applicationId = config.getProperty("applicationId")
                versionCode = config.getProperty("app.version.code").toInt()
                versionName = config.getProperty("app.version.name")
                signingConfig = signingConfigs.getByName(
                    when {
                        env == "pro" -> "formalPro"
                        env == "prod" && mode == "FORMAL" -> "formal"
                        else -> "sharedDev"
                    },
                )
                manifestPlaceholders["appLabel"] = config.getProperty("app.display.name", "Achat")
                manifestPlaceholders["attributionStorageName"] = config.getProperty("build.string.STORAGE_NAME")
                    .also { check(!it.isNullOrBlank()) { "STORAGE_NAME must not be blank" } }
                manifestPlaceholders["attributionEnvironment"] = env
                manifestPlaceholders["attributionStorageTimeout"] = config.getProperty("build.int.ATTRIBUTION_STORAGE_TIMEOUT_MS")
                manifestPlaceholders["firebaseAnalyticsEnabled"] = config.getProperty("build.boolean.ENABLE_FIREBASE_ANALYTICS", "false")
                manifestPlaceholders["firebaseCrashlyticsEnabled"] = config.getProperty("build.boolean.ENABLE_FIREBASE_CRASHLYTICS", "false")
                manifestPlaceholders["firebaseMessagingEnabled"] = config.getProperty("build.boolean.ENABLE_FIREBASE_MESSAGING", "false")
                val baseUrl = config.getProperty("build.string.CORE_BASE_URL").removeSuffix("/api/v1/")
                val wsUrl = config.getProperty("build.string.CORE_STREAM_URL") + "/connection/websocket"
                buildConfigField("String", "ACHAT_API_BASE_URL", quoted(baseUrl))
                buildConfigField("String", "ACHAT_WS_URL", quoted(wsUrl))
                buildConfigField("String", "PROD_CONFIG_STATUS", quoted(if (env == "pro") "FORMAL" else mode))
                val expectedKeys = (common.stringPropertyNames() + devProperties.stringPropertyNames() + config.stringPropertyNames())
                    .filter { it.startsWith("build.") }
                    .toSet()
                expectedKeys.forEach { key ->
                    val (_, type, field) = key.split('.', limit = 3)
                    val value = config.getProperty(key).orEmpty()
                    when (type) {
                        "string" -> buildConfigField("String", field, quoted(value))
                        "boolean" -> buildConfigField("boolean", field, value.toBooleanStrictOrNull()?.toString() ?: "false")
                        "int" -> buildConfigField("int", field, value.toIntOrNull()?.toString() ?: "0")
                    }
                }
                resValue("string", "kit_configuration_fingerprint", configurationFingerprint(config))
            }
        }
    }

    sourceSets.getByName("proDev").res.srcDir("src/pro/res")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
}

androidComponents {
    beforeVariants(selector().withFlavor("environment" to "proDev")) { variant ->
        if (variant.buildType != "debug") variant.enable = false
    }
}

dependencies {
    implementation("androidx.webkit:webkit:1.14.0")
    implementation(project(":core"))
    implementation(project(":integration:analytics-appsflyer"))
    implementation(libs.play.services.ads.identifier)
    implementation(project(":integration:analytics-thinkingdata"))
    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("com.android.billingclient:billing-ktx:9.1.0")
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(platform("com.google.firebase:firebase-bom:33.9.0"))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.messaging)

    val composeBom = platform("androidx.compose:compose-bom:2026.08.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material:material")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-database:1.11.1")
    implementation("androidx.media3:media3-datasource:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}

tasks.register("testDevReleaseUnitTest") {
    dependsOn("testDevDebugUnitTest")
}

fun requireSigning(properties: Properties, label: String) {
    listOf("storeFile", "storePassword", "keyAlias", "keyPassword").forEach { key ->
        check(!properties.getProperty(key).isNullOrBlank()) {
            "$label signing config is missing $key"
        }
    }
    check(rootProject.file(properties.getProperty("storeFile")).isFile) {
        "$label signing store file does not exist"
    }
}

fun signingCertificate(properties: Properties, label: String): X509Certificate {
    requireSigning(properties, label)
    val keyStoreFile = rootProject.file(properties.getProperty("storeFile"))
    val keyStore = KeyStore.getInstance(keyStoreFile, properties.getProperty("storePassword").toCharArray())
    val alias = properties.getProperty("keyAlias")
    val key = keyStore.getKey(alias, properties.getProperty("keyPassword").toCharArray())
    check(key is PrivateKey) { "$label signing alias does not contain a private key" }
    val certificate = keyStore.getCertificate(alias)
    check(certificate is X509Certificate) { "$label signing certificate must be X.509" }
    certificate.checkValidity()
    return certificate
}

tasks.register("verifyFormalRelease") {
    notCompatibleWithConfigurationCache("Reads local formal signing and confirmation files during execution.")
    doLast {
        check(mode == "FORMAL") { "DEV_REUSE临时状态禁止正式发布" }
        check(prodConfirmationProperties.getProperty("confirmed") == "true") {
            "请填写正式配置确认清单：config/prod-confirmation.local.properties"
        }
        check(flavorApplicationIds.getValue("prod") == "com.zorv.app") {
            "必须确认正式包名 com.zorv.app"
        }
        val formalCertificate = signingCertificate(formalSigningProperties, "formal release")
        val formalStoreFile = rootProject.file(formalSigningProperties.getProperty("storeFile"))
        check(formalStoreFile.canonicalFile != rootProject.file("config/shared-dev.jks").canonicalFile) {
            "正式签名文件不能使用sharedDev基线文件"
        }
        signingProperties.getProperty("storeFile")
            ?.takeIf(String::isNotBlank)
            ?.let(rootProject::file)
            ?.let { sharedDevStoreFile ->
                check(formalStoreFile.canonicalFile != sharedDevStoreFile.canonicalFile) {
                    "正式签名文件不能与sharedDev共用"
                }
        }
        val devCertificate = rootProject.file("config/dev-certificate.der")
        check(devCertificate.isFile) { "缺少sharedDev证书指纹文件" }
        check(!devCertificate.readBytes().contentEquals(formalCertificate.encoded)) {
            "正式签名不能使用sharedDev证书"
        }
    }
}

tasks.configureEach {
    if (mode == "FORMAL" && name in setOf(
            "assembleProdRelease",
            "bundleProdRelease",
            "packageProdRelease",
            "packageProdReleaseBundle",
            "signProdReleaseBundle",
        )
    ) {
        dependsOn("verifyProdReleaseRuntimeConfig", "verifyFormalRelease", "verifyCoreFullChainEvidence")
    }
}

tasks.register("verifyCoreFullChainEvidence") {
    notCompatibleWithConfigurationCache("Reads local platform-evidence.json during execution.")
    doLast {
        val evidence = rootProject.file(".core-scaffold/platform-evidence.json")
        check(evidence.isFile) {
            "缺少真实平台验收证据：.core-scaffold/platform-evidence.json"
        }
        @Suppress("UNCHECKED_CAST")
        val value = JsonSlurper().parse(evidence) as Map<String, Any?>
        check(value["package_name"] == "com.zorv.app") { "真实平台验收证据包名不匹配" }
        check(value["backend_environment"] == "release") { "真实平台验收证据后端环境不匹配" }
        check((value["distribution"] as? String).orEmpty().isNotBlank()) { "真实平台验收证据缺少distribution" }
        check((value["device"] as? String).orEmpty().isNotBlank()) { "真实平台验收证据缺少device" }
        check((value["tester_account"] as? String).orEmpty().isNotBlank()) { "真实平台验收证据缺少tester_account" }
        check((value["play_product_ids"] as? List<*>)?.isNotEmpty() == true) { "真实平台验收证据缺少play_product_ids" }
        check((value["verified_order_ids"] as? List<*>)?.isNotEmpty() == true) { "真实平台验收证据缺少verified_order_ids" }
        check((value["verified_generation_task_ids"] as? List<*>)?.isNotEmpty() == true) { "真实平台验收证据缺少verified_generation_task_ids" }
        check((value["wallet_transaction_ids"] as? List<*>)?.isNotEmpty() == true) { "真实平台验收证据缺少wallet_transaction_ids" }
        listOf(
            "device_platform_verified",
            "play_billing_verified",
            "payment_fulfillment_verified",
            "generation_verified",
            "backend_api_smoke_verified",
            "wallet_reconciliation_verified",
            "attribution_verified",
            "analytics_console_verified",
        ).forEach { key ->
            check(value[key] == true) {
                "真实平台验收证据缺少或未通过：$key"
            }
        }
    }
}

tasks.register("verifyProdReleaseRuntimeConfig") {
    dependsOn("generateProdReleaseBuildConfig")
    val buildConfig = layout.buildDirectory.file(
        "generated/source/buildConfig/prod/release/yumo/achat/app/BuildConfig.java",
    )
    inputs.file(buildConfig)
    doLast {
        val text = buildConfig.get().asFile.readText()
        val expected = mapOf(
            "APPLICATION_ID" to "com.zorv.app",
            "ACHAT_CLIENT_VERSION" to flavorConfigurations.getValue("prod").getProperty("app.version.name"),
            "VERSION_NAME" to flavorConfigurations.getValue("prod").getProperty("app.version.name"),
            "ACHAT_API_BASE_URL" to "https://release.zorv.date",
            "ACHAT_WS_URL" to "wss://release.zorv.date/connection/websocket",
            "CORE_BASE_URL" to "https://release.zorv.date/api/v1/",
            "CORE_STREAM_URL" to "wss://release.zorv.date",
            "PAYMENT_BASE_URL" to "https://release.zorv.date/payment-api/v1/",
            "CORE_CDN_URL" to "https://cdn.zorv.date",
            "PAYMENT_FLOW" to "SERVICE",
        )
        expected.forEach { (field, value) ->
            check("""$field = "$value""" in text) {
                "prodRelease BuildConfig $field must be $value"
            }
        }
        mapOf(
            "ENABLE_SECURE_WINDOW" to true,
            "ENABLE_REGION_RESTRICTION" to true,
        ).forEach { (field, value) ->
            check("""$field = $value""" in text) {
                "prodRelease BuildConfig $field must be $value"
            }
        }
        val requiredBlockedRegionCodes = setOf("CN", "TW", "HK", "MO")
        val generatedBlockedRegionCodes = Regex("""BLOCKED_REGION_CODES = \"([^\"]*)\"""")
            .find(text)
            ?.groupValues
            ?.get(1)
            ?.split(',')
            ?.map(String::trim)
            ?.filter(String::isNotBlank)
            ?.map(String::uppercase)
            ?.toSet()
            ?: emptySet()
        check(generatedBlockedRegionCodes == requiredBlockedRegionCodes) {
            "prodRelease blocked regions must be exactly $requiredBlockedRegionCodes"
        }
        val requiredProdThinkingDataAppId = "T4s7v9z0p2k6d5r8m1g3hqxcn4bwyj"
        check("""TD_APP_ID = "$requiredProdThinkingDataAppId""" in text) {
            "prodRelease ThinkingData app ID must match the confirmed formal project"
        }
        val requiredProdContactEmail = "info@frostandbites.site"
        check("""CONTACT_EMAIL = "$requiredProdContactEmail""" in text) {
            "prodRelease contact email must match the confirmed formal identity"
        }
        val requiredProdPrivacyPolicyUrl = "https://sites.google.com/view/zorvprivacy/home"
        check("""PRIVACY_POLICY_URL = "$requiredProdPrivacyPolicyUrl""" in text) {
            "prodRelease privacy policy URL must match the confirmed Zorv page"
        }
        val requiredProdTermsOfServiceUrl = "https://sites.google.com/view/zorvterms/home"
        check("""TERMS_OF_SERVICE_URL = "$requiredProdTermsOfServiceUrl""" in text) {
            "prodRelease terms of service URL must match the confirmed Zorv page"
        }
        listOf(
            "ENABLE_FIREBASE_ANALYTICS",
            "ENABLE_FIREBASE_CRASHLYTICS",
            "ENABLE_FIREBASE_MESSAGING",
        ).forEach { field ->
            check("""$field = false""" in text) {
                "prodRelease BuildConfig $field must stay false until the Firebase SDK/sink is wired"
            }
        }
    }
}


// Each Pro variant needs its own genuine Firebase registration before enabling Firebase.
listOf("pro", "proDev").forEach { flavor ->
    val config = flavorConfigurations.getValue(flavor)
    val taskFlavor = flavor.replaceFirstChar { it.uppercase() }
    if (!file("src/$flavor/google-services.json").isFile) {
        listOf("ENABLE_FIREBASE_ANALYTICS", "ENABLE_FIREBASE_CRASHLYTICS", "ENABLE_FIREBASE_MESSAGING").forEach { flag ->
            check(config.getProperty("build.boolean.$flag") == "false") {
                "$flavor requires a genuine google-services.json before enabling $flag"
            }
        }
        tasks.matching { it.name in setOf("process${taskFlavor}DebugGoogleServices", "process${taskFlavor}ReleaseGoogleServices") }
            .configureEach { enabled = false }
    }
    if (config.getProperty("build.boolean.ENABLE_FIREBASE_CRASHLYTICS") != "true") {
        tasks.matching { it.name in setOf("uploadCrashlyticsMappingFile${taskFlavor}Debug", "uploadCrashlyticsMappingFile${taskFlavor}Release") }
            .configureEach { enabled = false }
    }
}

tasks.register("verifyProReleaseSigning") {
    notCompatibleWithConfigurationCache("Reads only Pro release signing and the public development certificate.")
    doLast {
        val certificate = signingCertificate(proSigningProperties, "Pro release")
        val store = rootProject.file(proSigningProperties.getProperty("storeFile")).canonicalFile
        check(store != rootProject.file("config/shared-dev.jks").canonicalFile) { "Pro release cannot use sharedDev signing" }
        signingProperties.getProperty("storeFile")?.takeIf(String::isNotBlank)?.let {
            check(store != rootProject.file(it).canonicalFile) { "Pro release cannot use sharedDev signing" }
        }
        val devCertificate = rootProject.file("config/dev-certificate.der")
        check(devCertificate.isFile) { "Missing sharedDev certificate fingerprint" }
        check(!devCertificate.readBytes().contentEquals(certificate.encoded)) { "Pro release cannot use sharedDev certificate" }
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
            .joinToString(":") { "%02X".format(it) }
        println("Pro release signing verified: ${proSigningProperties.getProperty("keyAlias")}")
        println("SHA-256: $fingerprint")
        println("Valid until: ${certificate.notAfter.toInstant()}")
    }
}

tasks.register("verifyProFormalRelease") {
    dependsOn("verifyProReleaseSigning")
    notCompatibleWithConfigurationCache("Reads Pro signing and release confirmation files.")
    doLast {
        val config = flavorConfigurations.getValue("pro")
        check(config.getProperty("applicationId") == "com.zorv.pro") { "Pro package must be com.zorv.pro" }
        check(proConfirmationProperties.getProperty("confirmed") == "true" &&
            proConfirmationProperties.getProperty("applicationId") == "com.zorv.pro") {
            "Confirm Pro release independently in config/pro-confirmation.local.properties"
        }
    }
}

tasks.register("verifyProReleaseRuntimeConfig") {
    dependsOn("generateProReleaseBuildConfig")
    val buildConfig = layout.buildDirectory.file("generated/source/buildConfig/pro/release/yumo/achat/app/BuildConfig.java")
    inputs.file(buildConfig)
    doLast {
        val text = buildConfig.get().asFile.readText()
        val config = flavorConfigurations.getValue("pro")
        val expected = mapOf(
            "APPLICATION_ID" to "com.zorv.pro",
            "VERSION_NAME" to config.getProperty("app.version.name"),
            "ACHAT_CLIENT_VERSION" to config.getProperty("app.version.name"),
            "TD_APP_ID" to proProperties.getProperty("build.string.TD_APP_ID"),
            "APPSFLYER_DEV_KEY" to proProperties.getProperty("build.string.APPSFLYER_DEV_KEY"),
            "ACHAT_API_BASE_URL" to "https://release.zorv.date",
            "ACHAT_WS_URL" to "wss://release.zorv.date/connection/websocket",
            "PAYMENT_FLOW" to "SERVICE",
        ) + flavorEndpoints.getValue("prod")
        expected.forEach { (field, value) ->
            check("$field = ${quoted(value)}" in text) { "Pro release runtime mismatch: $field" }
        }
        check("VERSION_CODE = ${config.getProperty("app.version.code")};" in text) { "Pro release version code mismatch" }
        listOf("ENABLE_SECURE_WINDOW", "ENABLE_REGION_RESTRICTION").forEach { field ->
            check("$field = true" in text) { "Pro release must enable $field" }
        }
        check(config.getProperty("build.string.BLOCKED_REGION_CODES").split(',').toSet() == setOf("CN", "TW", "HK", "MO")) {
            "Pro release blocked region configuration mismatch"
        }
    }
}

tasks.configureEach {
    if (name in setOf("assembleProRelease", "bundleProRelease", "packageProRelease", "packageProReleaseBundle", "signProReleaseBundle")) {
        dependsOn("verifyProReleaseSigning", "verifyProReleaseRuntimeConfig")
    }
}

tasks.register("verifyProFullChainEvidence") {
    notCompatibleWithConfigurationCache("Reads local platform-evidence.json during execution.")
    doLast {
        val evidence = rootProject.file(".core-scaffold/pro-platform-evidence.local.json")
        check(evidence.isFile) {
            "缺少真实平台验收证据：.core-scaffold/pro-platform-evidence.local.json"
        }
        @Suppress("UNCHECKED_CAST")
        val value = JsonSlurper().parse(evidence) as Map<String, Any?>
        check(value["package_name"] == "com.zorv.pro") { "真实平台验收证据包名不匹配" }
        check(value["backend_environment"] == "release") { "真实平台验收证据后端环境不匹配" }
        check((value["distribution"] as? String).orEmpty().isNotBlank()) { "真实平台验收证据缺少distribution" }
        check((value["device"] as? String).orEmpty().isNotBlank()) { "真实平台验收证据缺少device" }
        check((value["tester_account"] as? String).orEmpty().isNotBlank()) { "真实平台验收证据缺少tester_account" }
        check((value["play_product_ids"] as? List<*>)?.isNotEmpty() == true) { "真实平台验收证据缺少play_product_ids" }
        check((value["verified_order_ids"] as? List<*>)?.isNotEmpty() == true) { "真实平台验收证据缺少verified_order_ids" }
        check((value["verified_generation_task_ids"] as? List<*>)?.isNotEmpty() == true) { "真实平台验收证据缺少verified_generation_task_ids" }
        check((value["wallet_transaction_ids"] as? List<*>)?.isNotEmpty() == true) { "真实平台验收证据缺少wallet_transaction_ids" }
        listOf(
            "device_platform_verified",
            "play_billing_verified",
            "payment_fulfillment_verified",
            "generation_verified",
            "backend_api_smoke_verified",
            "wallet_reconciliation_verified",
            "attribution_verified",
            "analytics_console_verified",
        ).forEach { key ->
            check(value[key] == true) {
                "真实平台验收证据缺少或未通过：$key"
            }
        }
    }
}

// Build a signed package first; confirm publication readiness after real platform acceptance.
tasks.register("verifyProPublicationReadiness") {
    group = "verification"
    description = "Checks Pro signing, runtime configuration, release confirmation and real platform evidence before publication."
    dependsOn("verifyProFormalRelease", "verifyProReleaseRuntimeConfig", "verifyProFullChainEvidence")
}
