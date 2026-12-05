// Android audio shared by the phone app and the watch app: the shared microphone, the player for telerouter's
// voice, the app's own chimes (16 kHz mono PCM16) and the "Hey Jarvis" detector with its model (assets/wakeword).
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.revocx35.telerouter.audio"
    compileSdk = 37
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core"))
    implementation(project(":microwakeword"))
}
