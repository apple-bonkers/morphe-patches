extension {
    name = "extensions/extension.mpe"
}

android {
    namespace = "app.applepatches.extension"
    buildFeatures { aidl = true }
}

dependencies {
    compileOnly(libs.androidx.recyclerview)
    implementation(libs.kuromoji.ipadic)
}
