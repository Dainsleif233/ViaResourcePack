plugins {
    `java-library`
}

// 与根项目、core 共用 gradle.properties 里的版本号，产物为 ViaResourcePack-api-<version>.jar。
version = providers.gradleProperty("version").get()

repositories {
    maven("https://maven.fabricmc.net/")
    maven("https://maven.aliyun.com/repository/public/")
}

dependencies {
    // 公开 API 只封装纯转换核心，不引入 Fabric/Minecraft 依赖。
    api(project(":core"))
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
    // 与 core 一致：API 必须保持 Java 8 字节码，供旧客户端和独立调用方使用。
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
    archiveAppendix.set("api")
    // API 是唯一对外分发的纯 Java 库产物：把 :core 的类与迁移资源一并打进来，
    // 调用方只需一个 jar，不再单独构建或分发 core jar。
    dependsOn(project(":core").tasks.named("classes"))
    from(project(":core").sourceSets.getByName("main").output)
    // ViaResourcePack.version() 从清单读取版本；与 gradle.properties 保持同源。
    manifest {
        attributes["Implementation-Version"] = project.version
    }
}
