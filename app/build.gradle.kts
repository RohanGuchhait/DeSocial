import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        file.inputStream().use { load(it) }
    }
}

val demoAdmobAppId = "ca-app-pub-3940256099942544~3347511713"
val demoRewardedAdUnitId = "ca-app-pub-3940256099942544/5224354917"

val releaseAdmobAppId = localProps.getProperty("admob.appId")?.trim()
    .takeUnless { it.isNullOrEmpty() } ?: demoAdmobAppId
val releaseRewardedAdUnitId = localProps.getProperty("admob.rewardedAdUnitId")?.trim()
    .takeUnless { it.isNullOrEmpty() } ?: demoRewardedAdUnitId

android {
    namespace = "com.opensource.desocial"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.opensource.desocial"
        minSdk = 24
        targetSdk = 37
        versionCode = 10
        versionName = "1.0.9"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        manifestPlaceholders["admobAppId"] = demoAdmobAppId
        buildConfigField("String", "REWARDED_AD_UNIT_ID", "\"$demoRewardedAdUnitId\"")
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
            manifestPlaceholders["admobAppId"] = releaseAdmobAppId
            buildConfigField("String", "REWARDED_AD_UNIT_ID", "\"$releaseRewardedAdUnitId\"")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.play.services.ads)
    implementation(libs.play.billing)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}