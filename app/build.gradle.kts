plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.google.ksp)
  alias(libs.plugins.detekt)
}

// Run @LargeTest instrumented tests (e.g. PIN flows with full-strength PBKDF2) by default so
// security coverage is never silently skipped on clean trees or CI.
// Opt out locally with -PrunLargeTests=false (ignored when an explicit test class is targeted
// via -Pandroid.testInstrumentationRunnerArguments.class so targeted @LargeTest runs aren't filtered out).
val optOutLargeTests =
  providers.gradleProperty("runLargeTests").orNull.equals("false", ignoreCase = true)
val hasExplicitTestClass =
  !providers.gradleProperty("android.testInstrumentationRunnerArguments.class").orNull.isNullOrBlank()
val skipLargeTests = optOutLargeTests && !hasExplicitTestClass

android {
  namespace = "io.github.haukist.moodyou"
  compileSdk = 37

  defaultConfig {
    applicationId = "io.github.haukist.moodyou"
    minSdk = 29
    targetSdk = 36
    versionCode = 3
    versionName = "0.3.0"
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    if (skipLargeTests) {
      testInstrumentationRunnerArguments["notAnnotation"] = "androidx.test.filters.LargeTest"
    }
  }

  buildTypes {
    debug {
      applicationIdSuffix = ".debug"
      versionNameSuffix = "-debug"
    }
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    compose = true
    aidl = false
    // VERSION_NAME is shown in settings and recorded in backups.
    buildConfig = true
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }

  sourceSets {
    getByName("androidTest").assets.directories.add("$projectDir/schemas")
  }
}

kotlin {
  jvmToolchain(17)
}

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

detekt {
  buildUponDefaultConfig.set(true)
  parallel.set(true)
  config.setFrom(rootProject.file("config/detekt/detekt.yml"))
  baseline.set(file("detekt-baseline.xml"))
  basePath.set(rootProject.projectDir)
}

class RoomSchemaDirArg(
  @get:org.gradle.api.tasks.InputDirectory
  @get:org.gradle.api.tasks.PathSensitive(org.gradle.api.tasks.PathSensitivity.RELATIVE)
  val schemaDir: File,
) : org.gradle.process.CommandLineArgumentProvider {
  override fun asArguments(): Iterable<String> =
    listOf("-Droom.schemaDir=${schemaDir.absolutePath}")
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
  jvmArgumentProviders.add(
    RoomSchemaDirArg(file("schemas/io.github.haukist.moodyou.data.local.MoodYouDatabase")),
  )
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.fragment.ktx)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose + M3 Expressive
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.graphics.shapes)

  // Persistence, Serialization & Biometrics
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.room.ktx)
  ksp(libs.androidx.room.compiler)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.androidx.biometric)
  implementation(libs.androidx.documentfile)
  implementation(libs.androidx.exifinterface)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.androidx.glance.appwidget)
  implementation(libs.androidx.glance.material3)

  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  detektPlugins(libs.compose.rules.detekt)

  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.room.testing)
  androidTestImplementation(libs.androidx.work.testing)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)

  // Instrumented test runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)
}
