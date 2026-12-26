plugins {
    id("triplea-java-library")
    alias(libs.plugins.shadow)
}

dependencies {
    implementation(project(":feign-common"))
    implementation(project(":java-extras"))
    implementation(project(":lobby-client-data"))
    implementation(project(":websocket-client"))
    implementation(project(":websocket-server"))
    testImplementation(project(":test-common"))
}

// Everything a relay server needs in one file, 'game-relay-server-all.jar', for the Dockerfile.
tasks.shadowJar {
    manifest {
        attributes("Main-Class" to "org.triplea.game.server.RelayServerMain")
    }
}
