plugins {
    alias(libs.plugins.igng.android.feature)
}

android {
    namespace = "net.igng.ink.feature.profile"
}

dependencies {
    implementation(project(":core:updater"))
    implementation(project(":features:ink:model"))
    implementation(project(":features:ink:common"))
    implementation(project(":features:ink:data"))
}
