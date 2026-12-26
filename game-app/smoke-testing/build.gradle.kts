plugins {
    id("triplea-java-library")
}

dependencies {
    implementation(project(":domain-data"))
    implementation(project(":game-core"))
    testImplementation(project(":game-headless"))
    testImplementation(project(":game-relay-server"))
    testImplementation(project(":java-extras"))
    testImplementation(project(":test-common"))
}

tasks.named<Test>("test") {
    // AiGameTest is memory intensive due to ConcurrentBattleCalculator threads deserializing GameData concurrently.
    maxHeapSize = "2G"
}
