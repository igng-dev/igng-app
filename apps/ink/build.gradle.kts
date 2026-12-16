plugins {
    alias(libs.plugins.igng.android.application)
    alias(libs.plugins.igng.android.compose)
}

val apiBaseUrl = providers.gradleProperty("IGNG_API_BASE_URL").orElse("https://www.igng.net").get()
val inkBaseUrl = providers.gradleProperty("IGNG_INK_BASE_URL").orElse("https://ink.igngbbs.net").get()
val bbsDashBaseUrl = providers.gradleProperty("IGNG_BBS_DASH_BASE_URL").orElse("https://dash.igngbbs.net").get()
val ssoBaseUrl = providers.gradleProperty("IGNG_SSO_BASE_URL").orElse("https://sso.igng.net").get()

android {
    namespace = "net.igng.ink"

    defaultConfig {
        applicationId = "net.igng.ink"

        buildConfigField("String", "IGNG_API_BASE_URL", "\"$apiBaseUrl\"")
        buildConfigField("String", "IGNG_INK_BASE_URL", "\"$inkBaseUrl\"")
        buildConfigField("String", "IGNG_BBS_DASH_BASE_URL", "\"$bbsDashBaseUrl\"")
        buildConfigField("String", "IGNG_SSO_BASE_URL", "\"$ssoBaseUrl\"")
    }
}

configureIgngReleaseSigning(android, appPrefix = "INK", enableMinify = true)

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:network"))
    implementation(project(":core:auth"))
    implementation(project(":core:data"))
    implementation(project(":core:markdown"))
    implementation(project(":core:updater"))
    implementation(project(":features:ink:model"))
    implementation(project(":features:ink:common"))
    implementation(project(":features:ink:data"))
    implementation(project(":features:ink:shelf"))
    implementation(project(":features:ink:explore"))
    implementation(project(":features:ink:work"))
    implementation(project(":features:ink:reader"))
    implementation(project(":features:ink:profile"))
    implementation(project(":features:ink:creator"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
}
