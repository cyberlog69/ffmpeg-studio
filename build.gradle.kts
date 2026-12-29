buildscript {
    configurations.classpath {
        resolutionStrategy {
            // AGP 9.5.3 still pins these transitive build-tool libraries below
            // their patched releases. Force the current patched versions.
            force(
                "com.google.guava:guava:33.8.0-jre",
                "org.bouncycastle:bcprov-jdk18on:1.87",
                "org.bouncycastle:bcpkix-jdk18on:1.87",
                "org.bouncycastle:bcutil-jdk18on:1.87",
                "org.bitbucket.b_c:jose4j:0.9.7",
                "org.jdom:jdom2:2.0.6.1",
                "commons-io:commons-io:2.22.0",
                "org.apache.commons:commons-compress:1.28.0",
                "org.apache.httpcomponents:httpclient:4.5.14",
                "org.apache.commons:commons-lang3:3.18.0",
            )
        }
    }
}

// Tooling configurations such as androidLintTool resolve their own copy of
// the Android Gradle Plugin libraries. Force the same patched versions there.
allprojects {
    configurations.configureEach {
        resolutionStrategy {
            force(
                "com.google.guava:guava:33.8.0-jre",
                "org.bouncycastle:bcprov-jdk18on:1.87",
                "org.bouncycastle:bcpkix-jdk18on:1.87",
                "org.bouncycastle:bcutil-jdk18on:1.87",
                "org.bitbucket.b_c:jose4j:0.9.7",
                "org.jdom:jdom2:2.0.6.1",
                "commons-io:commons-io:2.22.0",
                "org.apache.commons:commons-compress:1.28.0",
                "org.apache.httpcomponents:httpclient:4.5.14",
                "org.apache.commons:commons-lang3:3.18.0",
            )
        }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
