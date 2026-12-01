import java.util.Properties

plugins {
    `java-library`
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// 只借用 SDK 的 android.jar 作为父类/参数类型；模块产物由 app 的 compileOnly 引用，不会进 APK。
val sdkDir =
    System.getenv("ANDROID_HOME")
        ?: System.getenv("ANDROID_SDK_ROOT")
        ?: run {
            val local = rootProject.file("local.properties")
            if (local.exists()) {
                val properties = Properties()
                local.inputStream().use { properties.load(it) }
                properties.getProperty("sdk.dir")
            } else {
                null
            }
        }
        ?: error("hidden-stubs 需要 ANDROID_HOME 或 local.properties 的 sdk.dir")

// 平台目录可能是 android-37 或 android-37.0，按前缀找实际存在的 android.jar。
val androidJar =
    file("$sdkDir/platforms")
        .listFiles()
        ?.asSequence()
        ?.filter { it.isDirectory }
        ?.sortedByDescending { it.name }
        ?.map { it.resolve("android.jar") }
        ?.firstOrNull { it.exists() }
        ?: error("找不到 platforms 下的 android.jar（$sdkDir/platforms）")

dependencies {
    compileOnly(files(androidJar))
}
