plugins {
    id("triplea-java-library")
}

dependencies {
    implementation(project(":feign-common"))
    implementation(project(":lobby-client-data"))
    implementation(project(":websocket-client"))
    implementation(project(":websocket-server"))
    testImplementation(project(":test-common"))
}
