plugins {
    java
    // Shadow 8.1.8 fails to relocate Java 17 record classes
    id("com.gradleup.shadow") version "9.0.0"
}

group = "com.fasterNL.colorblocks"

val configuredVersion = providers.gradleProperty("version")
    .getOrElse("0.1.0")
check(Regex("""\d+\.\d+\.\d+(?:-SNAPSHOT-\d+)?""").matches(configuredVersion)) {
    "Version must use MAJOR.MINOR.PATCH or MAJOR.MINOR.PATCH-SNAPSHOT-N"
}
version = configuredVersion

val paperApiVersion = providers.gradleProperty("paperApiVersion")
    .getOrElse("1.20.4-R0.1-SNAPSHOT")
val javaRelease = providers.gradleProperty("javaRelease")
    .map { it.toInt() }
    .getOrElse(17)
// The plugins folder of a test server, set in ~/.gradle/gradle.properties. Without it the jar is not installed
val serverPluginsPath = providers.gradleProperty("colorblocks.serverPluginsDir")
    .getOrElse("")
val autoDeploy = providers.gradleProperty("autoDeploy")
    .map { it.toBoolean() }
    .getOrElse(true)

repositories {
    mavenCentral()

    maven("https://repo.papermc.io/repository/maven-public/") {
        name = "papermc"
    }
    maven("https://jitpack.io") {
        content {
            includeGroup("com.github.fasterNL")
        }
    }
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:$paperApiVersion")
    // The classes come from the installed LogPhysics
    compileOnly("com.github.fasterNL:LogPhysics:v1.0.0")
    implementation("org.bstats:bstats-bukkit:3.1.0")
    testImplementation("io.papermc.paper:paper-api:$paperApiVersion")
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.2")
}

tasks {
    val pluginJar = shadowJar.flatMap { it.archiveFile }
    val deployToServer = register("deployToServer") {
        group = "deployment"
        description = "Replaces the installed ColorBlocks JAR on the local test server"

        // finalizedBy runs even after a failed jar build, and the server would get a broken archive
        onlyIf {
            autoDeploy
                    && serverPluginsPath.isNotEmpty()
                    && file(serverPluginsPath).isDirectory
                    && shadowJar.get().state.failure == null
        }
        doLast {
            val pluginsDirectory = file(serverPluginsPath).canonicalFile
            check(pluginsDirectory.name.equals("plugins", ignoreCase = true)) {
                "Refusing to deploy outside a directory named plugins: $pluginsDirectory"
            }

            val sourceJar = pluginJar.get().asFile.canonicalFile
            check(sourceJar.isFile) {
                "Built ColorBlocks JAR was not found: $sourceJar"
            }
            val targetJar = pluginsDirectory
                .resolve("ColorBlocks-${project.version}.jar")
                .canonicalFile
            check(targetJar.parentFile == pluginsDirectory) {
                "Resolved deployment target escaped the plugins directory"
            }

            val colorBlocksJar = Regex(
                """^ColorBlocks(?:-.+)?\.jar$""",
                RegexOption.IGNORE_CASE
            )
            pluginsDirectory.listFiles()
                ?.filter { it.isFile && colorBlocksJar.matches(it.name) }
                ?.filter { it.canonicalFile != targetJar }
                ?.forEach { oldJar ->
                    check(oldJar.delete()) {
                        "Could not remove old ColorBlocks JAR: $oldJar"
                    }
                }

            sourceJar.copyTo(targetJar, overwrite = true)
            logger.lifecycle("Deployed ColorBlocks ${project.version} to $targetJar")
        }
    }

    shadowJar {
        archiveClassifier.set("")
        relocate("org.bstats", "com.fasterNL.colorblocks.libs.bstats")
        // MIT requires its notice in every copy, the jar included
        from(files("LICENSE")) {
            into("META-INF")
        }
        finalizedBy(deployToServer)
    }

    build {
        dependsOn(shadowJar)
    }

    processResources {
        val pluginVersion = project.version
        inputs.property("version", pluginVersion)
        filteringCharset = "UTF-8"

        filesMatching("plugin.yml") {
            expand("version" to pluginVersion)
        }
    }

    withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.release.set(javaRelease)
    }

    test {
        useJUnitPlatform()
        testLogging {
            events("failed")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(javaRelease))
}
