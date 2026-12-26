plugins {
    application
}

// 与根项目、core、api 共用 gradle.properties 里的版本号，产物为 ViaResourcePack-cli-<version>.jar。
version = providers.gradleProperty("version").get()

repositories {
    maven("https://maven.fabricmc.net/")
    maven("https://maven.aliyun.com/repository/public/")
}

dependencies {
    // CLI 只通过公开 API 驱动纯转换引擎，不直接接触 Fabric/Minecraft。
    implementation(project(":api"))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testRuntimeOnly(libs.slf4j.api)
    testRuntimeOnly(libs.junit.platform.launcher)
}

application {
    mainClass.set("top.syshub.viarp.cli.Main")
    applicationName = "viarp"
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    // 与 core、api 一致：CLI 保持 Java 8 字节码，可随旧 JRE 或纯 Java 工具链运行。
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
    archiveAppendix.set("cli")
    manifest {
        attributes["Main-Class"] = "top.syshub.viarp.cli.Main"
        attributes["Implementation-Version"] = project.version
    }
    // CLI 是独立可执行的工具：把 api 与 core 一并并入同一 JAR，`java -jar` 即可运行。
    // 纯 API 与核心仍可各自单独构建，不反向包含 CLI。
    dependsOn(configurations.runtimeClasspath)
    from({
        configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) }
    }) {
        exclude("META-INF/MANIFEST.MF")
    }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
