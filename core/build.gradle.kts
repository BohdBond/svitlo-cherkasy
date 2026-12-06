plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    api("org.jsoup:jsoup:1.18.3")
    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

tasks.register<JavaExec>("liveCheck") {
    group = "verification"
    description = "Fetch real sources and print what is parsed for 4.1"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("ua.svitlo.core.LiveCheckKt")
}

tasks.register<JavaExec>("probe") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("ua.svitlo.core.ProbeKt")
}
