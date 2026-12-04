plugins {
    alias(libs.plugins.igng.android.feature)
}

android {
    namespace = "net.igng.ink.feature.reader"
}

dependencies {
    implementation(project(":features:ink:model"))
    implementation(project(":features:ink:common"))
    implementation(project(":features:ink:data"))
    testImplementation(libs.junit)
}
