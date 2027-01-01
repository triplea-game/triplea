import com.install4j.gradle.Install4jTask
import de.undercouch.gradle.tasks.download.Download
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

plugins {
    id("triplea-java-library")
    id("application")
    alias(libs.plugins.shadow)
    alias(libs.plugins.install4j)
    alias(libs.plugins.download)
}

application {
    mainClass.set("org.triplea.game.client.HeadedGameRunner")
    applicationDefaultJvmArgs = listOf(
        //This flag fixes touch gestures in Java-21；Technical Reference: https://stackoverflow.com/questions/48535595/what-replaces-gestureutilities-in-java-9
        "--add-opens=java.desktop/com.apple.eawt.event=ALL-UNNAMED"
    )
}

dependencies {
    implementation(project(":ai"))
    implementation(project(":domain-data"))
    implementation(project(":game-core"))
    implementation(project(":map-data"))
    implementation(project(":lobby-client"))
    implementation(project(":lobby-client-data"))
    implementation(project(":feign-common"))
    implementation(project(":java-extras"))
    implementation(project(":swing-lib"))
    implementation(project(":websocket-client"))
    // The installed game gets these classes from install4j's launcher
    compileOnly(libs.install4j.runtime)
    testImplementation(libs.install4j.runtime)
    testImplementation(project(":swing-lib-test-support"))
    testImplementation(project(":test-common"))
    testImplementation(testFixtures(project(":game-core")))
}

tasks.named<Test>("test") {
    // EngineVersionCheckTest reads it
    inputs.file("build.install4j").withPathSensitivity(PathSensitivity.RELATIVE)
}

tasks.named<Jar>("jar") {
    archiveBaseName.set("$group-$name")
    manifest {
        attributes("Main-Class" to application.mainClass.get())
    }
}

val assetsZipFileName = "game_headed_assets.zip"
val downloadAssets = tasks.register<Download>("downloadAssets") {
    src("https://github.com/triplea-game/assets/releases/download/53/$assetsZipFileName")
    dest(project.layout.buildDirectory.dir("downloads/assets-zip"))
    overwrite(false)
    onlyIfModified(true)
    quiet(true)
}

val unzipAssets = tasks.register<Copy>("unzipAssets") {
    from(zipTree(downloadAssets.map { it.outputs.files.singleFile }))
    into(project.layout.buildDirectory.dir("assets"))
}

tasks.named<ProcessResources>("processResources") {
    from(unzipAssets) {
        into("assets")
    }
}

// Constructs release version in the form: YYYY-MM.[release number].[commit number]
// EG: 2026-08.30.12345
val releaseVersion = run {
    val calDate = YearMonth.now(ZoneOffset.UTC)
        .format(DateTimeFormatter.ofPattern("yyyy-MM"))
    val productVersion = rootProject.file("game-app/run/.build/product-version.txt")
        .readText().trim()
    val buildNumber = providers.exec {
        workingDir = rootDir
        commandLine("git", "rev-list", "--count", "HEAD")
    }.standardOutput.asText.get().trim()
    "$calDate.$productVersion.$buildNumber"
}

tasks.register("printReleaseVersion") {
    description = "Prints the build version"
    group = "release"
    val version = releaseVersion
    doLast {
        println(version)
    }
}

val platformInstallers = tasks.register<Install4jTask>("platformInstallers") {
    group = "release"
    description = "creates installer files using install4j (eg: install.exe)"
    dependsOn(tasks.named("shadowJar"))

    projectFile = file("build.install4j")
    release = releaseVersion
    license = System.getenv("INSTALL4J_LICENSE_KEY")

    val releasesDirSnapshot = project.layout.buildDirectory.file("releases").get().asFile
    doLast {
        releasesDirSnapshot.listFiles { f -> f.name.endsWith(".sh") }
            ?.forEach { it.setExecutable(true, false) }
    }
}

val portableInstaller = tasks.register<Zip>("portableInstaller") {
    group = "release"

    from(file(".triplea-root"))
    from(unzipAssets) {
        into("assets")
    }
    from(file("dice_servers")) {
        into("dice_servers")
    }
    from(tasks.named("shadowJar")) {
        into("bin")
    }
}

val releasesDir = project.layout.buildDirectory.file("releases").get().asFile

tasks.register<Copy>("release") {
    group = "release"
    dependsOn(platformInstallers)

    from(portableInstaller)
    from(file("$releasesDir/TripleA_${releaseVersion}_macos.dmg"))
    from(file("$releasesDir/TripleA_${releaseVersion}_unix.sh"))
    from(file("$releasesDir/TripleA_${releaseVersion}_windows-64bit.exe"))
    into(file(project.layout.buildDirectory.dir("artifacts")))

    doFirst {
        inputs.files.forEach {
            if (!it.exists()) {
                throw GradleException("artifact '$it' does not exist")
            }
        }
    }
}

tasks.named<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>("shadowJar") {
    dependsOn(unzipAssets)

    // "archiveVersion" sets the version number on packaged jar files
    // eg: "2.6+105234" in "lobby-server-2.6+50370c.jar"
    archiveVersion.set(releaseVersion)
    archiveClassifier.set("")
}
