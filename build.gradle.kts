plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

subprojects {
    configurations.configureEach {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-jdk7")
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-jdk8")
        resolutionStrategy.eachDependency {
            when (requested.group) {
                "com.squareup.okio" -> useVersion("3.9.1")
                "androidx.exifinterface" -> useVersion("1.4.1")
                "androidx.lifecycle" -> useVersion("2.9.1")
                "androidx.activity" -> useVersion("1.10.1")
                "androidx.collection" -> useVersion("1.5.0")
                "androidx.savedstate" -> useVersion("1.3.0")
                "androidx.arch.core" -> useVersion("2.2.0")
                "androidx.tracing" -> useVersion("1.2.0")
                "androidx.fragment" -> if (requested.name == "fragment") useVersion("1.5.4")
                "androidx.core" -> if (requested.name == "core" || requested.name == "core-ktx") useVersion("1.16.0")
                "androidx.annotation" -> if (requested.name == "annotation" || requested.name == "annotation-jvm") {
                    useVersion("1.9.1")
                }
            }
        }
    }
}
