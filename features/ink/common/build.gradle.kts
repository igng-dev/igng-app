plugins {
    alias(libs.plugins.igng.android.feature)
}

android {
    namespace = "net.igng.ink.common"
}

dependencies {
    api(project(":features:ink:model"))
    implementation(project(":features:ink:data"))
}
