plugins {
    id("buildsrc.convention.kotlin-jvm")
    alias(libs.plugins.shadow)
    alias(libs.plugins.kotlinPluginSerialization)
    alias(libs.plugins.kotlinPluginSpring)
    alias(libs.plugins.springDependencyManagement)
}
group = "net.spellshot"
version = "0.4.1"
dependencies {
    implementation("org.slf4j:slf4j-simple:2.0.9")
    implementation("org.springframework:spring-context")
    implementation("org.springframework:spring-core")
    implementation("org.springframework:spring-aop")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("com.google.guava:guava:33.4.0-jre")
    implementation("org.slf4j:slf4j-api:2.0.9")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    compileOnly(libs.hytaleServer)
    implementation(project(":core"))
    implementation("io.github.smiley4:schema-kenerator-core:2.3.0")
    implementation("it.unimi.dsi:fastutil:8.5.15")
    implementation("org.mongodb:bson:5.2.1")
}
/*
 * Fetches the Hytale server SOURCES jar into moshpit/build/server-sources/.
 *
 *   .\gradlew :moshpit:fetchServerSources
 *
 * Update 8 publishes a -sources artifact alongside the server jar for the first
 * time. It is not needed to build, which is why it is a separate configuration
 * rather than a dependency -- nothing here compiles against it.
 *
 * It is worth having. Working out an API from the binary means reading the
 * constant pool, and javap cannot help because the server targets class file
 * version 69 while the JDK on PATH for tooling is older. That is how the
 * HitSphere additions, the InputActionDefinition field names and the SpawnNPC
 * schema were each found -- and it is why the NPC spawn entry point behind
 * `/npc spawn` is still unresolved: its descriptor appears in the command's
 * constant pool but the method is not declared in any package searched.
 */
val serverSources: Configuration by configurations.creating {
    isTransitive = false
}

dependencies {
    serverSources("${libs.hytaleServer.get().module}:${libs.hytaleServer.get().versionConstraint}:sources")
}

tasks.register<Copy>("fetchServerSources") {
    group = "help"
    description = "Download the Hytale server sources jar for API reference"
    from(serverSources)
    into(layout.buildDirectory.dir("server-sources"))
    // No doLast reporting the output path. A closure like
    //   doLast { logger.lifecycle("...${layout.buildDirectory...}") }
    // captures the Project, which the configuration cache cannot serialize:
    // the copy succeeds and the BUILD still FAILS afterwards with
    // "cannot serialize object of type DefaultProject". Gradle already prints
    // the destination with --info, and the path is fixed anyway.
}

tasks.shadowJar {
    relocate("com.google.common", "net.spellshot.shaded.guava") {
        // Flogger is NOT ours to relocate. HytaleLogger.atWarning() and friends
        // return com.google.common.flogger.LoggingApi, a type that lives on the
        // SERVER's classpath. Relocating it rewrites the return type in our
        // bytecode only, so every such call compiles cleanly and then dies at
        // runtime with
        //   NoSuchMethodError: 'net.spellshot.shaded.guava.flogger.LoggingApi
        //    com.hypixel.hytale.logger.HytaleLogger.atWarning()'
        // Inside a damage event the engine catches that, logs "Exception while
        // ticking entity interactions! Removing!" and deletes the entity -- which
        // is why PVE aliens vanished the instant they landed a hit.
        //
        // We bundle no Flogger of our own, so there is nothing here to shade: the
        // only references are to the server's copy, and they must stay unshaded.
        exclude("com.google.common.flogger.**")
    }
    archiveFileName.set("moshpit-plugin.jar")
    // Bundle kotlin-stdlib, exclude kotlin-reflect. Both halves matter, and the
    // two runtimes pull in opposite directions:
    //
    //   Standalone (AMP): HytaleServer.jar contains no kotlin/ package at all,
    //     so without a bundled stdlib the plugin dies at boot with
    //     NoClassDefFoundError: kotlin/jvm/internal/Intrinsics.
    //
    //   Gradle dev-server: kotlin-stdlib IS on the app classpath. The plugin
    //     loader is parent-first, so stdlib resolves from 'app' while a bundled
    //     kotlin-reflect resolves from the plugin loader. Spring's Kotlin path
    //     then fails with
    //     ClassCastException: ClassReference cannot be cast to KClassImpl.
    //
    // Excluding reflect satisfies both: stdlib is present either way, and with
    // no reflect on the classpath Spring falls back to Java constructor
    // resolution. Our own code only touches KClass and KMutableProperty1, which
    // are stdlib interfaces -- nothing here needs the reflect implementation.
    dependencies {
        exclude(dependency("org.jetbrains.kotlin:kotlin-reflect"))
    }
    from(sourceSets.main.get().output)
    mergeServiceFiles()
}
tasks.build { dependsOn(tasks.shadowJar) }
