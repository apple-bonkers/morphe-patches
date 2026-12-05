extension {
    name = "extensions/extension.mpe"
}

android {
    namespace = "app.applepatches.extension"
}

dependencies {
    compileOnly(libs.androidx.recyclerview)
    implementation(libs.kuromoji.ipadic)
}
