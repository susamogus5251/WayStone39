import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import java.security.MessageDigest
import java.util.Locale

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.waystone39.k7m2x9"
    minSdk = 24
    targetSdk = 36
    versionCode = 6
    versionName = "1.4.1"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  androidResources {
    localeFilters += listOf("it", "en")
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = true
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
  packaging {
    jniLibs {
      useLegacyPackaging = true
    }
    resources {
      excludes += listOf(
        "META-INF/LICENSE*",
        "META-INF/NOTICE*",
        "META-INF/AL2.0",
        "META-INF/LGPL2.1"
      )
    }
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.camera.camera2)
  implementation(libs.androidx.camera.core)
  implementation(libs.androidx.camera.lifecycle)
  implementation(libs.androidx.camera.mlkit.vision)
  implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  // Replaced ~18MB material-icons-extended library with lightweight bundled AppIcons vectors
  // implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // Unused: app uses direct screen state navigation + BackHandler
  // implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  // implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  // Unused: Gemini requests use user's own personal Google AI Studio key via OkHttp
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  implementation(libs.firebase.auth)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)
  implementation(libs.firebase.appcheck.recaptcha)
  implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // implementation(libs.logging.interceptor)
  implementation(libs.mlkit.barcode.scanning)
  implementation(libs.mlkit.text.recognition)
  // implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  implementation(libs.play.services.location)
  // implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}

abstract class PackageDownloadableApkTask : DefaultTask() {
  @get:Input abstract val verName: Property<String>
  @get:Input abstract val verCode: Property<Int>
  @get:InputFile abstract val sourceApk: RegularFileProperty
  @get:OutputDirectory abstract val releasesOutputDir: DirectoryProperty
  @get:OutputFile abstract val versionManifestFile: RegularFileProperty

  @TaskAction
  fun packageApk() {
    val apk = sourceApk.get().asFile
    require(apk.exists()) { "Built APK not found at ${apk.absolutePath}" }

    val releasesDir = releasesOutputDir.get().asFile.apply { mkdirs() }
    releasesDir.listFiles()
      ?.filter { it.extension.equals("apk", ignoreCase = true) }
      ?.forEach { it.delete() }
    val partsDir = File(releasesDir, "parts").apply { mkdirs() }
    partsDir.listFiles()?.forEach { it.delete() }

    val vName = verName.get()
    val vCode = verCode.get()
    val apkFileName = "WayStone39-v$vName.apk"
    val targetApk = File(releasesDir, apkFileName)
    apk.copyTo(targetApk, overwrite = true)

    val digest = MessageDigest.getInstance("SHA-256")
    val partRelPaths = mutableListOf<String>()
    val chunkSizeBytes = 14 * 1024 * 1024 // 14 MB (<20 MB base64 for GitHub REST/Web upload limits)
    val copyBuf = ByteArray(16 * 1024)
    targetApk.inputStream().use { input ->
      var partIndex = 1
      var currentPartOut: java.io.FileOutputStream? = null
      var currentPartWritten = 0
      try {
        while (true) {
          val read = input.read(copyBuf)
          if (read <= 0) break
          digest.update(copyBuf, 0, read)
          var offset = 0
          while (offset < read) {
            if (currentPartOut == null || currentPartWritten >= chunkSizeBytes) {
              currentPartOut?.close()
              val partName = "$apkFileName.p%02d".format(Locale.US, partIndex++)
              partRelPaths += "releases/parts/$partName"
              currentPartOut = File(partsDir, partName).outputStream()
              currentPartWritten = 0
            }
            val room = chunkSizeBytes - currentPartWritten
            val toWrite = minOf(room, read - offset)
            currentPartOut!!.write(copyBuf, offset, toWrite)
            currentPartWritten += toWrite
            offset += toWrite
          }
        }
      } finally {
        currentPartOut?.close()
      }
    }
    val sha256 = digest.digest().joinToString("") { b -> "%02x".format(b) }
    val sizeBytes = targetApk.length()
    val sizeMb = String.format(Locale.US, "%.2f", sizeBytes / (1024.0 * 1024.0))
    val partsJsonArray = partRelPaths.joinToString(",\n    ") { "\"$it\"" }

    val versionJson = """
      {
        "versionName": "$vName",
        "versionCode": $vCode,
        "tagName": "v$vName",
        "title": "WayStone39 v$vName",
        "notes": "Aggiornamento WayStone39 v$vName pronto per il download e installazione automatica.",
        "apkUrl": "releases/$apkFileName",
        "apkParts": [
          $partsJsonArray
        ],
        "releaseUrl": "https://github.com/susamogus5251/WayStone39/releases/latest",
        "apkSizeBytes": $sizeBytes,
        "apkSha256": "$sha256"
      }
    """.trimIndent() + "\n"
    versionManifestFile.get().asFile.writeText(versionJson)
    logger.lifecycle("Bundled downloadable APK: releases/$apkFileName ($sizeMb MB, ${partRelPaths.size} parts, sha256=$sha256)")
  }
}

val appVerName = android.defaultConfig.versionName ?: "1.0"
val appVerCode = android.defaultConfig.versionCode ?: 1

tasks.register<PackageDownloadableApkTask>("packageDownloadableApk") {
  group = "distribution"
  description = "Assembles and bundles a cleanly named downloadable APK and version.json manifest."
  dependsOn("assembleDebug")
  verName.set(appVerName)
  verCode.set(appVerCode)
  sourceApk.set(layout.buildDirectory.file("outputs/apk/debug/app-debug.apk"))
  releasesOutputDir.set(rootProject.layout.projectDirectory.dir("releases"))
  versionManifestFile.set(rootProject.layout.projectDirectory.file("version.json"))
}


