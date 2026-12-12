plugins {
    alias(libs.plugins.igng.android.feature)
}

android {
    namespace = "net.igng.bbs.feature.creator"
}

dependencies {
    implementation(project(":features:bbs:model"))
    implementation(project(":features:bbs:common"))
    implementation(project(":features:bbs:data"))
    implementation(project(":core:markdown"))
    implementation(libs.androidx.activity.compose)
    testImplementation(libs.junit)
}
