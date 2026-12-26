plugins {
    java
}

// 与根项目共用 gradle.properties 里的版本号，产物为 ViaResourcePack-core-<version>.jar。
version = providers.gradleProperty("version").get()

repositories {
    maven("https://maven.fabricmc.net/")
    maven("https://maven.aliyun.com/repository/public/")
}

dependencies {
    // 纯转换核心只依赖 JDK；测试才需要 JUnit / AssertJ / SLF4J。
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testRuntimeOnly(libs.slf4j.api)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    // 与适配器/JAR 交付物一致：core 必须保持 Java 8 字节码。
    // 用 -source/-target 而不是 --release，理由见 docs/DESIGN.md §5。
    options.compilerArgs.addAll(listOf("-source", "8", "-target", "8", "-nowarn"))
    options.isFork = true
    sourceCompatibility = "8"
    targetCompatibility = "8"
}

// 测试只在开发机上跑，不受 Java 8 约束。
tasks.compileTestJava {
    options.compilerArgs.clear()
    options.compilerArgs.add("-nowarn")
    sourceCompatibility = "17"
    targetCompatibility = "17"
}

tasks.jar {
    archiveBaseName.set("ViaResourcePack")
    archiveAppendix.set("core")
}
