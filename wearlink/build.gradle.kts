plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "cat.rumb.wearlink"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    implementation(project(":core"))
    implementation(libs.serialization.json)
    implementation(libs.work.runtime.ktx)
    implementation(libs.coroutines.play.services)
    api(libs.play.services.wearable)
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj)
}

tasks.withType<Test> { useJUnitPlatform() }
