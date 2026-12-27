plugins {
    id("triplea-java-library")
}

dependencies {
    implementation(project(":domain-data"))
    implementation(project(":game-core"))
    testImplementation(project(":game-headless"))
    testImplementation(project(":game-relay-server"))
    testImplementation(project(":java-extras"))
    testImplementation(project(":lobby-client-data"))
    testImplementation(project(":test-common"))
    testImplementation(testFixtures(project(":game-core")))
    testImplementation(libs.gson)
}

tasks.named<Test>("test") {
    // AiGameTest is memory intensive due to ConcurrentBattleCalculator threads deserializing GameData concurrently.
    maxHeapSize = "2G"
    // Lets NetworkGameTest notice every ObjectInputStream. It must be set before the first one is created.
    systemProperty("jdk.serialFilterFactory", "games.strategy.engine.data.JavaObjectReads")
}
