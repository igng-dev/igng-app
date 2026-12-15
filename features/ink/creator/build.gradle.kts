plugins { alias(libs.plugins.igng.android.feature) }
android { namespace = "net.igng.ink.feature.creator" }
dependencies {
 implementation(project(":features:ink:model")); implementation(project(":features:ink:common")); implementation(project(":features:ink:data"))
 implementation(libs.kotlinx.serialization.json)
}
