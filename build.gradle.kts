import org.gradle.internal.os.OperatingSystem

plugins {
    alias(libs.plugins.kotlin)
    alias(libs.plugins.dokka)
    alias(libs.plugins.kotlinx.serialization)

    `maven-publish`
    signing
}

val nightlyCommitHash = System.getenv("NIGHTLY_COMMIT")
val preRelease = System.getenv("CI_PRERELEASE")
val msys64Dir = providers.gradleProperty("msys64Dir").orElse("C:/msys64")

group = "ru.oblamovvv"

version = "0.1.0${if (preRelease != null) "-${preRelease}" else ""}${if (nightlyCommitHash != null) "+${nightlyCommitHash}" else ""}"

repositories {
    mavenCentral()
}

dependencies {
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.bundles.dbus)
}

java {
    withSourcesJar()
}

val dokkaJavadocJar = tasks.register<Jar>("dokkaJavadocJar") {
    dependsOn(tasks.dokkaJavadoc)
    from(tasks.dokkaJavadoc.flatMap { it.outputDirectory })
    archiveClassifier.set("javadoc")
}

tasks.register("getVersion") {
    doLast {
        println(version)
    }
}

val configureWindowsNative = tasks.register<Exec>("configureWindowsNative") {
    group = "build"
    description = "Configures the Windows native library with MSYS2 MinGW."
    onlyIf { OperatingSystem.current().isWindows }

    val msys = msys64Dir.get()
    environment("PATH", "$msys/mingw64/bin;${System.getenv("PATH")}")
    commandLine(
        "$msys/mingw64/bin/cmake.exe",
        "-S",
        ".",
        "-B",
        "build/native-mingw",
        "-G",
        "Ninja",
        "-DCMAKE_C_COMPILER=$msys/mingw64/bin/gcc.exe",
        "-DCMAKE_CXX_COMPILER=$msys/mingw64/bin/g++.exe",
    )
}

val buildWindowsNative = tasks.register<Exec>("buildWindowsNative") {
    group = "build"
    description = "Builds the Windows native library with MSYS2 MinGW."
    dependsOn(configureWindowsNative)
    onlyIf { OperatingSystem.current().isWindows }

    val msys = msys64Dir.get()
    environment("PATH", "$msys/mingw64/bin;${System.getenv("PATH")}")
    commandLine("$msys/mingw64/bin/cmake.exe", "--build", "build/native-mingw", "--config", "Release")
}

val copyWindowsNative = tasks.register<Copy>("copyWindowsNative") {
    group = "build"
    description = "Copies the Windows native DLL into jar resources."
    dependsOn(buildWindowsNative)
    onlyIf { OperatingSystem.current().isWindows }

    from(layout.buildDirectory.file("native-mingw/MediaPlayerInfo.dll"))
    into(layout.buildDirectory.dir("generated/resources/mediaplayerinfo/natives/win"))
}

tasks.processResources {
    if (OperatingSystem.current().isWindows) {
        dependsOn(copyWindowsNative)
        from(layout.buildDirectory.dir("generated/resources"))
    }
}

tasks.register<JavaExec>("nativeSmokeTest") {
    group = "verification"
    description = "Runs a Windows native media-session smoke test against a local MediaPlayerInfo.dll."

    dependsOn(buildWindowsNative, tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("NativeSmokeTestKt")

    val defaultDll = layout.buildDirectory.file("native-mingw/MediaPlayerInfo.dll")
    val nativeDll = providers.gradleProperty("nativeDll").orElse(defaultDll.map { it.asFile.absolutePath })
    doFirst {
        systemProperty("mediaplayerinfo.native.path", nativeDll.get())
    }
}

tasks.register<JavaExec>("jarSmokeTest") {
    group = "verification"
    description = "Runs the smoke test against the built jar and its bundled native DLL."

    dependsOn(tasks.jar, tasks.testClasses)
    classpath = sourceSets["test"].output + files(tasks.jar.flatMap { it.archiveFile }) + configurations.testRuntimeClasspath.get()
    mainClass.set("NativeSmokeTestKt")
}

tasks.register<JavaExec>("javaJarSmokeTest") {
    group = "verification"
    description = "Runs a Java smoke test against the built jar and its bundled native DLL."

    dependsOn(tasks.jar, tasks.testClasses)
    classpath = sourceSets["test"].output + files(tasks.jar.flatMap { it.archiveFile }) + configurations.testRuntimeClasspath.get()
    mainClass.set("JavaJarSmokeTest")
}

kotlin {
    jvmToolchain(17)
}

signing {
    useGpgCmd()
}

publishing {
    repositories {
        maven {
            name = "OSSRH"
            url = uri("https://s01.oss.sonatype.org/service/local/staging/deploy/maven2/")
            credentials {
                username = System.getenv("MAVEN_USERNAME")
                password = System.getenv("MAVEN_PASSWORD")
            }
        }
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/Redstonecrafter0/MediaPlayerInfo")
            credentials {
                username = System.getenv("GITHUB_ACTOR")
                password = System.getenv("GITHUB_TOKEN")
            }
        }
        maven {
            name = "local"
            url = uri(layout.buildDirectory.dir("repos/local"))
        }
    }

    publications {
        publications.create<MavenPublication>("mavenJava") {
            from(components["java"])
            artifact(dokkaJavadocJar)
            artifactId = "media-player-info"
            pom {
                name.set(rootProject.name)
                description.set("A Kotlin library for getting platform based media info")
                url.set("https://github.com/Redstonecrafter0/MediaPlayerInfo")
                licenses {
                    license {
                        name.set("GNU Affero General Public License version 3.0")
                        url.set("http://www.gnu.org/licenses/agpl-3.0.html")
                    }
                }
                developers {
                    developer {
                        name.set("Redstonecrafter0")
                        email.set("54239558+Redstonecrafter0@users.noreply.github.com")
                        organization.set("Redstonecrafter0")
                        organizationUrl.set("https://redstones.dev")
                    }
                }
                scm {
                    connection.set("scm:git:https://github.com/Redstonecrafter0/MediaPlayerInfo")
                    developerConnection.set("scm:git:https://github.com/Redstonecrafter0/MediaPlayerInfo")
                    url.set("https://github.com/Redstonecrafter0/MediaPlayerInfo")
                }
            }
            the<SigningExtension>().sign(this)
        }
    }
}
